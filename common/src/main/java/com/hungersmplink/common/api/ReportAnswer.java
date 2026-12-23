package com.hungersmplink.common.api;

import java.util.List;
import java.util.UUID;

/**
 * What HungerNet answers to a report.
 *
 * @param server     the server's name there
 * @param accepted   how many of the players it took; it leaves out those who are hidden
 * @param milestones what players just reached
 * @param resend     players whose statistics it wants again though they didn't change
 */
public record ReportAnswer(String server, int accepted, List<Milestone> milestones, List<UUID> resend) {}
