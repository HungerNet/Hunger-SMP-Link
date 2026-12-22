package com.hungersmplink.fabric.mixin;

import com.hungersmplink.fabric.HungerSMPLinkFabric;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MinecraftServer.class)
public abstract class MinecraftServerMixin {

    @Unique
    private boolean hungersmplink$started = false;

    @Inject(method = "tickChildren", at = @At("HEAD"))
    private void hungersmplink$onFirstTick(CallbackInfo ci) {
        if (hungersmplink$started) return;
        hungersmplink$started = true;
        HungerSMPLinkFabric.onServerStarted((MinecraftServer) (Object) this);
    }

    @Inject(method = "stopServer", at = @At("HEAD"))
    private void hungersmplink$onStop(CallbackInfo ci) {
        HungerSMPLinkFabric.onServerStopping();
    }
}
