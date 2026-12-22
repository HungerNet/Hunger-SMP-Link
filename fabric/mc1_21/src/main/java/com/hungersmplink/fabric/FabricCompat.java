package com.hungersmplink.fabric;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;

/** What differs between Minecraft versions: 1.21.x. */
final class FabricCompat {

    private FabricCompat() {}

    static ArgumentType<?> wordArgument() {
        return StringArgumentType.word();
    }

    static String getWord(CommandContext<?> context, String name) {
        return StringArgumentType.getString(context, name);
    }
}
