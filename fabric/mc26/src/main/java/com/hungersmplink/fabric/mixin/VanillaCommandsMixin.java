package com.hungersmplink.fabric.mixin;

import com.hungersmplink.fabric.HungerSMPLinkFabric;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** {@link CommandsMixin} for Minecraft 26.4 and later, where the dispatcher only exists while it's being filled. */
@Mixin(Commands.class)
public abstract class VanillaCommandsMixin {

    @Inject(method = "registerVanillaCommands", at = @At("HEAD"))
    private static void hungersmplink$register(CommandDispatcher<CommandSourceStack> dispatcher,
                                               Commands.CommandSelection selection, CommandBuildContext context,
                                               CallbackInfo ci) {
        HungerSMPLinkFabric.onRegisterCommands(dispatcher);
    }
}
