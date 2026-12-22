package com.hungersmplink.common.stats;

import java.util.UUID;

/** Finds names this server doesn't remember. */
@FunctionalInterface
public interface NameLookup {

    /** A name, "nobody has that UUID", or "couldn't ask; try again later". */
    record Answer(String name, boolean later) {

        public static final Answer UNKNOWN = new Answer(null, false);
        public static final Answer LATER = new Answer(null, true);

        public static Answer of(String name) {
            return new Answer(name, false);
        }
    }

    Answer nameOf(UUID player);
}
