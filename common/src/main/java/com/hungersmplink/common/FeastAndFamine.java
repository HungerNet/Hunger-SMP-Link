package com.hungersmplink.common;

import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.hungersmplink.common.api.ApiClient;
import com.hungersmplink.common.api.ApiException;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.Consumer;

/**
 * Sends what Feast &amp; Famine is doing, if it's on this server: its configuration and the state
 * of its world for hungersmp.com, and its events for the Discord bot.
 *
 * <p>It's read through the mod's own API ({@code com.feastandfamine.api.FeastAndFamineApi}) by
 * reflection, so neither needs the other. The API's listeners run on the server thread and only
 * leave a note here.
 */
final class FeastAndFamine implements AutoCloseable {

    private static final String API = "com.feastandfamine.api.FeastAndFamineApi";
    /** News kept while HungerNet can't be reached. */
    static final int MAX_WAITING = 500;
    /** Nobody wants to read older news. */
    static final Duration NEWS_AGE = Duration.ofHours(1);
    /** What the API takes at once. */
    static final int EVENTS_AT_ONCE = 50;
    private static final int RETRY_SECONDS = 60;

    private record Event(Instant at, JsonObject body) {}

    private final LinkService service;
    private final Platform platform;
    private final Runnable changed;
    private final Deque<Event> waiting = new ArrayDeque<>();
    private final List<Runnable> stops = new ArrayList<>();

    private ClassLoader found;
    private volatile Class<?> api;
    private ApiClient sentTo;
    private JsonObject sent;
    private Instant sentAt = Instant.EPOCH;
    private Instant waitUntil = Instant.MIN;
    private volatile Instant lastSent;
    private volatile String version;
    private volatile String problem;

    /** @param changed called on the server thread when there is something new to send */
    FeastAndFamine(LinkService service, Platform platform, Runnable changed) {
        this.service = service;
        this.platform = platform;
        this.changed = changed;
    }

    /** Looks for the mod. It may start after this one. */
    synchronized boolean find() {
        ClassLoader loader = platform.feastAndFamine();
        if (loader == found) return api != null;
        close();
        found = loader;
        if (loader == null) return false;
        try {
            Class<?> type = Class.forName(API, true, loader);
            stops.add((Runnable) type.getMethod("onChange", Runnable.class).invoke(null, changed));
            stops.add((Runnable) type.getMethod("onEvent", Consumer.class).invoke(null, (Consumer<String>) this::heard));
            api = type;
            problem = null;
            service.log().info("Found Feast & Famine");
        } catch (ReflectiveOperationException | LinkageError e) {
            problem = "This Feast & Famine is too old for HungerNet; it needs 1.0-dev.15 or newer";
            service.log().warn(problem);
        }
        return api != null;
    }

    /** On the server thread. */
    private void heard(String json) {
        try {
            JsonObject body = JsonParser.parseString(json).getAsJsonObject();
            synchronized (waiting) {
                if (waiting.size() >= MAX_WAITING) waiting.removeFirst();
                waiting.addLast(new Event(Instant.now(), body));
            }
        } catch (JsonParseException | IllegalStateException e) {
            service.log().warn("Can't read an event of Feast & Famine: " + e.getMessage());
            return;
        }
        changed.run();
    }

    /** Whether HungerNet should show it at all. */
    boolean shown() {
        return find() && !service.config().feastAndFamine().isEmpty();
    }

    /** Sends what is new. Only on the mod's own threads. */
    synchronized void send(ApiClient current, Instant now) throws ApiException {
        if (!shown()) {
            synchronized (waiting) {
                waiting.clear();
            }
            return;
        }
        if (current == sentTo && now.isBefore(waitUntil)) return;
        JsonObject snapshot = snapshot();
        if (snapshot != null) {
            JsonObject compared = timeless(snapshot);
            boolean again = Duration.between(sentAt, now).toMillis() >= service.config().reportSeconds() * 1_000L;
            if (current != sentTo || again || !compared.equals(sent)) {
                sentTo = current;
                sent = null;
                current.feastAndFamine(snapshot);
                problem = null;
                sent = compared;
                sentAt = now;
                lastSent = Instant.now();
            }
        }
        news(current, now);
    }

    private void news(ApiClient current, Instant now) throws ApiException {
        while (true) {
            List<Event> batch = new ArrayList<>();
            synchronized (waiting) {
                waiting.removeIf(event -> event.at().isBefore(now.minus(NEWS_AGE)));
                for (Event event : waiting) {
                    if (batch.size() == EVENTS_AT_ONCE) break;
                    batch.add(event);
                }
            }
            if (batch.isEmpty()) return;
            try {
                current.feastAndFamineEvents(batch.stream().map(Event::body).toList());
            } catch (ApiException e) {
                // Refused as invalid: trying again won't help.
                if (e.status() != 422) throw e;
                service.log().warn("HungerNet didn't accept news of Feast & Famine: " + e.getMessage());
            }
            synchronized (waiting) {
                waiting.removeAll(batch);
            }
        }
    }

    /** What config.yaml allows of the mod's snapshot; null while there is none. */
    private JsonObject snapshot() {
        try {
            String json = (String) api.getMethod("snapshot").invoke(null);
            if (json == null) return null;
            JsonObject snapshot = JsonParser.parseString(json).getAsJsonObject();
            version = ApiClient.text(snapshot, "mod_version", null);
            for (String part : Config.FEAST_AND_FAMINE) {
                if (!service.config().feastAndFamine().contains(part)) snapshot.add(part, JsonNull.INSTANCE);
            }
            return snapshot;
        } catch (ReflectiveOperationException | JsonParseException | IllegalStateException e) {
            String message = "Can't read Feast & Famine: " + (e.getCause() == null ? e : e.getCause());
            if (!message.equals(problem)) service.log().warn(message);
            problem = message;
            return null;
        }
    }

    /** Without what changes all the time. */
    private static JsonObject timeless(JsonObject snapshot) {
        JsonObject copy = snapshot.deepCopy();
        if (copy.get("world") instanceof JsonObject world) world.remove("age_seconds");
        return copy;
    }

    /** The server has a report less on its way when this fails; {@link LinkService} says why it can't be reached. */
    synchronized void failed(ApiException e, Instant now) {
        waitUntil = now.plusSeconds(RETRY_SECONDS);
        if (e.status() == ApiException.UNREACHABLE || e.tokenRefused()) return;
        String message = "HungerNet didn't accept Feast & Famine (" + e.status() + ": " + e.getMessage() + ")";
        if (!message.equals(problem)) service.log().warn(message);
        problem = message;
    }

    /** For {@code smplink status}; null when the mod isn't there. Doesn't wait: a server thread asks. */
    String status() {
        if (api == null) return problem;
        if (service.config().feastAndFamine().isEmpty()) return "not shown (config.yaml)";
        if (problem != null) return problem;
        String name = version == null ? "found" : version;
        Instant last = lastSent;
        return last == null ? name + ", nothing sent yet" : name + ", sent " + Duration.between(last, Instant.now()).toSeconds() + " s ago";
    }

    @Override
    public synchronized void close() {
        stops.forEach(Runnable::run);
        stops.clear();
        api = null;
        found = null;
        problem = null;
        sent = null;
    }
}
