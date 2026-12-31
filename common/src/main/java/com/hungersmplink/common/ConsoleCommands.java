package com.hungersmplink.common;

import com.hungersmplink.common.message.LinkMessage;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * {@code smplink}, for the server console only: the token it takes must not end up in chat or in
 * a player's command history.
 */
final class ConsoleCommands {

    private ConsoleCommands() {}

    static List<LinkMessage> run(LinkService service, String... arguments) {
        String action = arguments.length == 0 ? "help" : arguments[0].toLowerCase(Locale.ROOT);
        try {
            return switch (action) {
                case "status" -> status(service);
                case "setup" -> setup(service, arguments);
                case "sync" -> sync(service);
                case "reload" -> {
                    service.reload();
                    yield List.of(LinkMessage.header("Reload"), LinkMessage.success("Read config.yaml and the token again"));
                }
                case "forget" -> {
                    service.forget();
                    yield List.of(LinkMessage.header("Disconnected"),
                            LinkMessage.success("The token is deleted from this server"),
                            LinkMessage.info("Revoke it under Admin > Minecraft too if someone else may have it"));
                }
                default -> help();
            };
        } catch (IOException e) {
            return List.of(LinkMessage.header("Error"), LinkMessage.error(e.getMessage()));
        }
    }

    private static List<LinkMessage> help() {
        return List.of(
                LinkMessage.header("Commands"),
                LinkMessage.usage("smplink status", "what it's connected to, and what was sent"),
                LinkMessage.usage("smplink setup <token>", "connect with a token from Admin > Minecraft"),
                LinkMessage.usage("smplink sync", "send everyone's statistics again"),
                LinkMessage.usage("smplink reload", "read config.yaml again"),
                LinkMessage.usage("smplink forget", "delete the token from this server"),
                LinkMessage.info("Players use /link and /unlink"));
    }

    private static List<LinkMessage> setup(LinkService service, String... arguments) throws IOException {
        if (arguments.length < 2) {
            return List.of(LinkMessage.header("Set up"),
                    LinkMessage.error("The token is missing"),
                    LinkMessage.usage("smplink setup <token>", null),
                    LinkMessage.link("Create one under Admin > Minecraft", "https://admin.hungernet.dev/minecraft"));
        }
        if (!Storage.isToken(arguments[1])) {
            return List.of(LinkMessage.header("Set up"),
                    LinkMessage.error("That isn't a complete token. It starts with hnmc_ and is shown once, when it's created."));
        }
        service.setUp(arguments[1]);
        return List.of(LinkMessage.header("Set up"),
                LinkMessage.success("Saved the token"),
                LinkMessage.info("Connecting; the result is in the log in a moment, or run smplink status"));
    }

    private static List<LinkMessage> sync(LinkService service) {
        if (service.api() == null) return List.of(LinkMessage.header("Sync"), notConnected());
        if (!service.config().statistics()) {
            return List.of(LinkMessage.header("Sync"), LinkMessage.error("Statistics are turned off in config.yaml"));
        }
        service.sendEveryone();
        return List.of(LinkMessage.header("Sync"), LinkMessage.success("Sending everyone's statistics again"));
    }

    private static List<LinkMessage> status(LinkService service) {
        List<LinkMessage> lines = new ArrayList<>();
        lines.add(LinkMessage.header("Status"));
        if (service.api() == null) {
            lines.add(notConnected());
        } else if (service.problem() != null) {
            lines.add(LinkMessage.error(service.problem()));
        } else if (service.connectedTo() != null) {
            lines.add(LinkMessage.success("Connected as " + service.connectedTo()));
        } else {
            lines.add(LinkMessage.info("Connecting…"));
        }
        Instant last = service.lastReport();
        if (last != null) lines.add(LinkMessage.detail("Last report", Duration.between(last, Instant.now()).toSeconds() + " s ago"));
        if (service.config().statistics()) {
            lines.add(LinkMessage.detail("Statistics sent", players(service.tracker().known()) + ", " + service.tracker().waiting() + " waiting"));
        } else {
            lines.add(LinkMessage.detail("Statistics", "off (config.yaml)"));
        }
        String feastAndFamine = service.feastAndFamineStatus().status();
        if (feastAndFamine != null) lines.add(LinkMessage.detail("Feast & Famine", feastAndFamine));
        lines.add(LinkMessage.detail("Version", service.version() + " on " + service.platform().name() + " " + service.platform().minecraftVersion()));
        lines.add(LinkMessage.link(service.config().apiUrl().toString(), service.config().apiUrl().toString()));
        return lines;
    }

    private static String players(int count) {
        return count == 1 ? "1 player" : count + " players";
    }

    private static LinkMessage notConnected() {
        return LinkMessage.error("Not connected. Create a token under Admin > Minecraft, then run: smplink setup <token>");
    }
}
