package com.hungersmplink.paper;

import com.hungersmplink.common.message.LinkMessage;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;

/** Renders {@link LinkMessage}s as Adventure components (same palette as Fabric's renderer). */
final class PaperMessages {

    private PaperMessages() {}

    static Component render(LinkMessage message) {
        TextComponent.Builder line = Component.text();
        for (LinkMessage.Segment segment : message.segments()) {
            LinkMessage.Style style = segment.style();
            Component part = Component.text(segment.text(), style.rgb() != null ? TextColor.color(style.rgb()) : color(segment.tone()));
            if (style.italic()) part = part.decorate(TextDecoration.ITALIC);
            if (style.underlined()) part = part.decorate(TextDecoration.UNDERLINED);
            if (style.strikethrough()) part = part.decorate(TextDecoration.STRIKETHROUGH);
            if (style.obfuscated()) part = part.decorate(TextDecoration.OBFUSCATED);
            if (segment.bold() || style.bold()) part = part.decorate(TextDecoration.BOLD);
            if (segment.url() != null) {
                part = part.decorate(TextDecoration.UNDERLINED)
                        .clickEvent(ClickEvent.openUrl(segment.url()))
                        .hoverEvent(HoverEvent.showText(Component.text(segment.url(), NamedTextColor.GRAY)));
            }
            if (segment.command() != null) {
                part = part.decorate(TextDecoration.UNDERLINED)
                        .clickEvent(ClickEvent.runCommand(segment.command()))
                        .hoverEvent(HoverEvent.showText(Component.text("Click to run " + segment.command(), NamedTextColor.GRAY)));
            }
            line.append(part);
        }
        return line.build();
    }

    static NamedTextColor color(LinkMessage.Tone tone) {
        return switch (tone) {
            case BRAND -> NamedTextColor.GOLD;
            case TEXT -> NamedTextColor.WHITE;
            case MUTED -> NamedTextColor.GRAY;
            case VALUE -> NamedTextColor.AQUA;
            case COMMAND -> NamedTextColor.YELLOW;
            case SUCCESS -> NamedTextColor.GREEN;
            case WARNING -> NamedTextColor.GOLD;
            case ERROR -> NamedTextColor.RED;
        };
    }
}
