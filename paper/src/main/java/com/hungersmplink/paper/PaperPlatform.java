package com.hungersmplink.paper;

import com.hungersmplink.common.Platform;
import com.hungersmplink.common.message.LinkMessage;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.metadata.MetadataValue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Paper / Purpur / Folia. Only uses parts of the API that work from any thread: the list of
 * online players is a concurrent view, and offline players are read from their files.
 */
final class PaperPlatform implements Platform {

    private volatile Path statistics;

    @Override
    public String name() {
        return Bukkit.getName();
    }

    @Override
    public String minecraftVersion() {
        return Bukkit.getMinecraftVersion();
    }

    @Override
    public Online online() {
        Map<UUID, String> names = new HashMap<>();
        Set<UUID> vanished = new HashSet<>();
        for (Player player : Bukkit.getOnlinePlayers()) {
            names.put(player.getUniqueId(), player.getName());
            if (vanished(player)) vanished.add(player.getUniqueId());
        }
        return new Online(names.size() - vanished.size(), Bukkit.getMaxPlayers(), names, vanished);
    }

    /** The metadata every vanish plugin sets, so the public count doesn't give them away. */
    private static boolean vanished(Player player) {
        for (MetadataValue value : player.getMetadata("vanished")) {
            if (value.asBoolean()) return true;
        }
        return false;
    }

    @Override
    public ClassLoader feastAndFamine() {
        org.bukkit.plugin.Plugin plugin = Bukkit.getPluginManager().getPlugin("FeastAndFamine");
        return plugin == null ? null : plugin.getClass().getClassLoader();
    }

    @Override
    public Path statisticsFolder() {
        Path known = statistics;
        if (known != null) return known;
        List<World> worlds = Bukkit.getWorlds();
        if (worlds.isEmpty()) return null;
        return statistics = statisticsFolder(worlds.getFirst().getWorldFolder().toPath().toAbsolutePath().normalize());
    }

    /**
     * {@code <level>/stats}, or {@code <level>/players/stats} from Minecraft 26.1 on. There the
     * folder of a world is inside the level ({@code <level>/dimensions/minecraft/overworld}),
     * so look upwards for the one with {@code level.dat}.
     */
    static Path statisticsFolder(Path world) {
        Path level = world;
        for (Path folder = world; folder != null; folder = folder.getParent()) {
            if (Files.exists(folder.resolve("level.dat"))) {
                level = folder;
                break;
            }
        }
        // 26.1 moves the old folder when it first opens a world, so the new place wins.
        Path players = level.resolve("players");
        return Files.isDirectory(players) ? players.resolve("stats") : level.resolve("stats");
    }

    @Override
    public Path userCache() {
        return Path.of("usercache.json").toAbsolutePath();
    }

    @Override
    public String knownName(UUID player) {
        return Bukkit.getOfflinePlayer(player).getName();
    }

    @Override
    public Instant firstJoined(UUID player) {
        long first = Bukkit.getOfflinePlayer(player).getFirstPlayed();
        return first > 0 ? Instant.ofEpochMilli(first) : null;
    }

    @Override
    public void send(UUID player, List<LinkMessage> messages) {
        Player online = Bukkit.getPlayer(player);
        if (online == null) return;
        for (LinkMessage message : messages) online.sendMessage(PaperMessages.render(message));
    }

    /** Player by player: {@code Bukkit.broadcast} would print it on the console too. */
    @Override
    public void broadcast(LinkMessage message) {
        Component line = PaperMessages.render(message);
        for (Player player : Bukkit.getOnlinePlayers()) player.sendMessage(line);
    }
}
