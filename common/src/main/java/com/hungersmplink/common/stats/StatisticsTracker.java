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
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Finds the players whose statistics changed since they were last sent.
 *
 * <p>The server writes each player's statistics file when they leave and on every autosave, so
 * its modification time says when they changed. The times already sent are kept in
 * {@code storage/sent.json}, so a restart doesn't send everyone again (an update that sends more about them does), and the players who hid
 * their statistics in {@code storage/hidden.json}: those are never sent.
 *
 * <p>Methods that touch files or look up names are for the mod's own threads; {@link #waiting}
 * and {@link #known} never wait and may be called anywhere.
 */
public final class StatisticsTracker {

    static final String SENT_FILE = "sent.json";
    static final String HIDDEN_FILE = "hidden.json";
    /** Raise this when {@link PlayerReport} gets something new, so that everyone is sent again. */
    static final int CONTENTS = 3;
    private static final String CONTENTS_KEY = "contents";
    /** Mojang limits lookups; the rest wait for the next report. */
    static final int LOOKUPS_PER_PASS = 20;
    /** The report, and with it the player count, waits for the lookups, so they stop after this. */
    static final Duration LOOKUP_TIME = Duration.ofSeconds(3);
    /** What the API accepts. */
    private static final Pattern NAME = Pattern.compile("[^\\s\\x00-\\x1f<>]{1,32}");

    private record Changed(UUID player, Path file, long modified, long created) {}

    private final Platform platform;
    private final Storage storage;
    private final NameLookup lookup;
    private final Logger log;
    private final Map<UUID, Long> sent = new HashMap<>();
    private final Set<UUID> hidden = new HashSet<>();
    /** To send again although a report with them may be on its way: asked for since the last scan. */
    private final Set<UUID> again = new HashSet<>();
    private boolean everyoneAgain;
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
        again.clear();
        everyoneAgain = false;
        List<Changed> changed = scan();
        waiting = changed.size();
        if (changed.isEmpty()) return List.of();
        Map<UUID, String> names = new HashMap<>(cachedNames());
        names.putAll(platform.online().names());
        List<PlayerReport> reports = new ArrayList<>();
        int lookups = 0;
        long lookupsEnd = System.nanoTime() + LOOKUP_TIME.toNanos();
        boolean nameless = false;
        for (Changed entry : changed) {
            if (reports.size() >= limit) break;
            String name = names.get(entry.player());
            if (name == null) name = platform.knownName(entry.player());
            if (name == null) {
                if (lookups++ >= LOOKUPS_PER_PASS || System.nanoTime() - lookupsEnd > 0) continue;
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
            reports.add(new PlayerReport(entry.player(), name, firstSeen.isAfter(lastSeen) ? lastSeen : firstSeen, lastSeen, statistics,
                    Experience.centilevels(entry.file(), entry.player())));
        }
        if (nameless) save();
        return reports;
    }

    /** HungerNet has these now. */
    public synchronized void sent(Collection<PlayerReport> reports) {
        if (reports.isEmpty()) return;
        if (everyoneAgain) return;
        for (PlayerReport report : reports) {
            if (!hidden.contains(report.uuid()) && !again.contains(report.uuid())) {
                sent.put(report.uuid(), report.lastSeen().toEpochMilli());
            }
        }
        waiting = Math.max(0, waiting - reports.size());
        save();
    }

    /** Send this player again with the next report. */
    public synchronized void again(UUID player) {
        again.add(player);
        if (sent.remove(player) != null) save();
    }

    /**
     * Whether this player hides their statistics. HungerNet deletes them then, so they're sent
     * once more when that ends.
     */
    public synchronized void hidden(UUID player, boolean hides) {
        if (!(hides ? hidden.add(player) : hidden.remove(player))) return;
        JsonArray players = new JsonArray();
        hidden.forEach(uuid -> players.add(uuid.toString()));
        write(HIDDEN_FILE, players);
        again(player);
    }

    /** Who hides their statistics, as far as the mod knows. */
    public synchronized Set<UUID> hidden() {
        return Set.copyOf(hidden);
    }

    /** Send everyone again. */
    public synchronized void everyoneAgain() {
        everyoneAgain = true;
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
                if (player == null || hidden.contains(player)) continue;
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
            if (saved == null) saved = "{}";
            JsonObject players = JsonParser.parseString(saved).getAsJsonObject();
            JsonElement contents = players.remove(CONTENTS_KEY);
            if (contents != null && contents.getAsInt() == CONTENTS) {
                for (Map.Entry<String, JsonElement> entry : players.entrySet()) {
                    sent.put(UUID.fromString(entry.getKey()), entry.getValue().getAsLong());
                }
            }
        } catch (IOException | RuntimeException e) {
            sent.clear(); // everyone is sent once more, which does no harm
        }
        known = sent.size();
        try {
            String saved = storage.read(HIDDEN_FILE);
            if (saved == null) return;
            for (JsonElement player : JsonParser.parseString(saved).getAsJsonArray()) hidden.add(UUID.fromString(player.getAsString()));
        } catch (IOException | RuntimeException e) {
            // HungerNet still knows, and leaves them out of what it accepts.
            log.warn("Can't read " + HIDDEN_FILE + ": " + e.getMessage());
        }
    }

    private void save() {
        known = sent.size();
        JsonObject object = new JsonObject();
        object.addProperty(CONTENTS_KEY, CONTENTS);
        sent.forEach((player, modified) -> object.addProperty(player.toString(), modified));
        write(SENT_FILE, object);
    }

    private void write(String file, JsonElement contents) {
        try {
            storage.write(file, contents.toString());
        } catch (IOException e) {
            log.warn("Can't save " + file + ": " + e.getMessage());
        }
    }
}
