package com.hungersmplink.common;

import com.google.gson.JsonParser;
import com.hungersmplink.common.api.PlayerReport;
import com.hungersmplink.common.stats.NameLookup;
import com.hungersmplink.common.stats.PlayerStatistics;
import com.hungersmplink.common.stats.StatisticsTracker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StatisticsTest {

    private static final long THEN = 1_700_000_000_000L;
    private static final UUID A = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID B = UUID.fromString("22222222-2222-4222-8222-222222222222");

    @TempDir
    Path folder;

    private FakePlatform platform;
    private final List<UUID> asked = new ArrayList<>();
    private NameLookup.Answer answer = NameLookup.Answer.UNKNOWN;

    @BeforeEach
    void setUp() throws IOException {
        platform = new FakePlatform(folder);
    }

    private StatisticsTracker tracker() {
        return new StatisticsTracker(platform, new Storage(folder), player -> {
            asked.add(player);
            return answer;
        }, (level, message) -> {});
    }

    private static PlayerStatistics read(String json) {
        return PlayerStatistics.of(JsonParser.parseString(json).getAsJsonObject());
    }

    @Test
    void addsUpAPlayersFile() {
        PlayerStatistics statistics = read("""
                {"DataVersion": 4671, "stats": {
                  "minecraft:custom": {"minecraft:play_time": 1234567, "minecraft:deaths": 4, "minecraft:player_kills": 2,
                    "minecraft:mob_kills": 90, "minecraft:walk_one_cm": 1000, "minecraft:aviate_one_cm": 500, "minecraft:jump": 7,
                    "minecraft:damage_dealt": 333, "minecraft:traded_with_villager": 17, "minecraft:leave_game": 12},
                  "minecraft:mined": {"minecraft:stone": 100, "minecraft:dirt": 20, "minecraft:oak_log": 30, "minecraft:sand": 5,
                    "minecraft:gravel": 4, "minecraft:clay": 3, "Bad Id": 900},
                  "minecraft:crafted": {"minecraft:torch": 64, "minecraft:chest": 1},
                  "minecraft:killed": {"minecraft:zombie": 50}}}
                """);
        assertEquals(61728, statistics.playSeconds());
        assertEquals(1500, statistics.distanceCm());
        assertEquals(1062, statistics.blocksMined());
        assertEquals(65, statistics.itemsCrafted());
        assertEquals(17, statistics.villagerTrades());
        assertEquals(List.of("minecraft:stone", "minecraft:oak_log", "minecraft:dirt", "minecraft:sand", "minecraft:gravel"),
                List.copyOf(statistics.topMined().keySet()));
        assertEquals(Map.of("minecraft:zombie", 50L), statistics.topKilled());
        assertEquals(List.of(4L, 2L, 90L, 7L, 333L), List.of(statistics.deaths(), statistics.playerKills(),
                statistics.mobKills(), statistics.jumps(), statistics.damageDealt()));
    }

    @Test
    void survivesOddFiles() {
        for (String json : List.of("{}", "{\"stats\": []}", "{\"stats\": {\"minecraft:custom\": 5}}",
                "{\"stats\": {\"minecraft:custom\": {\"minecraft:deaths\": \"many\", \"minecraft:play_time\": -5}}}")) {
            assertEquals(0, read(json).deaths());
            assertEquals(0, read(json).playSeconds());
        }
        String huge = "{\"stats\": {\"minecraft:mined\": {\"a:b\": 9e30, \"a:c\": 9e30}}}";
        assertEquals(1L << 61, read(huge).blocksMined());
    }

    @Test
    void findsWhoChanged() throws IOException {
        platform.online.put(A, "Anna");
        platform.remembered.put(B, "Ben");
        platform.statistics(A, "{}", THEN);
        platform.statistics(B, "{}", THEN + 1000);
        Files.writeString(platform.statisticsFolder().resolve("notes.json"), "{}");
        StatisticsTracker tracker = tracker();
        List<PlayerReport> changed = tracker.changed(10);
        assertEquals(List.of("Ben", "Anna"), changed.stream().map(PlayerReport::name).toList());
        assertEquals(1, tracker.changed(1).size());
        assertEquals(2, tracker.changed(10).size()); // until they arrived
        tracker.sent(changed);
        assertEquals(List.of(), tracker.changed(10));
        platform.statistics(A, "{}", THEN + 5000);
        assertEquals(List.of("Anna"), tracker().changed(10).stream().map(PlayerReport::name).toList()); // also after a restart
        tracker.again(B);
        assertEquals(2, tracker.changed(10).size());
    }

    @Test
    void anUpdateThatSendsMoreSendsEveryoneOnce() throws IOException {
        platform.online.put(A, "Anna");
        platform.statistics(A, "{}", THEN);
        new Storage(folder).write("sent.json", "{\"contents\": 2, \"" + A + "\": " + THEN + "}"); // as 1.2.0 wrote it
        StatisticsTracker tracker = tracker();
        List<PlayerReport> changed = tracker.changed(10);
        assertEquals(1, changed.size());
        tracker.sent(changed);
        assertEquals(List.of(), tracker().changed(10));
    }

    private Long centilevels() {
        return tracker().changed(10).getFirst().centilevels();
    }

    @Test
    void theLevelComesFromThePlayersOwnFile() throws IOException {
        platform.online.put(A, "Anna");
        platform.statistics(A, "{}", THEN);
        assertNull(centilevels()); // the player is sent all the same
        Path old = folder.resolve("world").resolve("playerdata");
        PlayerFile.write(old, A, 34, 0.619f);
        assertEquals(3461, centilevels());
        PlayerFile.write(old, A, 29, 0.99999994f);
        assertEquals(2999, centilevels());
        PlayerFile.write(old, A, -1, Float.NaN);
        assertEquals(0, centilevels());
        PlayerFile.write(old, A, Integer.MAX_VALUE, 7);
        assertEquals(Integer.MAX_VALUE * 100L + 99, centilevels());

        byte[] whole = Files.readAllBytes(old.resolve(A + ".dat"));
        Files.write(old.resolve(A + ".dat"), Arrays.copyOf(whole, 60));
        assertNull(centilevels());
        Files.writeString(old.resolve(A + ".dat"), "not a player");
        assertNull(centilevels());
    }

    @Test
    void theLevelIsFoundWhereNewerVersionsKeepIt() throws IOException {
        platform.online.put(A, "Anna");
        platform.stats = "players/stats";
        Files.createDirectories(platform.statisticsFolder());
        platform.statistics(A, "{}", THEN);
        PlayerFile.write(folder.resolve("world").resolve("players").resolve("data"), A, 50, 0.5f);
        assertEquals(5050, centilevels());
    }

    @Test
    void aFileBeingWrittenIsReadNextTime() throws IOException {
        platform.online.put(A, "Anna");
        platform.statistics(A, "{\"stats\": {\"minecraft:cus", THEN);
        StatisticsTracker tracker = tracker();
        assertEquals(List.of(), tracker.changed(10));
        platform.statistics(A, "{\"stats\": {}}", THEN);
        assertEquals(1, tracker.changed(10).size());
    }

    @Test
    void namesComeFromTheServerFirst() throws IOException {
        platform.statistics(A, "{}", THEN);
        platform.statistics(B, "{}", THEN + 1);
        Files.writeString(platform.userCache(), "[{\"name\": \"Cached\", \"uuid\": \"" + A + "\", \"expiresOn\": \"x\"}, 5]");
        answer = NameLookup.Answer.of("Looked_Up");
        assertEquals(List.of("Looked_Up", "Cached"), tracker().changed(10).stream().map(PlayerReport::name).toList());
        assertEquals(List.of(B), asked);
        platform.online.put(A, "Renamed");
        assertEquals("Renamed", tracker().changed(10).get(1).name());
    }

    @Test
    void playersNobodyKnowsAreSkippedForGood() throws IOException {
        platform.statistics(A, "{}", THEN);
        answer = NameLookup.Answer.LATER;
        StatisticsTracker tracker = tracker();
        assertEquals(List.of(), tracker.changed(10));
        tracker.changed(10);
        assertEquals(2, asked.size()); // Mojang didn't answer: ask again
        answer = NameLookup.Answer.UNKNOWN;
        tracker.changed(10);
        tracker.changed(10);
        assertEquals(3, asked.size());
        assertEquals(List.of(), tracker().changed(10));
        assertEquals(3, asked.size());
        platform.online.put(A, "bad name<b>"); // offline-mode servers allow almost anything
        platform.statistics(A, "{}", THEN + 1);
        assertEquals(List.of(), tracker().changed(10));
    }

    @Test
    void slowLookupsDoNotHoldUpTheReport() throws IOException {
        for (int i = 0; i < 20; i++) platform.statistics(new UUID(0x4000L, 0x8000000000000000L | i), "{}", THEN + i);
        StatisticsTracker tracker = new StatisticsTracker(platform, new Storage(folder), player -> {
            asked.add(player);
            try {
                Thread.sleep(400);
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
            return NameLookup.Answer.of("Found" + asked.size());
        }, (level, message) -> {});
        int found = tracker.changed(100).size();
        assertTrue(found > 0 && found < 12, "looked up " + found);
        assertEquals(found, asked.size());
    }
}
