package com.flowburner.app;

import android.content.Context;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 进程内单例：持有消耗引擎和当前目标，界面和前台服务都从这里读状态。
 */
public class ConsumeHolder {

    private static final ConsumeHolder INSTANCE = new ConsumeHolder();

    public static ConsumeHolder get() {
        return INSTANCE;
    }

    public final ConsumeEngine engine = new ConsumeEngine();

    private final ExecutorService exec = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "flow-resolver");
        t.setDaemon(true);
        return t;
    });

    public final AtomicReference<Store.Target> current = new AtomicReference<>();
    public volatile String status = "空闲";
    public volatile long startAt = 0L;
    public volatile long endAt = 0L;
    public volatile long limitBytes = 0L;
    public volatile int threads = 8;
    public volatile long lastSampleBytes = 0L;
    public volatile long lastSampleTime = 0L;
    public volatile double currentSpeed = 0;

    /** 用户点了停止之后，后台线程不应该再把引擎重新拉起来 */
    private volatile boolean stopping = false;
    /** 每次开始都换一个代号，旧任务醒来发现代号变了就直接退出 */
    private volatile int generation = 0;

    private ConsumeHolder() {
    }

    public void post(Runnable r) {
        exec.execute(r);
    }

    /**
     * 解析地址并启动下载。解析在后台线程做，完成后回调 onStarted。
     */
    public void start(Context ctx, final Store store, final Store.Target target, int threadCount,
                     long limitMb, final Runnable onStarted) {
        final int myGen = ++generation;
        current.set(target);
        threads = threadCount;
        limitBytes = limitMb * 1024L * 1024L;
        lastSampleBytes = 0;
        lastSampleTime = System.currentTimeMillis();
        currentSpeed = 0;
        endAt = 0;
        stopping = false;
        status = "正在解析地址...";
        post(new Runnable() {
            @Override
            public void run() {
                if (generation != myGen || stopping) {
                    return;
                }
                final UrlResolver resolver = new UrlResolver();
                boolean fresh = target.resolvedAt > 0
                        && System.currentTimeMillis() - target.resolvedAt < 10 * 60 * 1000L;
                UrlResolver.Result r = resolver.resolve(target.url, target.resolvedUrl,
                        target.useOriginal, fresh);
                if (generation != myGen || stopping) {
                    return;
                }
                if (!r.ok) {
                    status = r.note;
                    if (onStarted != null) {
                        onStarted.run();
                    }
                    return;
                }
                target.resolvedUrl = r.cacheUrl;
                target.useOriginal = r.useOriginal;
                target.resolvedAt = System.currentTimeMillis();
                target.note = r.note;
                persist(store, target);
                status = r.note;
                startAt = System.currentTimeMillis();
                engine.start(r.useUrl, threadCount, limitBytes, false,
                        makeListener(store, target, resolver, onStarted, myGen));
                if (onStarted != null) {
                    onStarted.run();
                }
            }
        });
    }

    private ConsumeEngine.Listener makeListener(final Store store, final Store.Target target,
                                                final UrlResolver resolver, final Runnable onStarted,
                                                final int myGen) {
        return new ConsumeEngine.Listener() {
            @Override
            public void onStopped(boolean reachedLimit) {
                if (generation != myGen) {
                    return;
                }
                endAt = System.currentTimeMillis();
                status = reachedLimit ? "已达到流量上限，自动停止" : "已停止";
                if (onStarted != null) {
                    onStarted.run();
                }
            }

            @Override
            public void onUrlBroken() {
                if (generation != myGen || stopping) {
                    return;
                }
                status = "目标连续失败，正在重新解析地址...";
                post(new Runnable() {
                    @Override
                    public void run() {
                        if (generation != myGen || stopping) {
                            return;
                        }
                        // 缓存作废，重新请求原始地址
                        UrlResolver.Result rr = resolver.resolve(target.url, "", false, false);
                        if (!rr.ok) {
                            engine.stop();
                            status = rr.note + "，已停止";
                            if (onStarted != null) {
                                onStarted.run();
                            }
                            return;
                        }
                        engine.stop();
                        target.resolvedUrl = rr.cacheUrl;
                        target.useOriginal = rr.useOriginal;
                        target.resolvedAt = System.currentTimeMillis();
                        target.note = rr.note;
                        persist(store, target);
                        status = "已重新解析：" + rr.note;
                        engine.start(rr.useUrl, threads, limitBytes, true,
                                makeListener(store, target, resolver, onStarted, myGen));
                        if (onStarted != null) {
                            onStarted.run();
                        }
                    }
                });
            }
        };
    }

    private void persist(Store store, Store.Target target) {
        synchronized (Store.LOCK) {
            List<Store.Target> all = store.targets();
            for (int i = 0; i < all.size(); i++) {
                if (all.get(i).id.equals(target.id)) {
                    all.set(i, target);
                    break;
                }
            }
            store.saveTargets(all);
        }
    }

    public void stop() {
        stopping = true;
        engine.stop();
        endAt = System.currentTimeMillis();
        status = "已停止";
    }

    /** 每秒调用一次，更新瞬时速度 */
    public void sampleSpeed() {
        long now = System.currentTimeMillis();
        long bytes = engine.totalBytes();
        long dt = now - lastSampleTime;
        if (dt > 0) {
            currentSpeed = (bytes - lastSampleBytes) / (double) dt * 1000.0;
            lastSampleBytes = bytes;
            lastSampleTime = now;
        }
    }
}
