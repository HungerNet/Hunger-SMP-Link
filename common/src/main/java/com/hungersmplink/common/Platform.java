package com.hungersmplink.common;

import com.hungersmplink.common.message.LinkMessage;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * What the mod needs from the server it runs on. Every method may be called from the mod's own
 * threads; implementations move to the right server thread themselves.
 */
public interface Platform {

    /**
     * Who is on right now.
     *
     * @param players  how many of them are shown to the public
     * @param names    everyone, including the vanished
     * @param vanished who hides that they're on
     */
    record Online(int players, int maxPlayers, Map<UUID, String> names, Set<UUID> vanished) {}

    /** The server software, such as "Paper", "Folia" or "Fabric". */
    String name();

    String minecraftVersion();

    Online online();

    /** The class loader of Feast &amp; Famine, or null when it isn't on this server. */
    default ClassLoader feastAndFamine() {
        return null;
    }

    /** The world's folder with a {@code <uuid>.json} per player. It may not exist yet. */
    Path statisticsFolder();

    /** The server's {@code usercache.json}. */
    Path userCache();

    /** The last name of a player who isn't on, if this server remembers it, or null. */
    default String knownName(UUID player) {
        return null;
    }

    /** When the player first joined, if this server remembers it, or null. */
    default Instant firstJoined(UUID player) {
        return null;
    }

    /** Show {@code messages} to the player, if they're on. */
    void send(UUID player, List<LinkMessage> messages);

    /** Show {@code message} to every player who's on. Not to the console: the mod logs it itself. */
    void broadcast(LinkMessage message);
}
