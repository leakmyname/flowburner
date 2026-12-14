package com.flowburner.app;

import java.util.Locale;

public class Formatter {

    public static String bytes(long b) {
        if (b < 1024) {
            return b + " B";
        }
        double v = b;
        String[] units = {"KB", "MB", "GB", "TB", "PB"};
        int i = -1;
        while (v >= 1024 && i < units.length - 1) {
            v /= 1024;
            i++;
        }
        return String.format(Locale.US, "%.2f %s", v, units[i]);
    }

    public static String speed(double bytesPerSecond) {
        if (bytesPerSecond < 1) {
            return String.format(Locale.US, "%.0f B/s", bytesPerSecond);
        }
        double v = bytesPerSecond;
        String[] units = {"KB/s", "MB/s", "GB/s", "TB/s"};
        int i = -1;
        while (v >= 1024 && i < units.length - 1) {
            v /= 1024;
            i++;
        }
        return String.format(Locale.US, "%.2f %s", v, units[i]);
    }

    public static String bits(double bytesPerSecond) {
        return String.format(Locale.US, "%.2f Mbps", bytesPerSecond * 8 / 1024 / 1024);
    }

    public static String duration(long ms) {
        long s = ms / 1000;
        long h = s / 3600;
        long m = (s % 3600) / 60;
        long sec = s % 60;
        if (h > 0) {
            return String.format(Locale.US, "%d小时%d分%d秒", h, m, sec);
        }
        if (m > 0) {
            return String.format(Locale.US, "%d分%d秒", m, sec);
        }
        return sec + "秒";
    }
}
