package com.hungersmplink.common.api;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.hungersmplink.common.stats.PlayerStatistics;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * HungerNet's API for Minecraft servers ({@code /minecraft/bridge}). All calls wait for the
 * answer, so they belong on the mod's own threads, never on a server thread.
 *
 * <p>Redirects are not followed: the token only ever goes to the configured address.
 */
public final class ApiClient implements AutoCloseable {

    private static final Gson GSON = new Gson();
    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    /** The highest counts the API takes. Some servers set max-players to 2147483647. */
    static final int MAX_ONLINE = 100_000;
    static final int MAX_PLAYERS = 1_000_000;

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(TIMEOUT)
            .followRedirects(HttpClient.Redirect.NEVER)
            // The default asks servers without HTTPS to switch to HTTP/2, which the API's own server refuses.
            .version(HttpClient.Version.HTTP_1_1)
            .build();
    private final URI base;
    private final String token;
    private final String userAgent;
    private final Consumer<String> debug;

    /** @param debug receives a line per request, or null */
    public ApiClient(URI base, String token, String userAgent, Consumer<String> debug) {
        this.base = base;
        this.token = token;
        this.userAgent = userAgent;
        this.debug = debug;
    }

    public ReportAnswer report(ServerReport report) throws ApiException {
        JsonObject body = new JsonObject();
        body.addProperty("online", Math.clamp(report.online(), 0, MAX_ONLINE));
        body.addProperty("max_players", Math.clamp(report.maxPlayers(), 0, MAX_PLAYERS));
        body.addProperty("platform", clip(report.platform()));
        body.addProperty("minecraft_version", clip(report.minecraftVersion()));
        body.addProperty("mod_version", clip(report.modVersion()));
        body.addProperty("feast_and_famine", report.feastAndFamine());
        JsonArray players = new JsonArray();
        for (PlayerReport player : report.players()) players.add(json(player));
        body.add("players", players);
        JsonObject answer = call("POST", "/report", body);
        return new ReportAnswer(text(answer, "server", "HungerNet"), count(answer.get("accepted"), report.players().size()),
                Milestone.read(answer.get("milestones")), players(answer.get("resend")));
    }

    /** The configuration of Feast &amp; Famine and the state of its world, as that mod gives it. */
    public void feastAndFamine(JsonObject snapshot) throws ApiException {
        call("POST", "/feast-and-famine", snapshot);
    }

    /** What happened in its world, for the Discord bot. */
    public void feastAndFamineEvents(List<JsonObject> events) throws ApiException {
        JsonArray list = new JsonArray();
        events.forEach(list::add);
        JsonObject body = new JsonObject();
        body.add("events", list);
        call("POST", "/feast-and-famine/events", body);
    }

    public LinkCode linkCode(UUID player, String name) throws ApiException {
        JsonObject body = new JsonObject();
        body.addProperty("uuid", player.toString());
        body.addProperty("name", name);
        JsonObject answer = call("POST", "/link-codes", body);
        JsonElement seconds = answer.get("expires_seconds");
        return new LinkCode(text(answer, "code", ""), text(answer, "url", ""),
                seconds != null && seconds.isJsonPrimitive() ? seconds.getAsLong() : 600);
    }

    public PlayerState player(UUID player) throws ApiException {
        return state(call("GET", "/players/" + player, null));
    }

    public PlayerState setHidden(UUID player, String name, boolean hidden) throws ApiException {
        JsonObject body = new JsonObject();
        body.addProperty("name", name);
        body.addProperty("hidden", hidden);
        return state(call("PUT", "/players/" + player + "/privacy", body));
    }

    /** False when the player wasn't linked. */
    public boolean unlink(UUID player) throws ApiException {
        try {
            call("DELETE", "/players/" + player + "/link", null);
            return true;
        } catch (ApiException e) {
            if (e.status() == 404) return false;
            throw e;
        }
    }

    private JsonObject call(String method, String path, JsonObject body) throws ApiException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(base + "/minecraft/bridge" + path))
                .timeout(TIMEOUT)
                .header("Authorization", "Bearer " + token)
                .header("Accept", "application/json")
                .header("Content-Type", "application/json")
                .header("User-Agent", userAgent)
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body.toString()))
                .build();
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new ApiException(ApiException.UNREACHABLE, e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(), 0);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ApiException(ApiException.UNREACHABLE, "The server is stopping", 0);
        }
        if (debug != null) debug.accept(method + " " + path + " -> " + response.statusCode());
        JsonObject answer = parse(response.body());
        int status = response.statusCode();
        if (status / 100 == 2) {
            if (answer == null) throw new ApiException(ApiException.UNREACHABLE, "The answer isn't from HungerNet's API; check api-url", 0);
            return answer;
        }
        throw new ApiException(status, text(answer, "message", "HTTP " + status), retryAfter(response));
    }

    private static JsonObject parse(String body) {
        try {
            JsonElement parsed = GSON.fromJson(body, JsonElement.class);
            return parsed != null && parsed.isJsonObject() ? parsed.getAsJsonObject() : null;
        } catch (JsonParseException e) {
            return null;
        }
    }

    private static long retryAfter(HttpResponse<?> response) {
        try {
            return response.headers().firstValue("Retry-After").map(Long::parseLong).orElse(60L);
        } catch (NumberFormatException e) {
            return 60L;
        }
    }

    private static PlayerState state(JsonObject answer) {
        boolean hidden = answer.has("hidden") && answer.get("hidden").getAsBoolean();
        JsonElement account = answer.get("linked_to");
        if (account == null || !account.isJsonObject()) return new PlayerState(hidden, null, null);
        JsonObject person = account.getAsJsonObject();
        return new PlayerState(hidden, text(person, "username", "?"), text(person, "display_name", null));
    }

    private static int count(JsonElement value, int fallback) {
        try {
            return value == null || !value.isJsonPrimitive() ? fallback : value.getAsInt();
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static List<UUID> players(JsonElement list) {
        if (list == null || !list.isJsonArray()) return List.of();
        List<UUID> players = new ArrayList<>();
        for (JsonElement item : list.getAsJsonArray()) {
            UUID player = item.isJsonPrimitive() ? Milestone.uuid(item.getAsString()) : null;
            if (player != null) players.add(player);
        }
        return players;
    }

    public static String text(JsonObject object, String name, String fallback) {
        JsonElement value = object == null ? null : object.get(name);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : fallback;
    }

    private static String clip(String value) {
        return value == null || value.length() <= 32 ? value : value.substring(0, 32);
    }

    static JsonObject json(PlayerReport player) {
        JsonObject object = new JsonObject();
        object.addProperty("uuid", player.uuid().toString());
        object.addProperty("name", player.name());
        if (player.firstSeen() != null) object.addProperty("first_seen", player.firstSeen().toString());
        object.addProperty("last_seen", player.lastSeen().toString());
        PlayerStatistics statistics = player.statistics();
        JsonObject stats = new JsonObject();
        stats.addProperty("play_seconds", statistics.playSeconds());
        stats.addProperty("deaths", statistics.deaths());
        stats.addProperty("player_kills", statistics.playerKills());
        stats.addProperty("mob_kills", statistics.mobKills());
        stats.addProperty("distance_cm", statistics.distanceCm());
        stats.addProperty("blocks_mined", statistics.blocksMined());
        stats.addProperty("villager_trades", statistics.villagerTrades());
        if (player.centilevels() != null) stats.addProperty("xp_centilevels", player.centilevels());
        stats.addProperty("jumps", statistics.jumps());
        stats.addProperty("damage_dealt", statistics.damageDealt());
        stats.addProperty("items_crafted", statistics.itemsCrafted());
        stats.add("top_mined", counts(statistics.topMined()));
        stats.add("top_killed", counts(statistics.topKilled()));
        object.add("stats", stats);
        return object;
    }

    private static JsonObject counts(Map<String, Long> counts) {
        JsonObject object = new JsonObject();
        counts.forEach(object::addProperty);
        return object;
    }

    @Override
    public void close() {
        http.shutdownNow();
    }
}
