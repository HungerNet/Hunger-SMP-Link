package com.hungersmplink.common;

import java.util.List;

/** Command names shared by the loaders. */
public final class Commands {

    /** For players. */
    public static final String LINK = "link";
    public static final String UNLINK = "unlink";
    /** What {@code /link} takes, for tab completion. */
    public static final List<String> LINK_OPTIONS = List.of("status", "hide", "show");

    /** For the server console. */
    public static final String CONSOLE = "smplink";
    public static final List<String> CONSOLE_OPTIONS = List.of("help", "status", "setup", "sync", "reload", "forget");

    private Commands() {}
}
