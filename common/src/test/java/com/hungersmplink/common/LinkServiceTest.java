package com.hungersmplink.common;

import com.feastandfamine.api.FeastAndFamineApi;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.hungersmplink.common.message.LinkMessage;
import com.hungersmplink.common.stats.NameLookup;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The whole mod against a stand-in for HungerNet and a server without Minecraft. */
class LinkServiceTest {

    private static final UUID STEVE = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID ALEX = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final String STATS = "{\"stats\": {\"minecraft:custom\": {\"minecraft:play_time\": 72000, \"minecraft:deaths\": 3}}}";

    @TempDir
    Path folder;

    private final List<String> log = new CopyOnWriteArrayList<>();
    private FakeApi api;
    private FakePlatform platform;
    private LinkService service;

    @BeforeEach
    void setUp() throws IOException {
        api = new FakeApi();
        platform = new FakePlatform(folder.resolve("server"));
    }

    @AfterEach
    void tearDown() {
        if (service != null) service.close();
        api.close();
    }

    private Path config() {
        return folder.resolve("config");
    }

    /** Starts the mod; reports and reminders happen only when a test asks (theirs is a minute). */
    private void start(String token) throws IOException {
        Files.createDirectories(config());
        Files.writeString(config().resolve("config.yaml"), "api-url: " + api.url() + "\n");
        if (token != null) new Storage(config()).saveToken(token);
        service = new LinkService(config(), platform, "1.0.0", (level, message) -> log.add(level + " " + message),
                player -> NameLookup.Answer.UNKNOWN, new LinkService.Timing(60_000, 60_000, 50, 60_000));
        service.start();
    }

    private static void eventually(BooleanSupplier condition, String what) {
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) throw new AssertionError("Never happened: " + what);
            try {
                Thread.sleep(10);
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
        }
    }

    private static String plain(List<LinkMessage> messages) {
        return messages.stream().map(LinkMessage::plain).collect(Collectors.joining("\n"));
    }

    // Reports

    @Test
    void reportsThePlayerCountAndChangedStatistics() throws IOException {
        platform.online.put(STEVE, "Steve");
        platform.statistics(STEVE, STATS, 1_700_000_000_000L);
        PlayerFile.write(platform.folder.resolve("world").resolve("playerdata"), STEVE, 34, 0.5f);
        start(FakeApi.TOKEN);
        service.report();
        FakeApi.Request request = api.requests.getFirst();
        assertEquals("POST", request.method());
        assertEquals("Bearer " + FakeApi.TOKEN, request.authorization());
        assertEquals("HungerSMPLink/1.0.0 (Paper; 1.21.11)", request.userAgent());
        assertEquals(1, request.body().get("online").getAsInt());
        assertEquals(50, request.body().get("max_players").getAsInt());
        assertEquals("1.21.11", request.body().get("minecraft_version").getAsString());
        JsonObject steve = request.body().getAsJsonArray("players").get(0).getAsJsonObject();
        assertEquals("Steve", steve.get("name").getAsString());
        assertEquals("2023-11-14T22:13:20Z", steve.get("last_seen").getAsString());
        assertEquals(3600, steve.getAsJsonObject("stats").get("play_seconds").getAsLong());
        assertEquals(3450, steve.getAsJsonObject("stats").get("xp_centilevels").getAsLong());
        assertTrue(log.contains("INFO Connected to HungerNet as Hunger SMP"), log.toString());

        service.report(); // nothing changed: still a report, without players
        assertEquals(0, api.requests.get(1).body().getAsJsonArray("players").size());
    }

    @Test
    void anOldWorldIsSentInBatches() throws IOException {
        for (int i = 0; i < 450; i++) {
            UUID player = new UUID(0x4000L, 0x8000000000000000L | i);
            platform.remembered.put(player, "Player" + i);
            platform.statistics(player, STATS, 1_700_000_000_000L + i * 1000L);
        }
        start(FakeApi.TOKEN);
        service.report();
        List<Integer> sizes = api.to("/report").stream().map(r -> r.body().getAsJsonArray("players").size()).toList();
        assertEquals(List.of(200, 200, 50), sizes);
        assertEquals("Player449", api.requests.getFirst().body().getAsJsonArray("players").get(0).getAsJsonObject().get("name").getAsString());

        // Not again after a restart.
        service.close();
        api.requests.clear();
        start(null);
        service.report();
        assertEquals(0, api.requests.getFirst().body().getAsJsonArray("players").size());
        assertTrue(plain(service.console("status")).contains("450 players, 0 waiting"));
    }

    @Test
    void onePlayerHungerNetRefusesDoesNotHoldUpTheOthers() throws IOException {
        for (int i = 0; i < 7; i++) {
            UUID player = new UUID(0x4000L, 0x8000000000000000L | i);
            platform.remembered.put(player, "Player" + i);
            platform.statistics(player, STATS, 1_700_000_000_000L + i * 1000L);
        }
        api.refusedPlayer = "\"Player3\"";
        start(FakeApi.TOKEN);
        service.report();
        List<String> accepted = api.to("/report").stream().map(r -> r.body().getAsJsonArray("players"))
                .filter(players -> !players.toString().contains("Player3"))
                .flatMap(players -> players.asList().stream()).map(p -> p.getAsJsonObject().get("name").getAsString()).toList();
        assertEquals(6, accepted.size());
        assertEquals(1, log.stream().filter(line -> line.contains("Player3")).count(), log.toString());
        api.requests.clear();
        service.report();
        assertEquals(1, api.requests.size());
    }

    @Test
    void statisticsCanBeTurnedOff() throws IOException {
        platform.statistics(STEVE, STATS, 1_700_000_000_000L);
        platform.online.put(STEVE, "Steve");
        start(FakeApi.TOKEN);
        Files.writeString(config().resolve("config.yaml"), "api-url: " + api.url() + "\nstatistics: false\n");
        assertTrue(plain(service.console("reload")).contains("✔"));
        service.report();
        assertEquals(new JsonArray(), api.requests.getFirst().body().get("players"));
        assertEquals(1, api.requests.getFirst().body().get("online").getAsInt());
        assertTrue(plain(service.console("sync")).contains("turned off"));
    }

    @Test
    void troubleIsLoggedOnceAndSoIsItsEnd() throws IOException {
        start(FakeApi.TOKEN);
        service.report();
        api.broken = 503;
        service.report();
        service.report();
        assertEquals(1, log.stream().filter(line -> line.startsWith("WARN")).count(), log.toString());
        assertTrue(plain(service.console("status")).contains("503"));
        api.broken = 0;
        service.report();
        assertTrue(log.contains("INFO HungerNet can be reached again"), log.toString());
        api.token = "hnmc_replaced";
        service.report();
        service.report();
        assertEquals(1, log.stream().filter(line -> line.contains("replaced or revoked")).count(), log.toString());
    }

    // Milestones

    private static String milestone(UUID player, String title) {
        return "{\"uuid\": \"" + player + "\", \"name\": \"Old name\", \"title\": \"" + title + "\", \"url\": \"https://hungersmp.com/players/Steve\"}";
    }

    private List<String> broadcasts() {
        return platform.broadcasts.stream().map(LinkMessage::plain).toList();
    }

    @Test
    void everyoneHearsAboutAMilestone() throws IOException {
        platform.online.put(STEVE, "Steve");
        start(FakeApi.TOKEN);
        service.report(); // an API that doesn't know milestones yet
        assertEquals(List.of(), broadcasts());
        api.milestones = "[" + milestone(STEVE, "100 hours played") + "]";
        service.report();
        assertEquals(List.of("  ★ Steve reached 100 hours played"), broadcasts());
        assertEquals("https://hungersmp.com/players/Steve", platform.broadcasts.getFirst().url());
        assertTrue(log.contains("INFO Steve reached 100 hours played"), log.toString());
        assertEquals(List.of(), platform.chat);
        api.milestones = "[]";
        service.report();
        assertEquals(1, broadcasts().size());
    }

    @Test
    void whoeverIsNotVisiblyOnIsNotAnnounced() throws IOException {
        platform.online.put(ALEX, "Alex");
        platform.vanished.add(ALEX);
        start(FakeApi.TOKEN);
        api.milestones = "[" + milestone(STEVE, "100 deaths") + ", " + milestone(ALEX, "50 player kills") + "]";
        service.report();
        assertEquals(List.of(), broadcasts());
        assertFalse(String.join("\n", log).contains("reached"), log.toString());
        assertEquals(0, api.requests.getFirst().body().get("online").getAsInt());
    }

    @Test
    void aStrangeAnswerNeitherBreaksReportsNorFloodsTheChat() throws IOException {
        platform.online.put(STEVE, "Steve");
        platform.statistics(STEVE, STATS, 1_700_000_000_000L);
        start(FakeApi.TOKEN);
        String many = IntStream.rangeClosed(1, 50).mapToObj(i -> milestone(STEVE, i + " deaths")).collect(Collectors.joining(", "));
        api.milestones = "[null, 1, {}, {\"uuid\": \"x\", \"title\": \"x\"}, " + many + "]";
        service.report();
        assertEquals(LinkService.MAX_ANNOUNCED, broadcasts().size());
        assertEquals("  ★ Steve reached 1 deaths", broadcasts().getFirst());
        api.milestones = "\"soon\"";
        service.report();
        assertEquals(LinkService.MAX_ANNOUNCED, broadcasts().size());
        assertTrue(plain(service.console("status")).contains("1 player, 0 waiting"));
        assertEquals(List.of(), log.stream().filter(line -> !line.startsWith("INFO")).toList());
    }

    @Test
    void milestonesOfEveryBatchCountEvenIfTheNextOneFails() throws IOException {
        for (int i = 0; i < 2; i++) {
            UUID player = new UUID(0x4000L, 0x8000000000000000L | i);
            platform.remembered.put(player, "Player" + i);
            platform.statistics(player, STATS, 1_700_000_000_000L + i * 1000L);
        }
        platform.online.put(STEVE, "Steve");
        api.refusedPlayer = "\"Player0\""; // so the report is split in two
        api.milestones = "[" + milestone(STEVE, "100 hours played") + "]";
        start(FakeApi.TOKEN);
        service.report();
        assertEquals(List.of("  ★ Steve reached 100 hours played"), broadcasts());
    }

    @Test
    void announcementsCanBeTurnedOff() throws IOException {
        platform.online.put(STEVE, "Steve");
        start(FakeApi.TOKEN);
        api.milestones = "[" + milestone(STEVE, "100 hours played") + "]";
        Files.writeString(config().resolve("config.yaml"), "api-url: " + api.url() + "\nannounce-milestones: false\n");
        service.console("reload");
        service.report();
        assertEquals(List.of(), broadcasts());
        Files.writeString(config().resolve("config.yaml"), "api-url: " + api.url() + "\n"); // a file from 1.0.0
        service.console("reload");
        service.report();
        assertEquals(1, broadcasts().size());
    }

    @Test
    void aMilestoneReachedWhenLeavingIsAnnouncedOnceThePlayerIsBack() throws IOException {
        platform.online.put(ALEX, "Alex");
        start(FakeApi.TOKEN);
        api.milestones = "[" + milestone(STEVE, "100 hours played") + "]";
        service.report();
        api.milestones = "[]";
        service.report();
        assertEquals(List.of(), broadcasts());

        service.close(); // also after a restart
        start(null);
        platform.online.put(STEVE, "Steve");
        service.report();
        service.report();
        assertEquals(List.of("  ★ Steve reached 100 hours played"), broadcasts());
        assertEquals("https://hungersmp.com/players/Steve", platform.broadcasts.getFirst().url());
    }

    @Test
    void hiddenPlayersAreNotAnnouncedWhenTheyAreBack() throws IOException {
        start(FakeApi.TOKEN);
        api.milestones = "[" + milestone(STEVE, "100 hours played") + "]";
        service.report();
        api.milestones = null;
        platform.online.put(STEVE, "Steve");
        service.player(STEVE, "Steve", "hide");
        eventually(() -> platform.said("off the leaderboards"), "hidden");
        service.report();
        assertEquals(List.of(), broadcasts());
    }

    // Setting up

    @Test
    void withoutATokenNothingIsSent() throws IOException {
        start(null);
        service.report();
        service.player(STEVE, "Steve");
        assertEquals(List.of(), api.requests);
        assertTrue(platform.said("isn't set up"));
        assertTrue(log.getFirst().contains("smplink setup"));
        assertTrue(plain(service.console("status")).contains("Not connected"));
    }

    @Test
    void setUpFromTheConsole() throws IOException {
        platform.online.put(STEVE, "Steve");
        platform.statistics(STEVE, STATS, 1_700_000_000_000L);
        start(null);
        for (String wrong : new String[] {"hnmc_short", "password", FakeApi.TOKEN + "!"}) {
            assertTrue(plain(service.console("setup", wrong)).contains("isn't a complete token"));
        }
        assertTrue(plain(service.console("setup")).contains("missing"));
        assertTrue(plain(service.console("setup", FakeApi.TOKEN)).contains("Saved"));
        eventually(() -> log.contains("INFO Connected to HungerNet as Hunger SMP"), "connected");
        assertEquals(1, api.requests.getFirst().body().getAsJsonArray("players").size());
        assertTrue(plain(service.console("status")).contains("Connected as Hunger SMP"));
        assertFalse(String.join("\n", log).contains(FakeApi.TOKEN));
        assertFalse(plain(service.console("status")).contains(FakeApi.TOKEN));

        // Everyone once more.
        api.requests.clear();
        service.console("sync");
        eventually(() -> !api.requests.isEmpty(), "sync");
        assertEquals(1, api.requests.getFirst().body().getAsJsonArray("players").size());

        service.console("forget");
        assertNull(new Storage(config()).token());
        api.requests.clear();
        service.report();
        assertEquals(List.of(), api.requests);
    }

    @Test
    void aBadConfigKeepsTheOldOne() throws IOException {
        start(FakeApi.TOKEN);
        Files.writeString(config().resolve("config.yaml"), "api-url: http://hungernet.example/api\n");
        assertTrue(plain(service.console("reload")).contains("https://"));
        service.report();
        assertEquals(1, api.requests.size());
        assertTrue(plain(service.console("whatever")).contains("smplink setup <token>"));
    }

    // Players

    @Test
    void linkingFromCodeToConfirmation() throws IOException {
        platform.online.put(STEVE, "Steve");
        start(FakeApi.TOKEN);
        service.player(STEVE, "Steve");
        eventually(() -> platform.said("BCDF-2345"), "a code");
        JsonObject asked = api.to("/link-codes").getFirst().body();
        assertEquals("Steve", asked.get("name").getAsString());
        assertEquals(STEVE.toString(), asked.get("uuid").getAsString());
        LinkMessage link = platform.messages.stream().filter(m -> m.kind() == LinkMessage.Kind.LINK).findFirst().orElseThrow();
        assertEquals("https://account.hungernet.dev/minecraft#code=BCDF-2345", link.url());
        assertFalse(platform.said("Linked to"));

        api.link(STEVE.toString(), "alex");
        eventually(() -> platform.said("Linked to Alex P (@alex)"), "told it worked");
        int asking = api.requests.size();
        sleep(200);
        assertEquals(asking, api.requests.size(), "stops asking once it's linked");
    }

    @Test
    void linkedPlayersSeeTheirAccountInsteadOfACode() throws IOException {
        api.link(STEVE.toString(), "alex");
        start(FakeApi.TOKEN);
        service.player(STEVE, "Steve");
        eventually(() -> platform.said("Linked to Alex P (@alex)"), "status");
        assertEquals(List.of(), api.to("/link-codes"));
        service.player(STEVE, "Steve", "status"); // too soon
        assertTrue(platform.said("One moment"));
        service.player(ALEX, "Alex", Commands.UNLINK);
        eventually(() -> platform.said("isn't linked"), "nothing to undo");
    }

    @Test
    void unlinking() throws IOException {
        api.link(STEVE.toString(), "alex");
        start(FakeApi.TOKEN);
        service.player(STEVE, "Steve", Commands.UNLINK);
        eventually(() -> platform.said("isn't linked to HungerNet anymore"), "unlinked");
        assertTrue(api.linked.isEmpty());
    }

    @Test
    void hidingAndShowingStatistics() throws IOException {
        platform.online.put(STEVE, "Steve");
        platform.online.put(ALEX, "Alex");
        platform.statistics(STEVE, STATS, 1_700_000_000_000L);
        start(FakeApi.TOKEN);
        service.report();
        service.player(STEVE, "Steve", "hide");
        eventually(() -> platform.said("off the leaderboards"), "hidden");
        assertTrue(api.requests.getLast().body().get("hidden").getAsBoolean());
        service.report();
        assertEquals(0, api.requests.getLast().body().getAsJsonArray("players").size());

        sleep(PlayerCommands.COOLDOWN.toMillis());
        service.player(STEVE, "Steve", "SHOW");
        eventually(() -> platform.said("in a minute"), "shown");
        service.report(); // HungerNet deleted them, so they're sent again though nothing changed
        assertEquals(1, api.requests.getLast().body().getAsJsonArray("players").size());
        service.player(ALEX, "Alex", "dance");
        eventually(() -> platform.said("/link hide"), "help");
    }

    private List<String> lastSent() {
        return api.to("/report").getLast().body().getAsJsonArray("players").asList().stream()
                .map(player -> player.getAsJsonObject().get("name").getAsString()).toList();
    }

    @Test
    void hiddenPlayersAreNotSent() throws IOException {
        platform.online.put(STEVE, "Steve");
        platform.online.put(ALEX, "Alex");
        platform.statistics(STEVE, STATS, 1_700_000_000_000L);
        platform.statistics(ALEX, STATS, 1_700_000_000_000L);
        start(FakeApi.TOKEN);
        service.player(STEVE, "Steve", "hide");
        eventually(() -> platform.said("off the leaderboards"), "hidden");
        service.report();
        assertEquals(List.of("Alex"), lastSent());

        // Not after they played on, a restart or a sync either.
        platform.statistics(STEVE, STATS, 1_700_000_100_000L);
        service.close();
        start(null);
        service.report();
        assertEquals(List.of(), lastSent());
        service.tracker().everyoneAgain();
        service.report();
        assertEquals(List.of("Alex"), lastSent());

        service.player(STEVE, "Steve", "show");
        eventually(() -> platform.said("in a minute"), "shown");
        service.report();
        assertEquals(List.of("Steve"), lastSent());
    }

    @Test
    void hidingAndShowingOnTheWebsite() throws IOException {
        platform.online.put(STEVE, "Steve");
        platform.online.put(ALEX, "Alex");
        platform.statistics(STEVE, STATS, 1_700_000_000_000L);
        platform.statistics(ALEX, STATS, 1_700_000_000_000L);
        api.hide(STEVE.toString(), true);
        start(FakeApi.TOKEN);
        service.report(); // accepts one of two, so the mod asks who it is
        assertEquals(2, lastSent().size());
        platform.statistics(STEVE, STATS, 1_700_000_100_000L);
        int before = api.requests.size();
        service.report();
        assertEquals(List.of(), lastSent());
        assertEquals(before + 1, api.requests.size(), "it knows now");

        // Shown again there: noticed even if the player doesn't come back.
        service.close();
        start(null);
        api.hide(STEVE.toString(), false);
        service.report();
        service.report();
        assertEquals(List.of("Steve"), lastSent());
        service.report();
        assertEquals(List.of(), lastSent());
    }

    @Test
    void hungerNetCanAskForAPlayerAgain() throws IOException {
        platform.online.put(STEVE, "Steve");
        platform.statistics(STEVE, STATS, 1_700_000_000_000L);
        start(FakeApi.TOKEN);
        service.report();
        api.resend = "[\"" + STEVE + "\", \"" + ALEX + "\", 5, null, {}, \"x\"]";
        service.report();
        assertEquals(List.of(), lastSent());
        api.resend = "\"all\"";
        service.report();
        assertEquals(List.of("Steve"), lastSent());
        service.report();
        assertEquals(List.of(), lastSent());
    }

    @Test
    void showingWhileAReportIsAnsweredIsNotLost() throws IOException {
        platform.online.put(STEVE, "Steve");
        platform.statistics(STEVE, STATS, 1_700_000_000_000L);
        start(FakeApi.TOKEN);
        api.whileReporting = () -> service.tracker().again(STEVE);
        service.report();
        api.whileReporting = () -> service.tracker().everyoneAgain();
        service.report();
        assertEquals(List.of("Steve"), lastSent());
        api.whileReporting = () -> {};
        service.report();
        assertEquals(List.of("Steve"), lastSent());
        service.report();
        assertEquals(List.of(), lastSent());
    }

    @Test
    void aHugePlayerLimitIsCapped() throws IOException {
        platform.maxPlayers = Integer.MAX_VALUE;
        start(FakeApi.TOKEN);
        service.report();
        assertEquals(1_000_000, api.requests.getFirst().body().get("max_players").getAsInt());
    }

    @Test
    void playersHearWhenItDoesNotWork() throws IOException {
        start(FakeApi.TOKEN);
        api.broken = 429;
        service.player(STEVE, "Steve");
        eventually(() -> platform.said("Try again in 4 minutes"), "too many codes");
        api.close();
        service.player(ALEX, "Alex");
        eventually(() -> platform.said("can't be reached right now"), "unreachable");
        // Details are for the console, not for players.
        assertFalse(platform.said("127.0.0.1"));
    }

    // Reminders

    private static final Instant NOON = Instant.parse("2026-01-01T12:00:00Z");
    private static final String REMINDER = "Hunger SMP Link » " + Config.DEFAULT_LINK_REMINDER;

    /** How many reminders were sent by {@code minute} past noon. */
    private int remindedBy(int minute) {
        service.remind(NOON.plusSeconds(minute * 60L));
        return platform.chat.size();
    }

    private void reload(String yaml) throws IOException {
        Files.writeString(config().resolve("config.yaml"), "api-url: " + api.url() + "\n" + yaml);
        assertTrue(plain(service.console("reload")).contains("✔"));
    }

    @Test
    void unlinkedPlayersAreRemindedOnJoiningAndThenAtTheInterval() throws IOException {
        api.link(ALEX.toString(), "alex");
        platform.online.put(STEVE, "Steve");
        platform.online.put(ALEX, "Alex");
        start(FakeApi.TOKEN);
        assertEquals(1, remindedBy(0));
        assertEquals(List.of(REMINDER), platform.chat);
        int asked = api.requests.size();
        assertEquals(1, remindedBy(29));
        assertEquals(asked, api.requests.size(), "HungerNet is only asked when a reminder is due");
        assertEquals(2, remindedBy(30));
        assertEquals(2, remindedBy(31));

        // Whoever comes back is told at once.
        platform.online.remove(STEVE);
        assertEquals(2, remindedBy(32));
        platform.online.put(STEVE, "Steve");
        assertEquals(3, remindedBy(33));

        // Linked meanwhile, and undone again.
        api.link(STEVE.toString(), "steve");
        assertEquals(3, remindedBy(63));
        api.linked.remove(STEVE.toString());
        assertEquals(4, remindedBy(93));
    }

    @Test
    void theReminderIsConfigurable() throws IOException {
        platform.online.put(STEVE, "Steve");
        start(FakeApi.TOKEN);
        reload("link-reminder-message: \"\"\n");
        assertEquals(0, remindedBy(0));
        assertEquals(List.of(), api.requests);
        reload("link-reminder-message: \"Join us!\\nType /link\"\nlink-reminder-minutes: 0\n");
        assertEquals(2, remindedBy(1));
        assertEquals(List.of("Hunger SMP Link » Join us!", "Type /link"), platform.chat);
        assertEquals(2, remindedBy(5000), "only on joining");
        reload("link-reminder-minutes: 5\n");
        assertEquals(3, remindedBy(5001));
        assertEquals(3, remindedBy(5005));
        assertEquals(4, remindedBy(5006));
    }

    @Test
    void nobodyIsRemindedWhileHungerNetCannotSayWhoIsLinked() throws IOException {
        platform.online.put(STEVE, "Steve");
        start(null);
        assertEquals(0, remindedBy(0));
        service.console("setup", FakeApi.TOKEN);
        api.broken = 503;
        assertEquals(0, remindedBy(1));
        api.broken = 0;
        service.remind(NOON.plusSeconds(90));
        assertEquals(List.of(), platform.chat, "not asked again at once");
        assertEquals(1, remindedBy(2));
    }

    private static void sleep(long milliseconds) {
        try {
            Thread.sleep(milliseconds);
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    // Feast & Famine

    private static String faf(String state, int age, boolean paused) {
        return "{\"format\": 1, \"mod_version\": \"1.0-dev.15\", \"timings\": {\"a\": null}, \"drops\": {}, \"creatures\": {}, \"world\": {\"state\": \""
                + state + "\", \"age_seconds\": " + age + ", \"paused\": " + paused + "}}";
    }

    private void withFeastAndFamine() {
        FeastAndFamineApi.snapshot = faf("balance", 5, false);
        platform.feastAndFamine = getClass().getClassLoader();
    }

    private JsonObject lastFaf() {
        return api.to("/feast-and-famine").getLast().body();
    }

    @Test
    void feastAndFamineIsSentWhenItChangesAndOnceAMinute() throws Exception {
        withFeastAndFamine();
        start(FakeApi.TOKEN);
        eventually(() -> api.to("/feast-and-famine").size() == 1, "the snapshot");
        assertTrue(lastFaf().getAsJsonObject("timings").get("a").isJsonNull(), "as the mod gave it");
        FeastAndFamineApi.snapshot = faf("balance", 9, false);
        Thread.sleep(300);
        assertEquals(1, api.to("/feast-and-famine").size(), "time alone is no news");

        FeastAndFamineApi.snapshot = faf("balance", 9, true);
        eventually(() -> api.to("/feast-and-famine").size() == 2, "the pause, which nobody is told of");
        FeastAndFamineApi.snapshot = faf("plenty", 0, true);
        FeastAndFamineApi.CHANGES.forEach(Runnable::run);
        eventually(() -> lastFaf().getAsJsonObject("world").get("state").getAsString().equals("plenty"), "the new state");

        service.report();
        assertTrue(api.to("/report").getLast().body().get("feast_and_famine").getAsBoolean());
        String status = plain(service.console("status"));
        assertTrue(status.contains("1.0-dev.15, sent "), status);
        service.close();
        assertEquals(0, FeastAndFamineApi.CHANGES.size() + FeastAndFamineApi.EVENTS.size());
    }

    @Test
    void newsArriveInOrderOnceHungerNetCanBeReached() throws Exception {
        withFeastAndFamine();
        start(FakeApi.TOKEN);
        eventually(() -> api.to("/feast-and-famine").size() == 1, "the snapshot");
        for (int i = 0; i < 120; i++) for (var listener : FeastAndFamineApi.EVENTS) listener.accept("{\"event\": \"e" + i + "\", \"message\": null}");
        eventually(() -> sentEvents().size() >= 120, "the news");
        assertEquals(IntStream.range(0, 120).mapToObj(i -> "e" + i).toList(), sentEvents());

        api.faf = 422;
        FeastAndFamineApi.EVENTS.forEach(listener -> listener.accept("{\"event\": \"bad\"}"));
        eventually(() -> log.stream().anyMatch(line -> line.contains("didn't accept news")), "the refusal");
        api.faf = 200;
        FeastAndFamineApi.EVENTS.forEach(listener -> listener.accept("{\"event\": \"good\"}"));
        eventually(() -> sentEvents().contains("good"), "the next one");
        assertEquals(1, sentEvents().stream().filter("bad"::equals).count());

        api.faf = 500;
        FeastAndFamineApi.EVENTS.forEach(listener -> listener.accept("{\"event\": \"late\"}"));
        eventually(() -> plain(service.console("status")).contains("didn't accept Feast & Famine (500"), "the problem");
        api.faf = 200;
        service.console("setup", FakeApi.TOKEN); // a new connection doesn't wait
        eventually(() -> sentEvents().size() == 124, "the one that waited");
        assertEquals("late", sentEvents().getLast());
    }

    private List<String> sentEvents() {
        return api.to("/feast-and-famine/events").stream().flatMap(request -> request.body().getAsJsonArray("events").asList().stream())
                .map(event -> event.getAsJsonObject().get("event").getAsString()).toList();
    }

    @Test
    void onlyWhatConfigAllowsIsShown() throws Exception {
        withFeastAndFamine();
        Files.createDirectories(folder.resolve("FeastAndFamine/storage/backups/before-1.0-dev.15"));
        Files.writeString(folder.resolve("FeastAndFamine/storage/backups/before-1.0-dev.15/link.yaml"), "share: { drops: false, creatures: true }\n");
        start(FakeApi.TOKEN);
        eventually(() -> api.to("/feast-and-famine").size() == 1, "the snapshot");
        assertTrue(lastFaf().get("drops").isJsonNull());
        assertTrue(lastFaf().get("creatures").isJsonObject());
        String config = Files.readString(config().resolve("config.yaml"));
        assertTrue(config.contains("feast-and-famine: [timings, creatures, world]"), config);

        Files.writeString(config().resolve("config.yaml"), "api-url: " + api.url() + "\nfeast-and-famine: []\n");
        service.console("reload");
        FeastAndFamineApi.EVENTS.forEach(listener -> listener.accept("{\"event\": \"x\"}"));
        service.report();
        assertFalse(api.to("/report").getLast().body().get("feast_and_famine").getAsBoolean());
        Thread.sleep(200);
        assertEquals(1, api.to("/feast-and-famine").size());
        assertEquals(List.of(), sentEvents());
        FeastAndFamineShare.migrate(config(), (level, message) -> {});
        assertTrue(Files.readString(config().resolve("config.yaml")).endsWith("feast-and-famine: []\n"), "the owner's choice stays");
    }

    @Test
    void anOldFeastAndFamineIsNamedAndOneThatIsMissingIsNot() throws Exception {
        start(FakeApi.TOKEN);
        service.report();
        assertFalse(api.to("/report").getLast().body().get("feast_and_famine").getAsBoolean());
        assertFalse(plain(service.console("status")).contains("Feast"));
        platform.feastAndFamine = ClassLoader.getPlatformClassLoader();
        eventually(() -> plain(service.console("status")).contains("too old"), "the version it needs");
        assertEquals(1, log.stream().filter(line -> line.contains("too old")).count());
    }
}
