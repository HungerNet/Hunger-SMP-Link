package com.hungersmplink.paper;

import com.hungersmplink.common.Commands;
import com.hungersmplink.common.LinkLogger;
import com.hungersmplink.common.LinkService;
import com.hungersmplink.common.message.LinkMessage;
import com.hungersmplink.common.stats.MojangNames;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.RemoteConsoleCommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;
import java.util.Locale;

/** Paper / Purpur / Folia entry point. */
public final class HungerSMPLinkPlugin extends JavaPlugin {

    private MojangNames names;
    private LinkService service;

    @Override
    public void onEnable() {
        // Paper's console layout prints [logger] itself.
        LinkLogger logger = new LinkLogger(false);
        PaperPlatform platform = new PaperPlatform();
        String version = getPluginMeta().getVersion();
        names = new MojangNames();
        service = new LinkService(getDataFolder().toPath(), platform, version, logger, names);
        for (String name : List.of(Commands.LINK, Commands.UNLINK, Commands.CONSOLE)) {
            PluginCommand command = getCommand(name);
            if (command == null) continue;
            command.setExecutor(this);
            command.setTabCompleter(this);
        }
        service.start();
        logger.info("Enabled (" + platform.name() + ", Minecraft " + platform.minecraftVersion() + ", Hunger SMP Link " + version + ")");
    }

    @Override
    public void onDisable() {
        if (service != null) service.close();
        if (names != null) names.close();
        service = null;
        names = null;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] arguments) {
        if (service == null) return true;
        if (command.getName().equals(Commands.CONSOLE)) {
            if (sender instanceof ConsoleCommandSender || sender instanceof RemoteConsoleCommandSender) {
                for (LinkMessage message : service.console(arguments)) sender.sendMessage(PaperMessages.render(message));
            } else {
                sender.sendMessage(PaperMessages.render(LinkMessage.error("/smplink can only be used from the server console")));
            }
        } else if (sender instanceof Player player) {
            String[] action = command.getName().equals(Commands.UNLINK) ? new String[] {Commands.UNLINK} : arguments;
            service.player(player.getUniqueId(), player.getName(), action);
        } else {
            sender.sendMessage(PaperMessages.render(LinkMessage.error("Only players can link an account")));
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] arguments) {
        if (arguments.length != 1) return List.of();
        List<String> options = switch (command.getName()) {
            case Commands.LINK -> Commands.LINK_OPTIONS;
            case Commands.CONSOLE -> sender instanceof Player ? List.of() : Commands.CONSOLE_OPTIONS;
            default -> List.of();
        };
        String typed = arguments[0].toLowerCase(Locale.ROOT);
        return options.stream().filter(option -> option.startsWith(typed)).toList();
    }
}
