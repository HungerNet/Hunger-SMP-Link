package com.hungersmplink.common.message;

import com.hungersmplink.common.message.LinkMessage.Segment;
import com.hungersmplink.common.message.LinkMessage.Style;
import com.hungersmplink.common.message.LinkMessage.Tone;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Text an admin wrote, with Minecraft's formatting codes after {@code &} (or {@code §}):
 * {@code &a} and the like, {@code &#ff8800} for any colour, and {@code &r} to end them. Web
 * addresses and {@code /link} can be clicked. Everything else stays as written, such as the
 * {@code &} in "you & me" or "Q&A": the codes are lowercase.
 */
final class FormattedText {

    private static final Pattern CODE = Pattern.compile("[&§](?:#([0-9a-fA-F]{6})|([0-9a-fk-or]))");
    /** An {@code &} belongs to the address only after a {@code ?}; otherwise a code may follow. */
    private static final Pattern ADDRESS = Pattern.compile("https?://[^\\s?&§]+(?:\\?[^\\s§]*)?(?<![.,;:!?)])");
    private static final Pattern COMMAND = Pattern.compile("/link(?: (?:status|hide|show))?(?![\\w/-])");
    /** What &0 to &f look like. */
    private static final int[] COLORS = {
            0x000000, 0x0000AA, 0x00AA00, 0x00AAAA, 0xAA0000, 0xAA00AA, 0xFFAA00, 0xAAAAAA,
            0x555555, 0x5555FF, 0x55FF55, 0x55FFFF, 0xFF5555, 0xFF55FF, 0xFFFF55, 0xFFFFFF};

    private FormattedText() {}

    /** @param tone where no code says otherwise */
    static List<Segment> parse(String text, Tone tone) {
        List<Segment> segments = new ArrayList<>();
        StringBuilder plain = new StringBuilder();
        Style style = Style.NONE;
        char before = ' ';
        Matcher code = CODE.matcher(text);
        Matcher address = ADDRESS.matcher(text);
        Matcher command = COMMAND.matcher(text);
        for (int at = 0; at < text.length(); ) {
            if (startsAt(code, at)) {
                flush(plain, tone, style, segments);
                style = code.group(1) != null
                        ? Style.color(Integer.parseInt(code.group(1), 16))
                        : apply(style, code.group(2).charAt(0));
                at = code.end();
                continue;
            }
            boolean wordStarts = !Character.isLetterOrDigit(before) && before != '/' && before != '_';
            if (wordStarts && startsAt(address, at) && opens(address.group())) {
                flush(plain, tone, style, segments);
                segments.add(new Segment(address.group(), Tone.VALUE, false, address.group(), null, style));
                at = address.end();
            } else if (wordStarts && startsAt(command, at)) {
                flush(plain, tone, style, segments);
                segments.add(new Segment(command.group(), Tone.COMMAND, false, null, command.group(), style));
                at = command.end();
            } else {
                plain.append(text.charAt(at++));
            }
            before = text.charAt(at - 1);
        }
        flush(plain, tone, style, segments);
        return segments;
    }

    private static boolean startsAt(Matcher matcher, int at) {
        return matcher.region(at, matcher.regionEnd()).lookingAt();
    }

    /** As in the game, a colour ends the styles before it. */
    private static Style apply(Style style, char code) {
        return switch (code) {
            case 'k' -> new Style(style.rgb(), style.bold(), style.italic(), style.underlined(), style.strikethrough(), true);
            case 'l' -> new Style(style.rgb(), true, style.italic(), style.underlined(), style.strikethrough(), style.obfuscated());
            case 'm' -> new Style(style.rgb(), style.bold(), style.italic(), style.underlined(), true, style.obfuscated());
            case 'n' -> new Style(style.rgb(), style.bold(), style.italic(), true, style.strikethrough(), style.obfuscated());
            case 'o' -> new Style(style.rgb(), style.bold(), true, style.underlined(), style.strikethrough(), style.obfuscated());
            case 'r' -> Style.NONE;
            default -> Style.color(COLORS[Character.digit(code, 16)]);
        };
    }

    /** The game only takes valid addresses. */
    private static boolean opens(String address) {
        try {
            return new URI(address).getHost() != null;
        } catch (URISyntaxException e) {
            return false;
        }
    }

    private static void flush(StringBuilder plain, Tone tone, Style style, List<Segment> segments) {
        if (plain.isEmpty()) return;
        segments.add(new Segment(plain.toString(), tone, false, null, null, style));
        plain.setLength(0);
    }
}
