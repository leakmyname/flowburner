package com.flowburner.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

/**
 * 前台服务：屏幕熄灭或切到后台时继续跑，通知栏每秒刷新实时速度和已消耗流量。
 */
public class ConsumeService extends Service {

    public static final String CHANNEL_ID = "flowburner";
    private static final int NOTIF_ID = 1001;
    /** 服务是否活着。界面据此决定速度由谁来采样，避免两个采样者互相干扰 */
    public static volatile boolean active = false;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private PowerManager.WakeLock wakeLock;

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            ConsumeHolder.get().sampleSpeed();
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) {
                nm.notify(NOTIF_ID, buildNotification());
            }
            handler.postDelayed(this, 1000);
        }
    };

    public static void start(Context ctx) {
        Intent i = new Intent(ctx, ConsumeService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ctx.startForegroundService(i);
        } else {
            ctx.startService(i);
        }
    }

    public static void stop(Context ctx) {
        ctx.stopService(new Intent(ctx, ConsumeService.class));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        createChannel();
        startForeground(NOTIF_ID, buildNotification());
        active = true;
        acquireWakeLock();
        handler.removeCallbacks(ticker);
        handler.post(ticker);
        // 进程被杀后不自动重启：引擎状态在进程里，起来也没有任务可跑
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        active = false;
        handler.removeCallbacks(ticker);
        releaseWakeLock();
        stopForeground(true);
        super.onDestroy();
    }

    /** 屏幕熄灭后继续下载要持有唤醒锁，否则 CPU 休眠会断流 */
    private void acquireWakeLock() {
        if (wakeLock != null && wakeLock.isHeld()) {
            return;
        }
        PowerManager pm = getSystemService(PowerManager.class);
        if (pm == null) {
            return;
        }
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "flowburner:consume");
        wakeLock.setReferenceCounted(false);
        wakeLock.acquire();
    }

    private void releaseWakeLock() {
        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }
        wakeLock = null;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null || nm.getNotificationChannel(CHANNEL_ID) != null) {
            return;
        }
        NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "流量消耗", NotificationManager.IMPORTANCE_LOW);
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);
    }

    private Notification buildNotification() {
        ConsumeHolder h = ConsumeHolder.get();
        String text = Formatter.speed(h.currentSpeed) + "  已消耗 " + Formatter.bytes(h.engine.totalBytes());
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            b = new Notification.Builder(this, CHANNEL_ID);
        } else {
            b = new Notification.Builder(this);
        }
        return b.setContentTitle("流量消耗器运行中")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setOngoing(true)
                .build();
    }
}
