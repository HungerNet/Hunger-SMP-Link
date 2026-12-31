package com.hungersmplink.common;

import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * {@code config.yaml} in the mod's folder. A missing file is created from the template bundled at
 * {@code /autogen/config.yaml}; an existing one is never overwritten.
 */
public record Config(URI apiUrl, int reportSeconds, boolean statistics, boolean announceMilestones,
                     String linkReminderMessage, int linkReminderMinutes, List<String> feastAndFamine, boolean debug) {

    public static final String DEFAULT_API_URL = "https://api.hungernet.dev/api/v1";
    /** The site shows a server as offline (or asks it directly) after three minutes without a report. */
    static final int MIN_REPORT_SECONDS = 30;
    static final int MAX_REPORT_SECONDS = 120;
    static final String DEFAULT_LINK_REMINDER = "Your Minecraft account isn't linked to HungerNet yet. Type /link to link it.";
    static final int MAX_LINK_REMINDER_MINUTES = 1_440;

    /** What Feast &amp; Famine can show on the website. */
    static final List<String> FEAST_AND_FAMINE = List.of("timings", "drops", "creatures", "world");
    static final String FEAST_AND_FAMINE_KEY = "feast-and-famine";

    private static final Set<String> LOCAL = Set.of("localhost", "127.0.0.1", "[::1]", "::1");

    public static Config defaults() {
        return new Config(URI.create(DEFAULT_API_URL), 60, true, true, DEFAULT_LINK_REMINDER, 30, FEAST_AND_FAMINE, false);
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
                number(values, "report-seconds", 60, MIN_REPORT_SECONDS, MAX_REPORT_SECONDS),
                yes(values, "statistics", true),
                yes(values, "announce-milestones", true),
                // Left empty it's off, with or without quotes; only a missing line means the default.
                values.containsKey("link-reminder-message") ? text(values, "link-reminder-message", "") : DEFAULT_LINK_REMINDER,
                number(values, "link-reminder-minutes", 30, 0, MAX_LINK_REMINDER_MINUTES),
                shown(values),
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

    private static List<String> shown(Map<?, ?> values) throws IOException {
        if (!values.containsKey(FEAST_AND_FAMINE_KEY)) return FEAST_AND_FAMINE;
        Object value = values.get(FEAST_AND_FAMINE_KEY);
        if (value == null) return List.of();
        List<?> list = value instanceof List<?> several ? several : List.of(value);
        for (Object part : list) {
            if (!FEAST_AND_FAMINE.contains(String.valueOf(part))) {
                throw new IOException(FEAST_AND_FAMINE_KEY + " must be a list of " + String.join(", ", FEAST_AND_FAMINE) + ", not " + part);
            }
        }
        return FEAST_AND_FAMINE.stream().filter(list::contains).toList();
    }

    private static int number(Map<?, ?> values, String name, int fallback, int min, int max) throws IOException {
        String value = text(values, name, Integer.toString(fallback));
        try {
            return Math.clamp(Long.parseLong(value), min, max);
        } catch (NumberFormatException e) {
            throw new IOException(name + " must be a whole number, not " + value);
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
