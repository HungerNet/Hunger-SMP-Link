package com.hungersmplink.common.api;

import com.hungersmplink.common.stats.PlayerStatistics;

import java.time.Instant;
import java.util.UUID;

/**
 * A player's current totals. {@code firstSeen} is null when the server doesn't know, and so is
 * {@code centilevels}: the level they have right now, in hundredths.
 */
public record PlayerReport(UUID uuid, String name, Instant firstSeen, Instant lastSeen, PlayerStatistics statistics, Long centilevels) {}
