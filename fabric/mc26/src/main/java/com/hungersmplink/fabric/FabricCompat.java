package com.hungersmplink.fabric;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;

/**
 * What differs between Minecraft versions: 26.x. Minecraft 26.4 has argument types of its own
 * and doesn't accept Brigadier's, so they are looked up by name (this is compiled against 26.1).
 */
final class FabricCompat {

    private static final String STRING_ARGUMENT = "net.minecraft.commands.arguments.StringArgument";

    private FabricCompat() {}

    static ArgumentType<?> wordArgument() {
        try {
            return (ArgumentType<?>) Class.forName(STRING_ARGUMENT).getMethod("word").invoke(null);
        } catch (ReflectiveOperationException e) {
            return StringArgumentType.word();
        }
    }

    static String getWord(CommandContext<?> context, String name) {
        try {
            return (String) Class.forName(STRING_ARGUMENT)
                    .getMethod("getString", CommandContext.class, String.class).invoke(null, context, name);
        } catch (ReflectiveOperationException e) {
            return StringArgumentType.getString(context, name);
        }
    }
}
