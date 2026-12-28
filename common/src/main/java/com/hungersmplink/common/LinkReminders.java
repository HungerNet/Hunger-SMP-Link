package com.hungersmplink.common;

import com.hungersmplink.common.api.ApiClient;
import com.hungersmplink.common.api.ApiException;
import com.hungersmplink.common.message.LinkMessage;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Reminds players who haven't linked an account: when they join, and again every
 * {@code link-reminder-minutes} while they're on. HungerNet is asked right before each reminder,
 * so whoever linked meanwhile, in the game or on the website, isn't reminded.
 *
 * <p>Joins are noticed by looking at who's on, which works the same on every loader. Only used
 * by one of the mod's threads at a time.
 */
final class LinkReminders {

    /** When HungerNet can't say whether a player is linked. */
    static final Duration RETRY_AFTER = Duration.ofMinutes(1);

    private final LinkService service;
    private final Platform platform;
    /** Who's on and was looked at since they joined, and when that was last. */
    private final Map<UUID, Instant> checked = new HashMap<>();
    private Instant pausedUntil = Instant.MIN;

    LinkReminders(LinkService service, Platform platform) {
        this.service = service;
        this.platform = platform;
    }

    void run(Instant now) {
        ApiClient api = service.api();
        Config config = service.config();
        if (api == null || config.linkReminderMessage().isEmpty()) return;
        Set<UUID> online = platform.online().names().keySet();
        checked.keySet().retainAll(online); // whoever comes back joins anew
        if (now.isBefore(pausedUntil)) return;
        for (UUID player : online) {
            if (!due(checked.get(player), config.linkReminderMinutes(), now)) continue;
            try {
                boolean linked = api.player(player).linked();
                checked.put(player, now);
                if (!linked) platform.send(player, lines(config.linkReminderMessage()));
            } catch (ApiException e) {
                // The reports log what's wrong.
                pausedUntil = now.plus(RETRY_AFTER);
                return;
            }
        }
    }

    /** @param last null for a player who just joined */
    private static boolean due(Instant last, int minutes, Instant now) {
        return last == null || (minutes > 0 && !now.isBefore(last.plus(Duration.ofMinutes(minutes))));
    }

    private static List<LinkMessage> lines(String message) {
        List<LinkMessage> lines = new ArrayList<>();
        for (String line : message.lines().toList()) lines.add(lines.isEmpty() ? LinkMessage.header(line) : LinkMessage.info(line));
        return lines;
    }
}
