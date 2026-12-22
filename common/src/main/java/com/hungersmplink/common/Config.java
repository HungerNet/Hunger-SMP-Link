package com.hungersmplink.common;

import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * {@code config.yaml} in the mod's folder. A missing file is created from the template bundled at
 * {@code /autogen/config.yaml}; an existing one is never overwritten.
 */
public record Config(URI apiUrl, int reportSeconds, boolean statistics, boolean announceMilestones, boolean debug) {

    public static final String DEFAULT_API_URL = "https://api.hungernet.dev/api/v1";
    /** The site shows a server as offline (or asks it directly) after three minutes without a report. */
    static final int MIN_REPORT_SECONDS = 30;
    static final int MAX_REPORT_SECONDS = 120;

    private static final Set<String> LOCAL = Set.of("localhost", "127.0.0.1", "[::1]", "::1");

    public static Config defaults() {
        return new Config(URI.create(DEFAULT_API_URL), 60, true, true, false);
    }

    /** @throws IOException with a message for the server's admin when the file can't be used */
    public static Config load(Path folder) throws IOException {
        Files.createDirectories(folder);
        Path file = folder.resolve("config.yaml");
        if (Files.notExists(file)) {
            try (InputStream template = Config.class.getResourceAsStream("/autogen/config.yaml")) {
                if (template == null) return defaults();
                Files.copy(template, file);
            }
        }
        Object loaded;
        try (InputStream in = Files.newInputStream(file)) {
            loaded = new Yaml(new SafeConstructor(new LoaderOptions())).load(in);
        } catch (RuntimeException e) {
            throw new IOException("config.yaml is not valid YAML: " + firstLine(e.getMessage()), e);
        }
        if (loaded == null) return defaults();
        if (!(loaded instanceof Map<?, ?> values)) throw new IOException("config.yaml must be a list of \"name: value\" lines");
        return new Config(
                apiUrl(text(values, "api-url", DEFAULT_API_URL)),
                seconds(text(values, "report-seconds", "60")),
                yes(values, "statistics", true),
                yes(values, "announce-milestones", true),
                yes(values, "debug", false));
    }

    /**
     * The token travels with every request, so it may only go over an encrypted connection (or
     * stay on this machine, for development).
     */
    static URI apiUrl(String value) throws IOException {
        URI uri;
        try {
            uri = URI.create(value.trim().replaceAll("/+$", ""));
        } catch (IllegalArgumentException e) {
            throw new IOException("api-url is not a web address: " + value);
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        String host = uri.getHost();
        if (host == null || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null) {
            throw new IOException("api-url is not a web address: " + value);
        }
        if (scheme.equals("https") || (scheme.equals("http") && LOCAL.contains(host.toLowerCase(Locale.ROOT)))) return uri;
        throw new IOException("api-url must start with https:// (the server's token is sent to it)");
    }

    private static int seconds(String value) throws IOException {
        try {
            return Math.clamp(Long.parseLong(value), MIN_REPORT_SECONDS, MAX_REPORT_SECONDS);
        } catch (NumberFormatException e) {
            throw new IOException("report-seconds must be a whole number, not " + value);
        }
    }

    private static String text(Map<?, ?> values, String name, String fallback) {
        Object value = values.get(name);
        return value == null ? fallback : value.toString().trim();
    }

    private static boolean yes(Map<?, ?> values, String name, boolean fallback) {
        return Boolean.parseBoolean(text(values, name, Boolean.toString(fallback)));
    }

    private static String firstLine(String message) {
        return message == null ? "unreadable" : message.lines().findFirst().orElse("unreadable");
    }
}
