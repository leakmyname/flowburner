package com.flowburner.app;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 本地存储：订阅源、目标地址、运行参数。用 SharedPreferences + JSON，
 * 数据量很小，没必要引数据库。
 */
public class Store {

    /** 读写订阅和地址时共用的一把锁，避免后台线程互相覆盖 */
    public static final Object LOCK = new Object();

    public static class Sub {
        public String id;
        public String name;
        public String url;
        public int count;
        public long updatedAt;

        public JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject();
            o.put("id", id);
            o.put("name", name);
            o.put("url", url);
            o.put("count", count);
            o.put("updatedAt", updatedAt);
            return o;
        }

        static Sub fromJson(JSONObject o) {
            Sub s = new Sub();
            s.id = o.optString("id", UUID.randomUUID().toString());
            s.name = o.optString("name", "");
            s.url = o.optString("url", "");
            s.count = o.optInt("count", 0);
            s.updatedAt = o.optLong("updatedAt", 0L);
            return s;
        }
    }

    public static class Target {
        public String id;
        public String name;
        public String url;
        /** 来源订阅 id，手动添加时为空 */
        public String subId;
        /** 缓存的最终地址（302 跳转后的地址） */
        public String resolvedUrl;
        /** true 表示跳不过去，只能一直用原始地址 */
        public boolean useOriginal;
        /** 缓存生成时间，0 表示从未解析 */
        public long resolvedAt;
        public String note;

        public JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject();
            o.put("id", id);
            o.put("name", name);
            o.put("url", url);
            o.put("subId", subId == null ? "" : subId);
            o.put("resolvedUrl", resolvedUrl == null ? "" : resolvedUrl);
            o.put("useOriginal", useOriginal);
            o.put("resolvedAt", resolvedAt);
            o.put("note", note == null ? "" : note);
            return o;
        }

        static Target fromJson(JSONObject o) {
            Target t = new Target();
            t.id = o.optString("id", UUID.randomUUID().toString());
            t.name = o.optString("name", "");
            t.url = o.optString("url", "");
            t.subId = o.optString("subId", "");
            t.resolvedUrl = o.optString("resolvedUrl", "");
            t.useOriginal = o.optBoolean("useOriginal", false);
            t.resolvedAt = o.optLong("resolvedAt", 0L);
            t.note = o.optString("note", "");
            return t;
        }
    }

    private static final String PREFS = "flowburner";
    private static final String K_SUBS = "subs";
    private static final String K_TARGETS = "targets";
    private static final String K_THREADS = "threads";
    private static final String K_LIMIT_MB = "limit_mb";
    private static final String K_SELECTED = "selected_target";

    private final SharedPreferences prefs;

    public Store(Context ctx) {
        prefs = ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public List<Sub> subs() {
        List<Sub> out = new ArrayList<>();
        JSONArray arr = readArray(K_SUBS);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null) {
                out.add(Sub.fromJson(o));
            }
        }
        return out;
    }

    public void saveSubs(List<Sub> list) {
        JSONArray arr = new JSONArray();
        for (Sub s : list) {
            try {
                arr.put(s.toJson());
            } catch (JSONException ignored) {
            }
        }
        prefs.edit().putString(K_SUBS, arr.toString()).apply();
    }

    public List<Target> targets() {
        List<Target> out = new ArrayList<>();
        JSONArray arr = readArray(K_TARGETS);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null) {
                out.add(Target.fromJson(o));
            }
        }
        return out;
    }

    public void saveTargets(List<Target> list) {
        JSONArray arr = new JSONArray();
        for (Target t : list) {
            try {
                arr.put(t.toJson());
            } catch (JSONException ignored) {
            }
        }
        prefs.edit().putString(K_TARGETS, arr.toString()).apply();
    }

    public int threads() {
        return prefs.getInt(K_THREADS, 8);
    }

    public void setThreads(int n) {
        prefs.edit().putInt(K_THREADS, n).apply();
    }

    public long limitMb() {
        return prefs.getLong(K_LIMIT_MB, 0L);
    }

    public void setLimitMb(long mb) {
        prefs.edit().putLong(K_LIMIT_MB, mb).apply();
    }

    public String selectedTargetId() {
        return prefs.getString(K_SELECTED, "");
    }

    public void setSelectedTargetId(String id) {
        prefs.edit().putString(K_SELECTED, id == null ? "" : id).apply();
    }

    private JSONArray readArray(String key) {
        try {
            String raw = prefs.getString(key, "[]");
            return new JSONArray(raw);
        } catch (JSONException e) {
            return new JSONArray();
        }
    }
}
