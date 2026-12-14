package com.flowburner.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 本机起一个迷你 HTTP 服务，验证 302 规则和多线程下载。
 * 每个路径都会计数，所以能看出到底有没有去请求原地址。
 */
public class RedirectRuleTest {

    private MiniServer server;
    private String base;
    private final ConcurrentHashMap<String, AtomicInteger> hits = new ConcurrentHashMap<>();

    private AtomicInteger hits(String path) {
        return hits.computeIfAbsent(path, k -> new AtomicInteger());
    }

    @Before
    public void setUp() throws IOException {
        server = new MiniServer();
        server.route("/file", 200, 64 * 1024, null);
        server.route("/redirect-good", 302, 0, "/file");
        server.route("/missing", 404, 0, null);
        server.route("/redirect-bad", 302, 0, "/missing");
        server.route("/gone", 404, 0, null);
        server.route("/big", 200, 4 * 1024 * 1024, null);
        server.start();
        base = "http://127.0.0.1:" + server.port();
    }

    @After
    public void tearDown() {
        if (server != null) {
            server.stop();
        }
    }

    @Test
    public void followsRedirectAndCachesTarget() {
        UrlResolver r = new UrlResolver();
        UrlResolver.Result res = r.resolve(base + "/redirect-good", "", false, false);
        assertTrue(res.ok);
        assertEquals(base + "/file", res.useUrl);
        assertEquals(base + "/file", res.cacheUrl);
        assertFalse(res.useOriginal);
        assertEquals(1, hits("/redirect-good").get());
        assertEquals(1, hits("/file").get());
    }

    @Test
    public void cachedTargetSkipsOriginalRequest() {
        UrlResolver r = new UrlResolver();

        // 缓存还在有效期内：直接用，原地址和缓存地址都不请求
        UrlResolver.Result fresh = r.resolve(base + "/redirect-good", base + "/file", false, true);
        assertTrue(fresh.ok);
        assertEquals(base + "/file", fresh.useUrl);
        assertEquals(0, hits("/redirect-good").get());
        assertEquals(0, hits("/file").get());

        // 缓存过期：探测一次缓存地址，能下载就仍然不碰原地址
        UrlResolver.Result stale = r.resolve(base + "/redirect-good", base + "/file", false, false);
        assertTrue(stale.ok);
        assertEquals(base + "/file", stale.useUrl);
        assertEquals(0, hits("/redirect-good").get());
        assertEquals(1, hits("/file").get());
    }

    @Test
    public void fallsBackToOriginalWhenRedirectTargetFails() {
        UrlResolver r = new UrlResolver();
        UrlResolver.Result res = r.resolve(base + "/redirect-bad", "", false, false);
        assertTrue(res.ok);
        assertEquals(base + "/redirect-bad", res.useUrl);
        assertEquals(base + "/redirect-bad", res.cacheUrl);
        assertTrue(res.useOriginal);
        assertEquals(1, hits("/redirect-bad").get());
        assertEquals(1, hits("/missing").get());
    }

    @Test
    public void originalIsRequestedAgainWhenOnlyOriginalWorks() {
        UrlResolver r = new UrlResolver();
        UrlResolver.Result res = r.resolve(base + "/redirect-bad", base + "/redirect-bad", true, true);
        assertTrue(res.ok);
        assertEquals(base + "/redirect-bad", res.useUrl);
        assertEquals(1, hits("/redirect-bad").get());
    }

    @Test
    public void deadCacheTriggersReresolve() {
        UrlResolver r = new UrlResolver();
        UrlResolver.Result res = r.resolve(base + "/redirect-good", base + "/gone", false, false);
        assertTrue(res.ok);
        assertEquals(base + "/file", res.useUrl);
        assertEquals(base + "/file", res.cacheUrl);
        assertFalse(res.useOriginal);
        assertEquals(1, hits("/gone").get());
        assertEquals(1, hits("/redirect-good").get());
    }

    @Test
    public void engineConsumesWithMultipleThreadsAndStops() throws Exception {
        ConsumeEngine engine = new ConsumeEngine();
        engine.start(base + "/big", 4, 0, false, noopListener());
        Thread.sleep(1500);
        assertTrue(engine.isRunning());
        assertTrue("1.5 秒内应该下到不少数据", engine.totalBytes() > 100 * 1024);
        assertTrue(engine.requestCount() >= 1);

        engine.stop();
        Thread.sleep(300);
        long settled = engine.totalBytes();
        Thread.sleep(500);
        assertFalse(engine.isRunning());
        assertEquals("停止后不应该再增长", settled, engine.totalBytes());
    }

    @Test
    public void engineStopsAtLimit() throws Exception {
        final ConsumeEngine engine = new ConsumeEngine();
        final boolean[] reached = {false};
        final long limit = 512 * 1024L;
        engine.start(base + "/big", 2, limit, false, new ConsumeEngine.Listener() {
            @Override
            public void onStopped(boolean reachedLimit) {
                reached[0] = reachedLimit;
            }

            @Override
            public void onUrlBroken() {
            }
        });
        long deadline = System.currentTimeMillis() + 15000;
        while (!reached[0] && System.currentTimeMillis() < deadline) {
            Thread.sleep(50);
        }
        assertTrue("应该到达流量上限并自动停止", reached[0]);
        assertFalse(engine.isRunning());
        assertTrue(engine.totalBytes() >= limit);
    }

    private ConsumeEngine.Listener noopListener() {
        return new ConsumeEngine.Listener() {
            @Override
            public void onStopped(boolean reachedLimit) {
            }

            @Override
            public void onUrlBroken() {
            }
        };
    }

    /** 极简 HTTP/1.1 服务，只处理 GET，够用就行 */
    private class MiniServer {

        private final ConcurrentHashMap<String, int[]> routes = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<String, String> locations = new ConcurrentHashMap<>();
        private ServerSocket socket;
        private Thread acceptor;
        private volatile boolean running = true;

        void route(String path, int code, int length, String location) {
            routes.put(path, new int[]{code, length});
            if (location != null) {
                locations.put(path, location);
            }
        }

        int port() {
            return socket.getLocalPort();
        }

        void start() throws IOException {
            socket = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
            acceptor = new Thread(() -> {
                while (running) {
                    try {
                        Socket client = socket.accept();
                        Thread t = new Thread(() -> handle(client));
                        t.setDaemon(true);
                        t.start();
                    } catch (IOException e) {
                        return;
                    }
                }
            });
            acceptor.setDaemon(true);
            acceptor.start();
        }

        void stop() {
            running = false;
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }

        private void handle(Socket client) {
            try (Socket s = client) {
                InputStream in = s.getInputStream();
                OutputStream out = s.getOutputStream();
                // 读请求头
                StringBuilder sb = new StringBuilder();
                int c;
                while ((c = in.read()) != -1) {
                    sb.append((char) c);
                    if (sb.length() >= 4 && sb.substring(sb.length() - 4).equals("\r\n\r\n")) {
                        break;
                    }
                }
                String req = sb.toString();
                String path = "/";
                int sp1 = req.indexOf(' ');
                int sp2 = req.indexOf(' ', sp1 + 1);
                if (sp1 > 0 && sp2 > sp1) {
                    path = req.substring(sp1 + 1, sp2);
                }
                int qi = path.indexOf('?');
                if (qi >= 0) {
                    path = path.substring(0, qi);
                }

                hits(path).incrementAndGet();
                int[] route = routes.get(path);
                int code = route == null ? 404 : route[0];
                int length = route == null ? 0 : route[1];
                String location = locations.get(path);

                StringBuilder head = new StringBuilder();
                head.append("HTTP/1.1 ").append(code).append(' ')
                        .append(code == 200 ? "OK" : code == 302 ? "Found" : "Not Found").append("\r\n");
                if (location != null) {
                    head.append("Location: ").append(location).append("\r\n");
                }
                if (length > 0) {
                    head.append("Content-Length: ").append(length).append("\r\n");
                }
                head.append("Content-Type: application/octet-stream\r\n");
                head.append("Connection: close\r\n\r\n");
                out.write(head.toString().getBytes(StandardCharsets.ISO_8859_1));

                if (length > 0) {
                    byte[] chunk = new byte[8192];
                    int sent = 0;
                    while (sent < length) {
                        int n = Math.min(chunk.length, length - sent);
                        out.write(chunk, 0, n);
                        out.flush();
                        sent += n;
                        if (path.equals("/big")) {
                            try {
                                Thread.sleep(5);
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                                return;
                            }
                        }
                    }
                }
                out.flush();
            } catch (IOException ignored) {
            }
        }
    }
}
