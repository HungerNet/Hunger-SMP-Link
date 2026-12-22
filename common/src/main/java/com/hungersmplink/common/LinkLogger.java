package com.hungersmplink.common;

import org.apache.logging.log4j.LogManager;

/**
 * Writes to the server console through Log4j, on every loader.
 *
 * <p>Paper's layout prints the logger's name itself. The vanilla layout (Fabric) has no such
 * column, so with {@code embedName} it goes into the message.
 */
public final class LinkLogger implements Logger {

    public static final String NAME = "HungerSMPLink";

    private final org.apache.logging.log4j.Logger target = LogManager.getLogger(NAME);
    private final String prefix;

    public LinkLogger(boolean embedName) {
        this.prefix = embedName ? "[" + NAME + "] " : "";
    }

    @Override
    public void log(Level level, String message) {
        // Passed as a parameter: a message from outside is never read as a format.
        target.log(switch (level) {
            case INFO -> org.apache.logging.log4j.Level.INFO;
            case WARN -> org.apache.logging.log4j.Level.WARN;
            case ERROR -> org.apache.logging.log4j.Level.ERROR;
        }, "{}{}", prefix, message);
    }
}
