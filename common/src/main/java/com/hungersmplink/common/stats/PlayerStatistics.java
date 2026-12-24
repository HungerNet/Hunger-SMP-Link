package com.hungersmplink.common.stats;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Totals from a player's vanilla statistics file, the ones shown on the leaderboards and player
 * pages. Nothing else is read from it, and nothing about where a player is.
 */
public record PlayerStatistics(
        long playSeconds, long deaths, long playerKills, long mobKills, long distanceCm, long blocksMined,
        long villagerTrades, long jumps, long damageDealt, long itemsCrafted, Map<String, Long> topMined, Map<String, Long> topKilled) {

    static final int TOP = 5;
    private static final int TICKS_PER_SECOND = 20;
    /** More than anyone reaches, and two of them still fit in a long. */
    private static final long MOST = 1L << 61;
    private static final Pattern ID = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]{1,60}");

    /** @param file the contents of {@code <uuid>.json}: {@code {"stats": {"minecraft:custom": {...}, ...}}} */
    public static PlayerStatistics of(JsonObject file) {
        JsonObject stats = section(file, "stats");
        JsonObject custom = section(stats, "minecraft:custom");
        long distance = 0;
        for (Map.Entry<String, JsonElement> entry : custom.entrySet()) {
            // walk_one_cm, sprint_one_cm, aviate_one_cm, horse_one_cm, ...
            if (entry.getKey().endsWith("_one_cm")) distance = add(distance, count(entry.getValue()));
        }
        return new PlayerStatistics(
                count(custom.get("minecraft:play_time")) / TICKS_PER_SECOND,
                count(custom.get("minecraft:deaths")),
                count(custom.get("minecraft:player_kills")),
                count(custom.get("minecraft:mob_kills")),
                distance,
                sum(section(stats, "minecraft:mined")),
                count(custom.get("minecraft:traded_with_villager")),
                count(custom.get("minecraft:jump")),
                count(custom.get("minecraft:damage_dealt")),
                sum(section(stats, "minecraft:crafted")),
                top(section(stats, "minecraft:mined")),
                top(section(stats, "minecraft:killed")));
    }

    private static JsonObject section(JsonObject parent, String name) {
        JsonElement value = parent.get(name);
        return value != null && value.isJsonObject() ? value.getAsJsonObject() : new JsonObject();
    }

    private static long count(JsonElement value) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) return 0;
        double number = value.getAsDouble();
        return number <= 0 || Double.isNaN(number) ? 0 : (long) Math.min(number, MOST);
    }

    private static long add(long a, long b) {
        return Math.min(a + b, MOST);
    }

    private static long sum(JsonObject counts) {
        long total = 0;
        for (Map.Entry<String, JsonElement> entry : counts.entrySet()) total = add(total, count(entry.getValue()));
        return total;
    }

    private static Map<String, Long> top(JsonObject counts) {
        Map<String, Long> highest = new LinkedHashMap<>();
        counts.entrySet().stream()
                .filter(entry -> ID.matcher(entry.getKey()).matches() && count(entry.getValue()) > 0)
                .sorted((a, b) -> Long.compare(count(b.getValue()), count(a.getValue())))
                .limit(TOP)
                .forEach(entry -> highest.put(entry.getKey(), count(entry.getValue())));
        return highest;
    }
}
