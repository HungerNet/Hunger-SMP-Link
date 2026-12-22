package com.hungersmplink.fabric.mixin;

import com.hungersmplink.fabric.HungerSMPLinkFabric;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Adds the commands next to Minecraft's own, which it builds at startup and on every /reload (until 26.3). */
@Mixin(Commands.class)
public abstract class CommandsMixin {

    @Shadow
    @Final
    private CommandDispatcher<CommandSourceStack> dispatcher;

    @Inject(method = "<init>", at = @At("TAIL"))
    private void hungersmplink$register(CallbackInfo ci) {
        HungerSMPLinkFabric.onRegisterCommands(dispatcher);
    }
}
