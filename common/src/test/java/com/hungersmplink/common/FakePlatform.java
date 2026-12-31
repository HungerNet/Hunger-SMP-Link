package com.hungersmplink.common;

import com.hungersmplink.common.message.LinkMessage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/** A server with a world folder and nobody on it, until a test says otherwise. */
final class FakePlatform implements Platform {

    final Path folder;
    final Map<UUID, String> online = new ConcurrentHashMap<>();
    final Set<UUID> vanished = ConcurrentHashMap.newKeySet();
    final Map<UUID, String> remembered = new ConcurrentHashMap<>();
    final List<String> chat = new CopyOnWriteArrayList<>();
    final List<LinkMessage> messages = new CopyOnWriteArrayList<>();
    /** What everyone was shown. */
    final List<LinkMessage> broadcasts = new CopyOnWriteArrayList<>();

    volatile int maxPlayers = 50;
    /** Where in the world the statistics are. */
    volatile String stats = "stats";

    FakePlatform(Path folder) throws IOException {
        this.folder = folder;
        Files.createDirectories(statisticsFolder());
    }

    void statistics(UUID player, String json, long modified) throws IOException {
        Path file = statisticsFolder().resolve(player + ".json");
        Files.writeString(file, json);
        Files.setLastModifiedTime(file, FileTime.fromMillis(modified));
    }

    @Override
    public String name() {
        return "Paper";
    }

    @Override
    public String minecraftVersion() {
        return "1.21.11";
    }

    @Override
    public Online online() {
        return new Online(online.size() - vanished.size(), maxPlayers, Map.copyOf(online), Set.copyOf(vanished));
    }

    volatile ClassLoader feastAndFamine;

    @Override
    public ClassLoader feastAndFamine() {
        return feastAndFamine;
    }

    @Override
    public Path statisticsFolder() {
        return folder.resolve("world").resolve(stats);
    }

    @Override
    public Path userCache() {
        return folder.resolve("usercache.json");
    }

    @Override
    public String knownName(UUID player) {
        return remembered.get(player);
    }

    @Override
    public void send(UUID player, List<LinkMessage> lines) {
        messages.addAll(lines);
        lines.forEach(line -> chat.add(line.plain().strip()));
    }

    @Override
    public void broadcast(LinkMessage message) {
        broadcasts.add(message);
    }

    boolean said(String text) {
        return chat.stream().anyMatch(line -> line.contains(text));
    }
}
