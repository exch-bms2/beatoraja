package bms.player.beatoraja.external.discord;

import java.net.URI;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** The webhook settings a player may store, and their accepted forms. */
public final class DiscordWebhookOptions {
    public static final int OFF = 0;
    public static final int IMAGE = 1;
    public static final int SCORE_CARD = 2;
    public static final int MAX_DESTINATIONS = 128;
    private static final Set<String> HOSTS = Set.of("discord.com", "discordapp.com", "ptb.discord.com", "canary.discord.com");
    private static final Pattern PATH = Pattern.compile("/api/(?:v[0-9]{1,2}/)?webhooks/[0-9]{1,20}/[A-Za-z0-9_-]{1,256}");
    private static final Pattern THREAD = Pattern.compile("thread_id=[0-9]{1,20}");

    private DiscordWebhookOptions() {}

    public static String normalizeUrl(String value) {
        URI uri = httpsUri(value);
        if (uri == null || !HOSTS.contains(uri.getHost().toLowerCase(Locale.ROOT))
                || (uri.getPort() != -1 && uri.getPort() != 443) || uri.getRawFragment() != null
                || !PATH.matcher(uri.getRawPath()).matches()) {
            return null;
        }
        String thread = uri.getRawQuery();
        if (thread != null && !THREAD.matcher(thread).matches()) return null;
        String path = uri.getRawPath().substring(uri.getRawPath().indexOf("/webhooks/"));
        return "https://discord.com/api" + path + (thread == null ? "" : "?" + thread);
    }

    public static String normalizeAvatar(String value) {
        URI uri = httpsUri(value);
        return uri == null ? "" : uri.toASCIIString();
    }

    private static URI httpsUri(String value) {
        if (value == null || value.length() > 4096) return null;
        try {
            URI uri = URI.create(value.strip());
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null
                    && uri.getRawUserInfo() == null ? uri : null;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }
}
