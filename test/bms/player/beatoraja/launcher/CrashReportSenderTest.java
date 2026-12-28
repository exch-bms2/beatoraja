package bms.player.beatoraja.launcher;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

public final class CrashReportSenderTest {
    public static void main(String[] args) throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var count = new AtomicInteger();
        var status = new AtomicInteger(201);
        String text = "編集後のテキスト\nASIO4ALL";
        server.createContext("/", exchange -> {
            try (exchange) {
                count.incrementAndGet();
                var headers = exchange.getRequestHeaders();
                assert exchange.getRequestMethod().equals("POST");
                assert headers.getFirst("Content-Type").equals("text/plain; charset=utf-8");
                assert !headers.containsKey("Cookie") && !headers.containsKey("Authorization");
                assert text.equals(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                if (status.get() == 307) exchange.getResponseHeaders().set("Location", "/redirect");
                exchange.sendResponseHeaders(status.get(), -1);
            }
        });
        server.start();
        try {
            var uri = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/");
            assert CrashReportSender.send(uri, text).equals("CRASH_SENT");
            status.set(307);
            assert CrashReportSender.send(uri, text).equals("CRASH_FAILED");
            status.set(429);
            assert CrashReportSender.send(uri, text).equals("CRASH_LIMIT");
            status.set(500);
            assert CrashReportSender.send(uri, text).equals("CRASH_FAILED");
            for (String invalid : new String[]{" ", "あ".repeat(12000)}) {
                try {
                    CrashReportSender.send(uri, invalid);
                    throw new AssertionError("invalid report sent");
                } catch (IllegalArgumentException expected) {}
            }
            assert count.get() == 4;
        } finally {
            server.stop(0);
        }
    }
}
