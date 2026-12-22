package com.hungersmplink.common.stats;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.hungersmplink.common.Logger;
import com.hungersmplink.common.Platform;
import com.hungersmplink.common.Storage;
import com.hungersmplink.common.api.PlayerReport;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Finds the players whose statistics changed since they were last sent.
 *
 * <p>The server writes each player's statistics file when they leave and on every autosave, so
 * its modification time says when they changed. The times already sent are kept in
 * {@code storage/sent.json}, so a restart doesn't send everyone again.
 *
 * <p>Methods that touch files or look up names are for the mod's own threads; {@link #waiting}
 * and {@link #known} never wait and may be called anywhere.
 */
public final class StatisticsTracker {

    static final String SENT_FILE = "sent.json";
    /** Mojang limits lookups; the rest wait for the next report. */
    static final int LOOKUPS_PER_PASS = 20;
    /** What the API accepts. */
    private static final Pattern NAME = Pattern.compile("[^\\s\\x00-\\x1f<>]{1,32}");

    private record Changed(UUID player, Path file, long modified, long created) {}

    private final Platform platform;
    private final Storage storage;
    private final NameLookup lookup;
    private final Logger log;
    private final Map<UUID, Long> sent = new HashMap<>();
    private volatile int waiting;
    private volatile int known;

    public StatisticsTracker(Platform platform, Storage storage, NameLookup lookup, Logger log) {
        this.platform = platform;
        this.storage = storage;
        this.lookup = lookup;
        this.log = log;
        load();
    }

    /** Up to {@code limit} changed players, most recently seen first. */
    public synchronized List<PlayerReport> changed(int limit) {
        List<Changed> changed = scan();
        waiting = changed.size();
        if (changed.isEmpty()) return List.of();
        Map<UUID, String> names = new HashMap<>(cachedNames());
        names.putAll(platform.online().names());
        List<PlayerReport> reports = new ArrayList<>();
        int lookups = 0;
        boolean nameless = false;
        for (Changed entry : changed) {
            if (reports.size() >= limit) break;
            String name = names.get(entry.player());
            if (name == null) name = platform.knownName(entry.player());
            if (name == null) {
                if (lookups++ >= LOOKUPS_PER_PASS) continue;
                NameLookup.Answer answer = lookup.nameOf(entry.player());
                if (answer.later()) continue;
                name = answer.name();
            }
            if (name == null || !NAME.matcher(name).matches()) {
                sent.put(entry.player(), entry.modified()); // nobody to show; until they join again
                nameless = true;
                continue;
            }
            PlayerStatistics statistics = read(entry.file());
            if (statistics == null) continue; // being written right now, or damaged
            Instant lastSeen = Instant.ofEpochMilli(entry.modified());
            Instant firstSeen = platform.firstJoined(entry.player());
            if (firstSeen == null) firstSeen = Instant.ofEpochMilli(entry.created());
            reports.add(new PlayerReport(entry.player(), name, firstSeen.isAfter(lastSeen) ? lastSeen : firstSeen, lastSeen, statistics));
        }
        if (nameless) save();
        return reports;
    }

    /** HungerNet has these now. */
    public synchronized void sent(Collection<PlayerReport> reports) {
        if (reports.isEmpty()) return;
        for (PlayerReport report : reports) sent.put(report.uuid(), report.lastSeen().toEpochMilli());
        waiting = Math.max(0, waiting - reports.size());
        save();
    }

    /** Send this player again with the next report. */
    public synchronized void again(UUID player) {
        if (sent.remove(player) != null) save();
    }

    /** Send everyone again. */
    public synchronized void everyoneAgain() {
        sent.clear();
        save();
    }

    /** Players found changed by the last scan and not sent yet. */
    public int waiting() {
        return waiting;
    }

    /** Players whose statistics HungerNet has. */
    public int known() {
        return known;
    }

    private List<Changed> scan() {
        Path folder = platform.statisticsFolder();
        List<Changed> changed = new ArrayList<>();
        if (folder == null || !Files.isDirectory(folder)) return changed;
        try (DirectoryStream<Path> files = Files.newDirectoryStream(folder, "*.json")) {
            for (Path file : files) {
                UUID player = playerOf(file);
                if (player == null) continue;
                BasicFileAttributes attributes;
                try {
                    attributes = Files.readAttributes(file, BasicFileAttributes.class);
                } catch (IOException e) {
                    continue; // removed in the meantime
                }
                long modified = attributes.lastModifiedTime().toMillis();
                Long last = sent.get(player);
                if (last == null || last != modified) {
                    long created = attributes.creationTime().toMillis();
                    changed.add(new Changed(player, file, modified, created > 0 ? Math.min(created, modified) : modified));
                }
            }
        } catch (IOException | java.nio.file.DirectoryIteratorException e) {
            log.warn("Can't read the players' statistics in " + folder + ": " + e.getMessage());
        }
        changed.sort(Comparator.comparingLong(Changed::modified).reversed());
        return changed;
    }

    private static UUID playerOf(Path file) {
        String name = file.getFileName().toString();
        try {
            return UUID.fromString(name.substring(0, name.length() - ".json".length()));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static PlayerStatistics read(Path file) {
        try {
            JsonElement parsed = JsonParser.parseString(Files.readString(file));
            return parsed.isJsonObject() ? PlayerStatistics.of(parsed.getAsJsonObject()) : null;
        } catch (IOException | JsonParseException e) {
            return null;
        }
    }

    /** {@code usercache.json}: [{"name": "...", "uuid": "...", "expiresOn": "..."}, ...]. */
    private Map<UUID, String> cachedNames() {
        Map<UUID, String> names = new HashMap<>();
        Path file = platform.userCache();
        if (file == null || Files.notExists(file)) return names;
        try {
            JsonElement parsed = JsonParser.parseString(Files.readString(file));
            if (!(parsed instanceof JsonArray entries)) return names;
            for (JsonElement entry : entries) {
                if (!(entry instanceof JsonObject object) || !object.has("uuid") || !object.has("name")) continue;
                names.put(UUID.fromString(object.get("uuid").getAsString()), object.get("name").getAsString());
            }
        } catch (IOException | RuntimeException e) {
            // Being written right now; the names are there next time.
        }
        return names;
    }

    private void load() {
        try {
            String saved = storage.read(SENT_FILE);
            if (saved == null) return;
            for (Map.Entry<String, JsonElement> entry : JsonParser.parseString(saved).getAsJsonObject().entrySet()) {
                sent.put(UUID.fromString(entry.getKey()), entry.getValue().getAsLong());
            }
        } catch (IOException | RuntimeException e) {
            sent.clear(); // everyone is sent once more, which does no harm
        }
        known = sent.size();
    }

    private void save() {
        known = sent.size();
        JsonObject object = new JsonObject();
        sent.forEach((player, modified) -> object.addProperty(player.toString(), modified));
        try {
            storage.write(SENT_FILE, object.toString());
        } catch (IOException e) {
            log.warn("Can't save " + SENT_FILE + ": " + e.getMessage());
        }
    }
}
