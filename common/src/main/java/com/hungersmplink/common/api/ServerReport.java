package com.hungersmplink.common.api;

import java.util.List;

/**
 * What the mod sends every minute: who's on, and the players whose statistics changed.
 *
 * @param feastAndFamine whether this server has Feast &amp; Famine and shows it
 */
public record ServerReport(int online, int maxPlayers, String platform, String minecraftVersion, String modVersion, boolean feastAndFamine,
                           List<PlayerReport> players) {}
