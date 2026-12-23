package com.hungersmplink.common;

import com.hungersmplink.common.api.ApiClient;
import com.hungersmplink.common.api.ApiException;
import com.hungersmplink.common.api.LinkCode;
import com.hungersmplink.common.api.PlayerState;
import com.hungersmplink.common.message.LinkMessage;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What players can do: {@code /link}, {@code /link status|hide|show} and {@code /unlink}.
 * Commands return at once; the work happens on the mod's threads and the answer is sent to the
 * player.
 */
final class PlayerCommands {

    /** Between two commands of one player. */
    static final Duration COOLDOWN = Duration.ofSeconds(2);

    private final LinkService service;
    private final Platform platform;
    private final Map<UUID, Instant> lastCommand = new ConcurrentHashMap<>();
    /** Players with a code they haven't entered yet, and when it runs out. */
    private final Map<UUID, Instant> waiting = new ConcurrentHashMap<>();

    PlayerCommands(LinkService service, Platform platform) {
        this.service = service;
        this.platform = platform;
    }

    void run(UUID player, String name, String... arguments) {
        Instant now = Instant.now();
        Instant last = lastCommand.put(player, now);
        if (last != null && last.plus(COOLDOWN).isAfter(now)) {
            reply(player, LinkMessage.error("One moment, please"));
            return;
        }
        if (service.api() == null) {
            reply(player, LinkMessage.error("Linking isn't set up on this server yet"));
            return;
        }
        String action = arguments.length == 0 ? "" : arguments[0].toLowerCase(Locale.ROOT);
        service.later(() -> {
            ApiClient api = service.api();
            if (api == null) return;
            try {
                switch (action) {
                    case "" -> link(api, player, name);
                    case "status" -> {
                        PlayerState state = api.player(player);
                        service.tracker().hidden(player, state.hidden());
                        status(state, player);
                    }
                    case "hide" -> hide(api, player, name, true);
                    case "show" -> hide(api, player, name, false);
                    case Commands.UNLINK -> unlink(api, player);
                    default -> help(player);
                }
            } catch (ApiException e) {
                refused(player, e);
            }
        });
    }

    private void link(ApiClient api, UUID player, String name) throws ApiException {
        PlayerState state = api.player(player);
        service.tracker().hidden(player, state.hidden());
        if (state.linked()) {
            status(state, player);
            return;
        }
        LinkCode code = api.linkCode(player, name);
        waiting.put(player, Instant.now().plusSeconds(code.expiresSeconds()));
        reply(player,
                LinkMessage.header("Link your account"),
                LinkMessage.link("Click here to finish on hungernet.dev", code.url()),
                LinkMessage.detail("Or enter this code there", code.code()),
                LinkMessage.info("It works for " + minutes(code.expiresSeconds()) + ". Don't show it to anyone."));
    }

    private void status(PlayerState state, UUID player) {
        reply(player,
                LinkMessage.header("Your account"),
                state.linked() ? LinkMessage.success("Linked to " + state.account()) : LinkMessage.info("Not linked to a HungerNet account"),
                state.hidden()
                        ? LinkMessage.info("Your statistics are hidden")
                        : LinkMessage.info("Your statistics are on the leaderboards"),
                state.linked() ? LinkMessage.usage("/unlink", "undo the link") : LinkMessage.usage("/link", "link your account"),
                state.hidden() ? LinkMessage.usage("/link show", "show your statistics") : LinkMessage.usage("/link hide", "hide your statistics"));
    }

    private void hide(ApiClient api, UUID player, String name, boolean hidden) throws ApiException {
        api.setHidden(player, name, hidden);
        service.tracker().hidden(player, hidden);
        if (hidden) {
            reply(player,
                    LinkMessage.success("You're off the leaderboards and your statistics there are deleted"),
                    LinkMessage.info("They still count in the game. /link show brings them back."));
        } else {
            service.tracker().again(player); // HungerNet deleted them; also if the mod didn't know they were hidden
            reply(player, LinkMessage.success("Your statistics will be on the leaderboards in a minute"));
        }
    }

    private void unlink(ApiClient api, UUID player) throws ApiException {
        waiting.remove(player);
        reply(player, api.unlink(player)
                ? LinkMessage.success("Your Minecraft account isn't linked to HungerNet anymore")
                : LinkMessage.info("Your Minecraft account isn't linked"));
    }

    private void help(UUID player) {
        reply(player,
                LinkMessage.header("Commands"),
                LinkMessage.usage("/link", "link your HungerNet account"),
                LinkMessage.usage("/link status", "what's linked and shown"),
                LinkMessage.usage("/link hide", "take your statistics off the leaderboards"),
                LinkMessage.usage("/link show", "put them back"),
                LinkMessage.usage("/unlink", "undo the link"));
    }

    private void refused(UUID player, ApiException e) {
        if (e.status() == 429) {
            reply(player, LinkMessage.error("Too many codes. Try again in " + minutes(e.retryAfterSeconds())));
            return;
        }
        service.log().warn("A player's /link failed: " + LinkService.describe(e));
        reply(player, LinkMessage.error("HungerNet can't be reached right now. Try again in a few minutes."));
    }

    /** Tells players who are finishing on the website that it worked. */
    void poll() {
        ApiClient api = service.api();
        Instant now = Instant.now();
        lastCommand.values().removeIf(at -> at.plus(COOLDOWN).isBefore(now));
        waiting.values().removeIf(now::isAfter);
        if (api == null || waiting.isEmpty()) return;
        Map<UUID, String> online = platform.online().names();
        for (UUID player : List.copyOf(waiting.keySet())) {
            if (!online.containsKey(player)) continue; // maybe they come back
            try {
                PlayerState state = api.player(player);
                if (state.linked() && waiting.remove(player) != null) {
                    reply(player, LinkMessage.success("Linked to " + state.account()));
                }
            } catch (ApiException e) {
                return; // next time
            }
        }
    }

    private void reply(UUID player, LinkMessage... messages) {
        platform.send(player, List.of(messages));
    }

    private static String minutes(long seconds) {
        long minutes = Math.max(1, Math.ceilDiv(seconds, 60L));
        return minutes == 1 ? "a minute" : minutes + " minutes";
    }
}
