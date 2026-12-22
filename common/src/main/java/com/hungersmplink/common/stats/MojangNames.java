package com.hungersmplink.common.stats;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;

/**
 * Asks Mojang for the name behind a UUID, for players who last joined so long ago that the
 * server forgot it ({@code usercache.json} drops entries after a month).
 */
public final class MojangNames implements NameLookup, AutoCloseable {

    private static final String URL = "https://sessionserver.mojang.com/session/minecraft/profile/";

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    @Override
    public Answer nameOf(UUID player) {
        // Only version 4 UUIDs come from Mojang: not offline-mode players, not Bedrock ones.
        if (player.version() != 4) return Answer.UNKNOWN;
        HttpRequest request = HttpRequest.newBuilder(URI.create(URL + player.toString().replace("-", "")))
                .timeout(Duration.ofSeconds(5)).build();
        try {
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 204 || response.statusCode() == 404) return Answer.UNKNOWN;
            if (response.statusCode() != 200) return Answer.LATER;
            JsonObject profile = JsonParser.parseString(response.body()).getAsJsonObject();
            return Answer.of(profile.get("name").getAsString());
        } catch (IOException | JsonParseException | IllegalStateException | NullPointerException e) {
            return Answer.LATER;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Answer.LATER;
        }
    }

    @Override
    public void close() {
        http.shutdownNow();
    }
}
