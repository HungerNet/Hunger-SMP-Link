package com.hungersmplink.fabric;

import com.hungersmplink.common.Platform;
import com.hungersmplink.common.message.LinkMessage;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Fabric. The player list belongs to the server thread, so it's read there. */
final class FabricPlatform implements Platform {

    private final MinecraftServer server;
    private volatile Online last = new Online(0, 0, Map.of(), Set.of());

    FabricPlatform(MinecraftServer server) {
        this.server = server;
    }

    @Override
    public String name() {
        return "Fabric";
    }

    @Override
    public String minecraftVersion() {
        return server.getServerVersion();
    }

    @Override
    public Online online() {
        if (server.isSameThread()) return last = read();
        try {
            return last = server.submit(this::read).get(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException | RuntimeException e) {
            // A server that hangs or is stopping: who was on a moment ago.
        }
        return last;
    }

    private Online read() {
        Map<UUID, String> names = new HashMap<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            names.put(player.getUUID(), player.getName().getString());
        }
        return new Online(names.size(), server.getPlayerList().getMaxPlayers(), names, Set.of());
    }

    /** All mods share one class loader. */
    @Override
    public ClassLoader feastAndFamine() {
        return FabricLoader.getInstance().isModLoaded("feastandfamine") ? getClass().getClassLoader() : null;
    }

    @Override
    public Path statisticsFolder() {
        return server.getWorldPath(LevelResource.PLAYER_STATS_DIR); // "stats", "players/stats" on 26.x
    }

    @Override
    public Path userCache() {
        return server.getFile("usercache.json");
    }

    @Override
    public void send(UUID player, List<LinkMessage> messages) {
        server.execute(() -> {
            ServerPlayer online = server.getPlayerList().getPlayer(player);
            if (online == null) return;
            for (LinkMessage message : messages) online.sendSystemMessage(FabricMessages.render(message));
        });
    }

    /** Player by player: the player list's own broadcast would print it on the console too. */
    @Override
    public void broadcast(LinkMessage message) {
        server.execute(() -> {
            Component line = FabricMessages.render(message);
            for (ServerPlayer player : server.getPlayerList().getPlayers()) player.sendSystemMessage(line);
        });
    }
}
