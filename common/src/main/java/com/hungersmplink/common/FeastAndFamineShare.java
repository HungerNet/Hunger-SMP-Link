package com.hungersmplink.common;

import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Feast &amp; Famine sent itself to the website up to 1.0-dev.14, and its {@code link.yaml} chose
 * what was shown. An owner who left something out there keeps that choice in config.yaml.
 */
final class FeastAndFamineShare {

    private FeastAndFamineShare() {}

    static void migrate(Path folder, Logger log) throws IOException {
        Path theirs = folder.toAbsolutePath().resolveSibling("FeastAndFamine");
        Path link = null;
        // Whichever mod starts first: Feast & Famine puts the file away.
        for (String place : List.of("link.yaml", "storage/backups/before-1.0-dev.15/link.yaml")) {
            if (link == null && Files.isRegularFile(theirs.resolve(place))) link = theirs.resolve(place);
        }
        if (link == null) return;
        Config.load(folder); // creates the file; one that can't be read is reported by whoever loads it
        Path config = folder.resolve("config.yaml");
        if (!(yaml(config) instanceof Map<?, ?> values) || values.containsKey(Config.FEAST_AND_FAMINE_KEY) && !Files.readString(config).equals(template())) return;
        if (!(yaml(link) instanceof Map<?, ?> old) || !(old.get("share") instanceof Map<?, ?> share)) return;
        List<String> shown = new ArrayList<>(Config.FEAST_AND_FAMINE);
        shown.removeIf(part -> Boolean.FALSE.equals(share.get(part)));
        if (shown.equals(Config.FEAST_AND_FAMINE)) return;
        String line = Config.FEAST_AND_FAMINE_KEY + ": [" + String.join(", ", shown) + "]";
        String text = Files.readString(config);
        text = values.containsKey(Config.FEAST_AND_FAMINE_KEY)
                ? text.replaceFirst("(?m)^" + Config.FEAST_AND_FAMINE_KEY + ":.*$", line)
                : text.stripTrailing() + "\n# What hungersmp.com shows of Feast & Famine, from its link.yaml: any of timings, drops, creatures, world.\n" + line + "\n";
        Files.writeString(config, text);
        log.info("Took over what Feast & Famine's link.yaml said about the website: " + line);
    }

    private static Object yaml(Path file) throws IOException {
        try {
            return new Yaml(new SafeConstructor(new LoaderOptions())).load(Files.readString(file));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String template() throws IOException {
        try (InputStream in = Config.class.getResourceAsStream("/autogen/config.yaml")) {
            return in == null ? "" : new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
    }
}
