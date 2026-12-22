package com.hungersmplink.fabric;

import com.hungersmplink.common.LinkService;
import com.hungersmplink.common.message.LinkMessage;
import com.hungersmplink.fabric.mixin.CommandSourceStackAccessor;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.PermissionCheck;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.server.rcon.RconConsoleSource;

import java.util.function.Supplier;

import static com.hungersmplink.common.Commands.CONSOLE;
import static com.hungersmplink.common.Commands.CONSOLE_OPTIONS;
import static com.hungersmplink.common.Commands.LINK;
import static com.hungersmplink.common.Commands.LINK_OPTIONS;
import static com.hungersmplink.common.Commands.UNLINK;

/**
 * {@code /link} and {@code /unlink} for everyone, and {@code /smplink} for the server console.
 *
 * <p>{@code /smplink} has two layers, as on Paper: it requires owner permissions, so nobody else
 * sees it and command blocks can't use it, and then only runs for the console or RCON. The
 * requirement must be a vanilla permission check: from 26.4 Minecraft rejects any other
 * predicate while building the command tree.
 */
final class FabricCommands {

    private FabricCommands() {}

    static void register(CommandDispatcher<CommandSourceStack> dispatcher, Supplier<LinkService> service) {
        var link = Commands.literal(LINK).executes(context -> player(service, context.getSource()));
        for (String option : LINK_OPTIONS) {
            link.then(Commands.literal(option).executes(context -> player(service, context.getSource(), option)));
        }
        dispatcher.register(link);
        dispatcher.register(Commands.literal(UNLINK).executes(context -> player(service, context.getSource(), UNLINK)));

        var console = Commands.literal(CONSOLE)
                .requires(Commands.<CommandSourceStack>hasPermission(new PermissionCheck.Require(Permissions.COMMANDS_OWNER)))
                .executes(context -> console(service, context.getSource()));
        for (String option : CONSOLE_OPTIONS) {
            var node = Commands.literal(option).executes(context -> console(service, context.getSource(), option));
            if (option.equals("setup")) {
                node.then(Commands.argument("token", FabricCompat.wordArgument())
                        .executes(context -> console(service, context.getSource(), option, FabricCompat.getWord(context, "token"))));
            }
            console.then(node);
        }
        dispatcher.register(console);
    }

    private static int player(Supplier<LinkService> service, CommandSourceStack source, String... arguments) {
        ServerPlayer player = source.getPlayer();
        LinkService running = service.get();
        if (player == null || running == null) {
            source.sendFailure(FabricMessages.render(LinkMessage.error("Only players can link an account")));
            return 0;
        }
        running.player(player.getUUID(), player.getName().getString(), arguments);
        return 1;
    }

    private static int console(Supplier<LinkService> service, CommandSourceStack source, String... arguments) {
        LinkService running = service.get();
        if (!isServerConsole(source) || running == null) {
            source.sendFailure(FabricMessages.render(LinkMessage.error("/" + CONSOLE + " can only be used from the server console")));
            return 0;
        }
        for (LinkMessage message : running.console(arguments)) {
            source.sendSuccess(() -> FabricMessages.render(message), false);
        }
        return 1;
    }

    /**
     * The server console or RCON. Not a player, not a command block (which has no entity either)
     * and not a function (those run as the server, but without owner permissions).
     */
    private static boolean isServerConsole(CommandSourceStack source) {
        CommandSource origin = ((CommandSourceStackAccessor) source).hungersmplink$source();
        return (origin instanceof MinecraftServer || origin instanceof RconConsoleSource)
                && source.permissions().hasPermission(Permissions.COMMANDS_OWNER);
    }
}
