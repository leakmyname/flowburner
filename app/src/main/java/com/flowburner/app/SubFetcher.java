package com.flowburner.app;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** 拉取订阅内容，内容是一行一个地址的纯文本。 */
public class SubFetcher {

    private static final int MAX_BYTES = 2 * 1024 * 1024;

    public static String fetch(String url) throws IOException {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setInstanceFollowRedirects(true);
            conn.setConnectTimeout(20000);
            conn.setReadTimeout(20000);
            conn.setRequestProperty("User-Agent", UrlResolver.UA);
            conn.setRequestProperty("Accept", "*/*");
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new IOException("HTTP " + code);
            }
            InputStream in = conn.getInputStream();
            try {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) {
                    bos.write(buf, 0, n);
                    if (bos.size() > MAX_BYTES) {
                        throw new IOException("订阅内容过大");
                    }
                }
                String text = new String(bos.toByteArray(), StandardCharsets.UTF_8);
                if (!text.isEmpty() && text.charAt(0) == 0xFEFF) {
                    text = text.substring(1);
                }
                return text;
            } finally {
                in.close();
            }
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }
}
