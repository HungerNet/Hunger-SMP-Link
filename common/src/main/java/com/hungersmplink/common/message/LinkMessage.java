package com.hungersmplink.common.message;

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
 * </pre>
 *
 * The glyphs and indentation carry the meaning, so the output reads fine where colours are not
 * shown (Fabric's dedicated-server console prints plain text). Platforms map each {@link Tone}
 * to their colour API.
 */
public record LinkMessage(Kind kind, String text, String value, String url) {

    public enum Kind { HEADER, SUCCESS, INFO, DETAIL, LINK, WARNING, ERROR, USAGE, MILESTONE }

    /** Semantic colour of a segment; Paper and Fabric map these to the same colours. */
    public enum Tone { BRAND, TEXT, MUTED, VALUE, COMMAND, SUCCESS, WARNING, ERROR }

    /** A piece of a rendered line. With a {@code url}, clicking it opens that page. */
    public record Segment(String text, Tone tone, boolean bold, String url) {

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
