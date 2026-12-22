package com.hungersmplink.fabric;

import com.hungersmplink.common.LinkLogger;
import com.hungersmplink.common.LinkService;
import com.hungersmplink.common.stats.MojangNames;
import com.mojang.brigadier.CommandDispatcher;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;

/**
 * Fabric entry point. The hooks come from the mixins, so the mod needs no Fabric API (only
 * Fabric Loader).
 */
public final class HungerSMPLinkFabric implements DedicatedServerModInitializer {

    /** The vanilla console layout has no logger column, so the name goes into the message. */
    private static final LinkLogger LOG = new LinkLogger(true);

    private static volatile LinkService service;
    private static volatile MojangNames names;

    @Override
    public void onInitializeServer() {
        LOG.info("Loaded; connects once the server is running");
    }

    /** Called by the mixin on the first server tick. */
    public static void onServerStarted(MinecraftServer server) {
        String version = FabricLoader.getInstance().getModContainer("hungersmplink")
                .map(mod -> mod.getMetadata().getVersion().getFriendlyString())
                .orElse("unknown");
        FabricPlatform platform = new FabricPlatform(server);
        names = new MojangNames();
        service = new LinkService(server.getFile("config").resolve(LinkLogger.NAME), platform, version, LOG, names);
        service.start();
        LOG.info("Enabled (" + platform.name() + ", Minecraft " + platform.minecraftVersion() + ", Hunger SMP Link " + version + ")");
    }

    /** Called by the mixin when the server stops. */
    public static void onServerStopping() {
        if (service != null) service.close();
        if (names != null) names.close();
        service = null;
        names = null;
    }

    /** Called by the mixins whenever Minecraft builds its commands: at startup and on /reload. */
    public static void onRegisterCommands(CommandDispatcher<CommandSourceStack> dispatcher) {
        FabricCommands.register(dispatcher, () -> service);
    }
}
