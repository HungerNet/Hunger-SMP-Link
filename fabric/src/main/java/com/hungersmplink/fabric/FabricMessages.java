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
            if (segment.bold()) part = part.withStyle(ChatFormatting.BOLD);
            if (segment.url() != null) {
                Component address = Component.literal(segment.url()).withStyle(ChatFormatting.GRAY);
                part = part.withStyle(style -> style.withUnderlined(true)
                        .withClickEvent(new ClickEvent.OpenUrl(URI.create(segment.url())))
                        .withHoverEvent(new HoverEvent.ShowText(address)));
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
