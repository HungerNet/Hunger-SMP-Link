package com.hungersmplink.common.api;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Something a player just reached, to tell everyone on the server.
 *
 * @param title reads on after "reached", such as "100 hours played"
 * @param url   the player's page, or null
 */
public record Milestone(UUID player, String title, String url) {

    static final int MAX_TITLE = 80;
    private static final int MAX_URL = 300;

    /** Minecraft's old colour codes: the sign and the character after it. */
    private static final Pattern COLOUR_CODES = Pattern.compile("§.?", Pattern.DOTALL);
    /** Characters nobody sees: text direction, zero width, private use, halves of a pair. */
    private static final Pattern INVISIBLE = Pattern.compile("[\\p{Cf}\\p{Co}\\p{Cs}\\p{Cn}]");
    private static final Pattern SPACE = Pattern.compile("[\\p{Cc}\\p{Z}]+");

    /**
     * The usable milestones in an answer. They end up in everyone's chat, so whatever isn't as
     * expected is left out instead of shown. The player's name isn't read: the server knows it.
     */
    public static List<Milestone> read(JsonElement list) {
        if (list == null || !list.isJsonArray()) return List.of(); // an older API doesn't send them
        JsonArray items = list.getAsJsonArray();
        List<Milestone> found = new ArrayList<>(items.size());
        for (JsonElement item : items) {
            if (!item.isJsonObject()) continue;
            JsonObject object = item.getAsJsonObject();
            UUID player = uuid(ApiClient.text(object, "uuid", ""));
            String title = clean(ApiClient.text(object, "title", ""));
            if (player != null && !title.isEmpty()) found.add(new Milestone(player, title, webAddress(ApiClient.text(object, "url", null))));
        }
        return found;
    }

    static UUID uuid(String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** What {@link #read} takes. */
    public JsonObject json() {
        JsonObject object = new JsonObject();
        object.addProperty("uuid", player.toString());
        object.addProperty("title", title);
        if (url != null) object.addProperty("url", url);
        return object;
    }

    /** One line of plain text. */
    static String clean(String text) {
        String visible = INVISIBLE.matcher(COLOUR_CODES.matcher(text).replaceAll("")).replaceAll("");
        String line = SPACE.matcher(visible).replaceAll(" ").strip();
        return line.codePointCount(0, line.length()) <= MAX_TITLE
                ? line
                : line.substring(0, line.offsetByCodePoints(0, MAX_TITLE - 1)).strip() + "…";
    }

    /** A complete http(s) address, or null: the game refuses to open anything else. */
    static String webAddress(String value) {
        if (value == null || value.length() > MAX_URL) return null;
        try {
            URI uri = new URI(value);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            boolean web = (scheme.equals("https") || scheme.equals("http")) && uri.getHost() != null && uri.getUserInfo() == null;
            return web ? uri.toASCIIString() : null;
        } catch (URISyntaxException e) {
            return null;
        }
    }
}
