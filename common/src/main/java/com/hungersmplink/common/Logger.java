package com.hungersmplink.common;

/** The mod's own log lines. Platforms use {@link LinkLogger}; tests collect them. */
@FunctionalInterface
public interface Logger {

    enum Level { INFO, WARN, ERROR }

    void log(Level level, String message);

    default void info(String message) {
        log(Level.INFO, message);
    }

    default void warn(String message) {
        log(Level.WARN, message);
    }

    default void error(String message) {
        log(Level.ERROR, message);
    }
}
