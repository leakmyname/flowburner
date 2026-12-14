package com.flowburner.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

public class UrlResolverTest {

    @Test
    public void parsesOneUrlPerLine() {
        String content = "http://a.com/1.exe\r\n\n# 注释\nhttps://b.com/2.iso\n  http://c.com/3.zip  \nftp://d.com/x\n";
        List<String> urls = UrlResolver.parseLines(content);
        assertEquals(3, urls.size());
        assertEquals("http://a.com/1.exe", urls.get(0));
        assertEquals("https://b.com/2.iso", urls.get(1));
        assertEquals("http://c.com/3.zip", urls.get(2));
    }

    @Test
    public void parsesEmptyContent() {
        assertTrue(UrlResolver.parseLines(null).isEmpty());
        assertTrue(UrlResolver.parseLines("").isEmpty());
        assertTrue(UrlResolver.parseLines("没有链接").isEmpty());
    }

    @Test
    public void makesLocationAbsolute() {
        assertEquals("https://example.com/a.zip",
                UrlResolver.absolutize("https://example.com/go", "/a.zip"));
        assertEquals("https://example.com/dir/a.zip",
                UrlResolver.absolutize("https://example.com/dir/go", "a.zip"));
        assertEquals("https://other.com/x",
                UrlResolver.absolutize("https://example.com/go", "https://other.com/x"));
    }

    @Test
    public void picksFileNameForDisplay() {
        assertEquals("a.zip", UrlResolver.displayName("https://example.com/dir/a.zip"));
        assertEquals("example.com", UrlResolver.displayName("https://example.com/"));
        assertEquals("example.com", UrlResolver.displayName("http://example.com"));
    }

    @Test
    public void formatsBytesAndSpeed() {
        assertEquals("512 B", Formatter.bytes(512));
        assertEquals("1.00 KB", Formatter.bytes(1024));
        assertEquals("1.00 MB", Formatter.bytes(1024L * 1024));
        assertEquals("1.50 GB", Formatter.bytes(1536L * 1024 * 1024));
        assertEquals("0 B/s", Formatter.speed(0));
        assertEquals("1.00 MB/s", Formatter.speed(1024 * 1024));
        assertEquals("8.00 Mbps", Formatter.bits(1024 * 1024));
        assertEquals("1分5秒", Formatter.duration(65000));
        assertFalse(Formatter.bytes(1024 * 1024).isEmpty());
    }
}
