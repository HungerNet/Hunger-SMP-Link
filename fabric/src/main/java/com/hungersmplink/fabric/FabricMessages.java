package com.hungersmplink.fabric;

import com.hungersmplink.common.message.LinkMessage;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;

import java.net.URI;

/** Renders {@link LinkMessage}s as Minecraft components (same palette as Paper's renderer). */
final class FabricMessages {

    private FabricMessages() {}

    static Component render(LinkMessage message) {
        MutableComponent line = Component.empty();
        for (LinkMessage.Segment segment : message.segments()) {
            MutableComponent part = Component.literal(segment.text()).withStyle(color(segment.tone()));
            LinkMessage.Style look = segment.style();
            if (look.rgb() != null) part = part.withStyle(style -> style.withColor(look.rgb().intValue()));
            if (look.italic()) part = part.withStyle(ChatFormatting.ITALIC);
            if (look.underlined()) part = part.withStyle(ChatFormatting.UNDERLINE);
            if (look.strikethrough()) part = part.withStyle(ChatFormatting.STRIKETHROUGH);
            if (look.obfuscated()) part = part.withStyle(ChatFormatting.OBFUSCATED);
            if (segment.bold() || look.bold()) part = part.withStyle(ChatFormatting.BOLD);
            if (segment.url() != null) {
                Component address = Component.literal(segment.url()).withStyle(ChatFormatting.GRAY);
                part = part.withStyle(style -> style.withUnderlined(true)
                        .withClickEvent(new ClickEvent.OpenUrl(URI.create(segment.url())))
                        .withHoverEvent(new HoverEvent.ShowText(address)));
            }
            if (segment.command() != null) {
                Component hint = Component.literal("Click to run " + segment.command()).withStyle(ChatFormatting.GRAY);
                part = part.withStyle(style -> style.withUnderlined(true)
                        .withClickEvent(new ClickEvent.RunCommand(segment.command()))
                        .withHoverEvent(new HoverEvent.ShowText(hint)));
            }
            line.append(part);
        }
        return line;
    }

    static ChatFormatting color(LinkMessage.Tone tone) {
        return switch (tone) {
            case BRAND -> ChatFormatting.GOLD;
            case TEXT -> ChatFormatting.WHITE;
            case MUTED -> ChatFormatting.GRAY;
            case VALUE -> ChatFormatting.AQUA;
            case COMMAND -> ChatFormatting.YELLOW;
            case SUCCESS -> ChatFormatting.GREEN;
            case WARNING -> ChatFormatting.GOLD;
            case ERROR -> ChatFormatting.RED;
        };
    }
}
