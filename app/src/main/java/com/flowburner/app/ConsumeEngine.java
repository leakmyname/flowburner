package com.flowburner.app;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 多线程下载消耗引擎。每个线程不停地请求目标地址并丢掉响应体，只统计字节数。
 */
public class ConsumeEngine {

    public interface Listener {
        /** 引擎自己停下来时回调，reachedLimit 表示是否到了流量上限 */
        void onStopped(boolean reachedLimit);

        /** 目标地址连续失败，调用方需要重新解析地址 */
        void onUrlBroken();
    }

    public static final int MAX_THREADS = 32;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicLong totalBytes = new AtomicLong(0);
    private final AtomicLong requestCount = new AtomicLong(0);
    private final AtomicInteger consecutiveFailures = new AtomicInteger(0);
    private final AtomicBoolean brokenReported = new AtomicBoolean(false);
    private final Set<HttpURLConnection> active = ConcurrentHashMap.newKeySet();

    private volatile int epoch = 0;
    private volatile String url = "";
    private volatile long limitBytes = 0L;
    private volatile Listener listener;
    private volatile Thread[] workers = new Thread[0];

    public boolean isRunning() {
        return running.get();
    }

    public long totalBytes() {
        return totalBytes.get();
    }

    public long requestCount() {
        return requestCount.get();
    }

    public synchronized void start(String url, int threads, long limitBytes, boolean keepStats, Listener listener) {
        if (running.get()) {
            return;
        }
        this.url = url;
        this.limitBytes = limitBytes;
        this.listener = listener;
        if (!keepStats) {
            totalBytes.set(0);
            requestCount.set(0);
        }
        consecutiveFailures.set(0);
        brokenReported.set(false);
        final int myEpoch = ++epoch;
        int n = Math.max(1, Math.min(threads, MAX_THREADS));
        running.set(true);
        workers = new Thread[n];
        for (int i = 0; i < n; i++) {
            Thread t = new Thread(() -> worker(myEpoch), "flow-worker-" + i);
            t.setDaemon(true);
            workers[i] = t;
            t.start();
        }
    }

    public synchronized void stop() {
        if (running.compareAndSet(true, false)) {
            epoch++;
            for (Thread t : workers) {
                if (t != null) {
                    t.interrupt();
                }
            }
            for (HttpURLConnection c : active) {
                try {
                    c.disconnect();
                } catch (Exception ignored) {
                }
            }
            active.clear();
        }
    }

    private void worker(int myEpoch) {
        byte[] buf = new byte[32 * 1024];
        int threshold = Math.max(6, workers.length * 3);
        while (running.get() && epoch == myEpoch) {
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(url).openConnection();
                conn.setInstanceFollowRedirects(true);
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(30000);
                conn.setRequestProperty("User-Agent", UrlResolver.UA);
                conn.setRequestProperty("Accept", "*/*");
                conn.setRequestProperty("Accept-Encoding", "identity");
                conn.setRequestProperty("Cache-Control", "no-cache");
                active.add(conn);
                int code = conn.getResponseCode();
                if (code < 200 || code >= 400) {
                    fail(myEpoch, threshold);
                    sleepQuiet(1500);
                    continue;
                }
                requestCount.incrementAndGet();
                InputStream in = conn.getInputStream();
                try {
                    int n;
                    boolean got = false;
                    while ((n = in.read(buf)) > 0) {
                        got = true;
                        if (!running.get() || epoch != myEpoch) {
                            break;
                        }
                        totalBytes.addAndGet(n);
                        if (limitBytes > 0 && totalBytes.get() >= limitBytes) {
                            reachLimit(myEpoch);
                            return;
                        }
                    }
                    if (got) {
                        consecutiveFailures.set(0);
                    } else {
                        fail(myEpoch, threshold);
                        sleepQuiet(1500);
                    }
                } finally {
                    UrlResolver.closeQuietly(in);
                }
            } catch (Exception e) {
                if (running.get() && epoch == myEpoch) {
                    fail(myEpoch, threshold);
                    sleepQuiet(1000);
                }
            } finally {
                if (conn != null) {
                    active.remove(conn);
                    try {
                        conn.disconnect();
                    } catch (Exception ignored) {
                    }
                }
            }
        }
    }

    private void reachLimit(int myEpoch) {
        if (epoch == myEpoch && running.compareAndSet(true, false)) {
            epoch++;
            Listener l = listener;
            if (l != null) {
                l.onStopped(true);
            }
        }
    }

    private void fail(int myEpoch, int threshold) {
        if (epoch != myEpoch) {
            return;
        }
        if (consecutiveFailures.incrementAndGet() >= threshold
                && brokenReported.compareAndSet(false, true)) {
            Listener l = listener;
            if (l != null) {
                l.onUrlBroken();
            }
        }
    }

    private void sleepQuiet(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
