package com.feastandfamine.api;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/** Stands in for the mod's own class of this name, with the methods Hunger SMP Link calls. */
public final class FeastAndFamineApi {

    public static final List<Runnable> CHANGES = new CopyOnWriteArrayList<>();
    public static final List<Consumer<String>> EVENTS = new CopyOnWriteArrayList<>();
    public static volatile String snapshot;

    private FeastAndFamineApi() {}

    public static String snapshot() {
        return snapshot;
    }

    public static Runnable onChange(Runnable listener) {
        CHANGES.add(listener);
        return () -> CHANGES.remove(listener);
    }

    public static Runnable onEvent(Consumer<String> listener) {
        EVENTS.add(listener);
        return () -> EVENTS.remove(listener);
    }
}
