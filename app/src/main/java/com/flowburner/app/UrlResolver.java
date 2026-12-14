package com.flowburner.app;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

/**
 * 目标地址解析器。
 *
 * 规则：
 * 1. 已有缓存地址时优先用缓存：缓存没过期就直接用；过期了先探测一次，能下载就不碰原始地址。
 * 2. 没有可用缓存时请求原始地址。遇到 3xx 跳转就拿 Location 探测：
 *    跳转后的地址能正常下载 -> 用它并写入缓存，以后不再请求原始地址；
 *    跳转后的地址下载不了 -> 用原始地址，同时把缓存更新成原始地址。
 */
public class UrlResolver {

    public static final String UA = "Mozilla/5.0 (Linux; Android 13) FlowBurner/1.0";

    private static final int TIMEOUT_MS = 15000;

    public static class Result {
        public boolean ok;
        public String useUrl = "";
        public String cacheUrl = "";
        public boolean useOriginal;
        public String note = "";
    }

    public static class Probe {
        public int code = -1;
        public String location;
        public boolean ok;
    }

    /** 探测地址。followRedirects=false 时不跟随跳转，Location 会留在结果里。 */
    public Probe probe(String url, boolean followRedirects) {
        Probe p = new Probe();
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setInstanceFollowRedirects(followRedirects);
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            conn.setRequestMethod("GET");
            conn.setRequestProperty("Range", "bytes=0-1023");
            conn.setRequestProperty("User-Agent", UA);
            conn.setRequestProperty("Accept", "*/*");
            conn.setRequestProperty("Cache-Control", "no-cache");
            int code = conn.getResponseCode();
            p.code = code;
            p.location = conn.getHeaderField("Location");
            if (code >= 200 && code < 300) {
                InputStream in = conn.getInputStream();
                try {
                    byte[] buf = new byte[1024];
                    p.ok = in.read(buf) > 0;
                } finally {
                    closeQuietly(in);
                }
            }
        } catch (IOException e) {
            p.ok = false;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
        return p;
    }

    public Result resolve(String originalUrl, String cachedUrl, boolean cachedUseOriginal, boolean cacheFresh) {
        Result r = new Result();
        boolean hasCache = cachedUrl != null && !cachedUrl.isEmpty();

        // 缓存是跳转后的地址时才走捷径；缓存记的是"只能用原地址"时，每次都重新请求原地址
        if (hasCache && !cachedUseOriginal && (cacheFresh || probe(cachedUrl, true).ok)) {
            r.ok = true;
            r.useUrl = cachedUrl;
            r.cacheUrl = cachedUrl;
            r.note = cacheFresh ? "直接使用缓存地址" : "缓存地址可用";
            return r;
        }

        Probe p = probe(originalUrl, false);
        if (p.code >= 300 && p.code < 400 && p.location != null && !p.location.isEmpty()) {
            String target = absolutize(originalUrl, p.location);
            if (probe(target, true).ok) {
                r.ok = true;
                r.useUrl = target;
                r.cacheUrl = target;
                r.note = "已跟随跳转并缓存";
                return r;
            }
            r.ok = true;
            r.useUrl = originalUrl;
            r.cacheUrl = originalUrl;
            r.useOriginal = true;
            r.note = "跳转目标不可下载，改用原始地址";
            return r;
        }

        if (p.ok) {
            r.ok = true;
            r.useUrl = originalUrl;
            r.cacheUrl = originalUrl;
            r.note = "原始地址可直接下载";
            return r;
        }

        if (hasCache) {
            r.ok = true;
            r.useUrl = cachedUrl;
            r.cacheUrl = cachedUrl;
            r.note = "探测失败，沿用上次地址";
            return r;
        }

        r.ok = false;
        r.useUrl = originalUrl;
        r.note = "地址不可用（HTTP " + p.code + "）";
        return r;
    }

    static String absolutize(String base, String location) {
        try {
            return new URL(new URL(base), location).toString();
        } catch (Exception e) {
            return location;
        }
    }

    /** 订阅内容按行解析，一行一个 http(s) 地址。 */
    public static List<String> parseLines(String content) {
        List<String> out = new ArrayList<>();
        if (content == null) {
            return out;
        }
        for (String raw : content.split("\\r?\\n")) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("//")) {
                continue;
            }
            if (!line.startsWith("http://") && !line.startsWith("https://")) {
                continue;
            }
            out.add(line);
        }
        return out;
    }

    public static String displayName(String url) {
        try {
            URL u = new URL(url);
            String path = u.getPath();
            if (path == null || path.isEmpty() || "/".equals(path)) {
                return u.getHost();
            }
            String seg = path.substring(path.lastIndexOf('/') + 1);
            if (seg.isEmpty()) {
                return u.getHost() + path;
            }
            return seg;
        } catch (Exception e) {
            return url;
        }
    }

    static void closeQuietly(InputStream in) {
        if (in != null) {
            try {
                in.close();
            } catch (IOException ignored) {
            }
        }
    }
}
