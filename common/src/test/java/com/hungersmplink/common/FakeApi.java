package com.hungersmplink.common;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/** Stands in for HungerNet's {@code /minecraft/bridge}, with the same answers. */
final class FakeApi implements AutoCloseable {

    static final String TOKEN = "hnmc_0123456789abcdefghijABCDEFGHIJ-_";

    record Request(String method, String path, String authorization, String userAgent, JsonObject body) {}

    final List<Request> requests = new CopyOnWriteArrayList<>();
    final Map<String, String> linked = new HashMap<>();
    final List<String> hidden = new ArrayList<>();
    volatile String token = TOKEN;
    /** Answers every request with this status while it isn't 0. */
    volatile int broken;
    /** Answers Feast & Famine with this. */
    volatile int faf = 200;
    /** Refuses reports that include this player. */
    volatile String refusedPlayer;
    /** The answer's {@code milestones} as JSON; null for an API that doesn't know them yet. */
    volatile String milestones;
    /** The answer's {@code resend}. */
    volatile String resend;
    /** Runs while a report is being answered. */
    volatile Runnable whileReporting = () -> {};
    private final HttpServer server;

    FakeApi() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/api/v1/minecraft/bridge", exchange -> {
            String path = exchange.getRequestURI().getPath().substring("/api/v1/minecraft/bridge".length());
            String text = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            JsonObject body = text.isEmpty() ? new JsonObject() : JsonParser.parseString(text).getAsJsonObject();
            Request request = new Request(exchange.getRequestMethod(), path,
                    exchange.getRequestHeaders().getFirst("Authorization"),
                    exchange.getRequestHeaders().getFirst("User-Agent"), body);
            requests.add(request);
            if (path.equals("/report")) whileReporting.run();
            // The real API's server refuses these.
            boolean upgrade = exchange.getRequestHeaders().containsKey("Upgrade");
            Object[] answer = upgrade ? new Object[] {400, "Invalid HTTP request received."} : answer(request);
            byte[] bytes = answer[1].toString().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            if ((int) answer[0] == 429) exchange.getResponseHeaders().set("Retry-After", "240");
            exchange.sendResponseHeaders((int) answer[0], bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
    }

    private synchronized Object[] answer(Request request) {
        if (broken != 0) return new Object[] {broken, "{\"message\": \"Broken\"}"};
        if (!("Bearer " + token).equals(request.authorization())) {
            return new Object[] {401, "{\"message\": \"Unknown or replaced server token\"}"};
        }
        if (request.path().startsWith("/feast-and-famine")) {
            if (faf != 200) return new Object[] {faf, "{\"message\": \"No\"}"};
            return new Object[] {200, "{\"server\": \"Hunger SMP\"}"};
        }
        String[] parts = request.path().split("/");
        if (request.path().equals("/report")) {
            if (refusedPlayer != null && request.body().toString().contains(refusedPlayer)) {
                return new Object[] {422, "{\"message\": \"Invalid\"}"};
            }
            long accepted = request.body().getAsJsonArray("players").asList().stream()
                    .filter(player -> !hidden.contains(player.getAsJsonObject().get("uuid").getAsString())).count();
            return new Object[] {200, "{\"server\": \"Hunger SMP\", \"accepted\": " + accepted
                    + (resend == null ? "" : ", \"resend\": " + resend) + (milestones == null ? "" : ", \"milestones\": " + milestones) + "}"};
        }
        if (request.path().equals("/link-codes")) {
            return new Object[] {200, "{\"code\": \"BCDF-2345\", \"url\": \"https://account.hungernet.dev/minecraft#code=BCDF-2345\", \"expires_seconds\": 600}"};
        }
        String player = parts[2];
        if (request.method().equals("PUT")) {
            hidden.remove(player);
            if (request.body().get("hidden").getAsBoolean()) hidden.add(player);
        }
        if (request.method().equals("DELETE") && linked.remove(player) == null) {
            return new Object[] {404, "{\"message\": \"That player isn't linked\"}"};
        }
        String account = linked.get(player);
        return new Object[] {200, "{\"hidden\": " + hidden.contains(player) + ", \"linked_to\": "
                + (account == null ? "null" : "{\"username\": \"" + account + "\", \"display_name\": \"Alex P\"}") + "}"};
    }

    /** As on the website: the mod isn't told. */
    synchronized void hide(String player, boolean hide) {
        hidden.remove(player);
        if (hide) hidden.add(player);
    }

    synchronized void link(String player, String account) {
        linked.put(player, account);
    }

    List<Request> to(String path) {
        return requests.stream().filter(request -> request.path().equals(path)).toList();
    }

    String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/api/v1";
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
