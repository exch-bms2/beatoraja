package bms.player.beatoraja.launcher;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/** Called off the FX thread. Only the reviewed text is posted, with no IR session or cookies. */
final class CrashReportSender {
    static final int MAX_BYTES = 32 * 1024;

    private CrashReportSender() {}

    static String send(URI endpoint, String text) throws IOException, InterruptedException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        if (text.isBlank() || bytes.length > MAX_BYTES) throw new IllegalArgumentException();
        var request = HttpRequest.newBuilder(endpoint)
                .timeout(Duration.ofSeconds(12))
                .header("Content-Type", "text/plain; charset=utf-8")
                .POST(HttpRequest.BodyPublishers.ofByteArray(bytes))
                .build();
        var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        var response = client.send(request, HttpResponse.BodyHandlers.discarding());
        if (response.statusCode() == 429) return "CRASH_LIMIT";
        return response.statusCode() == 201 ? "CRASH_SENT" : "CRASH_FAILED";
    }
}
