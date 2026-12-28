package com.hungersmplink.common.message;

import java.util.ArrayList;
import java.util.List;

/**
 * One line of command output, rendered the same way on every loader.
 *
 * <pre>
 * Hunger SMP Link » Link your account                 HEADER   brand + title
 *   ✔ Linked to Alex (@alex)                          SUCCESS
 *     The code works for 10 minutes                   INFO
 *   • Your code  BCDF-2345                            DETAIL   key + value
 *   » Click here to finish                            LINK     opens {@link #url}
 *   ▲ Only enter it on your own account               WARNING
 *   ✖ HungerNet can't be reached                      ERROR
 *   › /link hide                                      USAGE
 *   ★ Steve reached 100 hours played                  MILESTONE  opens {@link #url}
 * Hunger SMP Link » Type /link to link your account   REMINDER   an admin's text, see {@link FormattedText}
 * </pre>
 *
 * The glyphs and indentation carry the meaning, so the output reads fine where colours are not
 * shown (Fabric's dedicated-server console prints plain text). Platforms map each {@link Tone}
 * to their colour API.
 */
public record LinkMessage(Kind kind, String text, String value, String url) {

    public enum Kind { HEADER, SUCCESS, INFO, DETAIL, LINK, WARNING, ERROR, USAGE, MILESTONE, REMINDER }

    /** Semantic colour of a segment; Paper and Fabric map these to the same colours. */
    public enum Tone { BRAND, TEXT, MUTED, VALUE, COMMAND, SUCCESS, WARNING, ERROR }

    /** What an admin's formatting codes ask for. {@code rgb} is null for the {@link Tone}'s colour. */
    public record Style(Integer rgb, boolean bold, boolean italic, boolean underlined, boolean strikethrough, boolean obfuscated) {

        public static final Style NONE = color(null);

        static Style color(Integer rgb) {
            return new Style(rgb, false, false, false, false, false);
        }
    }

    /** A piece of a rendered line. Clicking it opens {@code url} or runs {@code command}, if there is one. */
    public record Segment(String text, Tone tone, boolean bold, String url, String command, Style style) {

        Segment(String text, Tone tone, boolean bold, String url) {
            this(text, tone, bold, url, null, Style.NONE);
        }

        Segment(String text, Tone tone) {
            this(text, tone, false, null);
        }
    }

    public static final String BRAND = "Hunger SMP Link";

    public static LinkMessage header(String title) { return new LinkMessage(Kind.HEADER, title, null, null); }
    public static LinkMessage success(String text) { return new LinkMessage(Kind.SUCCESS, text, null, null); }
    public static LinkMessage info(String text) { return new LinkMessage(Kind.INFO, text, null, null); }
    public static LinkMessage detail(String key, String value) { return new LinkMessage(Kind.DETAIL, key, value, null); }
    public static LinkMessage warning(String text) { return new LinkMessage(Kind.WARNING, text, null, null); }
    public static LinkMessage error(String text) { return new LinkMessage(Kind.ERROR, text, null, null); }
    public static LinkMessage usage(String command, String what) { return new LinkMessage(Kind.USAGE, command, what, null); }

    /** {@code url} must be https:// or http://: the game refuses to open anything else. */
    public static LinkMessage link(String text, String url) {
        return new LinkMessage(Kind.LINK, text, null, web(url));
    }

    /** For everyone on the server. {@code url} is the player's page, or null. */
    public static LinkMessage milestone(String player, String title, String url) {
        return new LinkMessage(Kind.MILESTONE, player, title, web(url));
    }

    /** One line of an admin's text, which may have formatting codes. Only the first names the mod. */
    public static LinkMessage reminder(String text, boolean first) {
        return new LinkMessage(Kind.REMINDER, text, first ? BRAND : null, null);
    }

    private static String web(String url) {
        return url != null && (url.startsWith("https://") || url.startsWith("http://")) ? url : null;
    }

    public List<Segment> segments() {
        return switch (kind) {
            case HEADER -> List.of(new Segment(BRAND, Tone.BRAND, true, null), new Segment(" » ", Tone.MUTED), new Segment(text, Tone.TEXT));
            case SUCCESS -> List.of(new Segment("  ✔ ", Tone.SUCCESS), new Segment(text, Tone.TEXT));
            case INFO -> List.of(new Segment("    ", Tone.MUTED), new Segment(text, Tone.MUTED));
            case DETAIL -> List.of(new Segment("  • ", Tone.MUTED), new Segment(text, Tone.MUTED),
                    new Segment("  ", Tone.MUTED), new Segment(value == null ? "" : value, Tone.VALUE));
            case LINK -> List.of(new Segment("  » ", Tone.MUTED), new Segment(text, Tone.VALUE, false, url));
            case WARNING -> List.of(new Segment("  ▲ ", Tone.WARNING), new Segment(text, Tone.WARNING));
            case ERROR -> List.of(new Segment("  ✖ ", Tone.ERROR), new Segment(text, Tone.ERROR));
            case USAGE -> value == null
                    ? List.of(new Segment("  › ", Tone.MUTED), new Segment(text, Tone.COMMAND))
                    : List.of(new Segment("  › ", Tone.MUTED), new Segment(text, Tone.COMMAND), new Segment("  " + value, Tone.MUTED));
            case MILESTONE -> List.of(new Segment("  ★ ", Tone.BRAND), new Segment(text, Tone.VALUE, false, url),
                    new Segment(" reached ", Tone.TEXT, false, url), new Segment(value, Tone.VALUE, false, url));
            case REMINDER -> {
                List<Segment> line = new ArrayList<>();
                if (value != null) line.add(new Segment(value, Tone.BRAND, true, null));
                line.add(new Segment(value != null ? " » " : "    ", Tone.MUTED));
                line.addAll(FormattedText.parse(text, value != null ? Tone.TEXT : Tone.MUTED));
                yield line;
            }
        };
    }

    /** The line without colours. */
    public String plain() {
        StringBuilder line = new StringBuilder();
        for (Segment segment : segments()) line.append(segment.text());
        return line.toString();
    }

    @Override
    public String toString() {
        return plain();
    }
}
