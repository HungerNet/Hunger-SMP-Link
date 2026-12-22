package com.hungersmplink.common.api;

/** The HungerNet side of a player. {@code username} is null when they aren't linked. */
public record PlayerState(boolean hidden, String username, String displayName) {

    public boolean linked() {
        return username != null;
    }

    /** "Alex (@alex)". */
    public String account() {
        return displayName == null || displayName.isBlank() || displayName.equalsIgnoreCase(username)
                ? "@" + username
                : displayName + " (@" + username + ")";
    }
}
