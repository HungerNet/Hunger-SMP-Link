package com.hungersmplink.common.api;

import java.util.List;

/** What HungerNet answers to a report: the server's name there, and what players just reached. */
public record ReportAnswer(String server, List<Milestone> milestones) {}
