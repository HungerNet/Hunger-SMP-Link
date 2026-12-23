package com.hungersmplink.common;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import com.hungersmplink.common.api.Milestone;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Milestones of players who left before they could be announced; the server writes the
 * statistics when a player leaves, so that is when many of them show. They wait in
 * {@code storage/milestones.json} until the player is back. Only used while reporting.
 */
final class WaitingMilestones {

    static final String FILE = "milestones.json";
    /** Kept at most; the oldest go first. */
    static final int MAX = 1_000;

    private final Storage storage;
    private final Logger log;
    private final List<Milestone> waiting = new ArrayList<>();

    WaitingMilestones(Storage storage, Logger log) {
        this.storage = storage;
        this.log = log;
        try {
            String saved = storage.read(FILE);
            if (saved != null) waiting.addAll(Milestone.read(JsonParser.parseString(saved)));
        } catch (IOException | RuntimeException e) {
            log.warn("Can't read " + FILE + ": " + e.getMessage());
        }
    }

    void add(List<Milestone> milestones) {
        if (milestones.isEmpty()) return;
        waiting.addAll(milestones);
        if (waiting.size() > MAX) waiting.subList(0, waiting.size() - MAX).clear();
        save();
    }

    /** Takes out those of the given players. */
    List<Milestone> take(Set<UUID> players) {
        List<Milestone> taken = waiting.stream().filter(milestone -> players.contains(milestone.player())).toList();
        if (!taken.isEmpty()) {
            waiting.removeAll(taken);
            save();
        }
        return taken;
    }

    private void save() {
        JsonArray list = new JsonArray();
        waiting.forEach(milestone -> list.add(milestone.json()));
        try {
            storage.write(FILE, list.toString());
        } catch (IOException e) {
            log.warn("Can't save " + FILE + ": " + e.getMessage());
        }
    }
}
