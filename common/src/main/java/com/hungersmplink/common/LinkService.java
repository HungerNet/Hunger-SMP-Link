package com.hungersmplink.common;

import com.hungersmplink.common.api.ApiClient;
import com.hungersmplink.common.api.ApiException;
import com.hungersmplink.common.api.Milestone;
import com.hungersmplink.common.api.PlayerReport;
import com.hungersmplink.common.api.ReportAnswer;
import com.hungersmplink.common.api.ServerReport;
import com.hungersmplink.common.message.LinkMessage;
import com.hungersmplink.common.stats.NameLookup;
import com.hungersmplink.common.stats.StatisticsTracker;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;

/**
 * The mod, independent of the loader: it reports to HungerNet every minute and runs what the
 * commands ask for. Everything that waits (for HungerNet, for files) happens on two threads of
 * its own, never on a server thread.
 *
 * <p>It only makes outgoing requests. No port is opened and HungerNet can't send the server
 * anything to do; the answer to a report can only add a line to the chat (see
 * {@link #announce}).
 */
public final class LinkService implements AutoCloseable {

    /** What the API takes at once. */
    static final int BATCH = 200;
    /** Batches per report, so the first report of an old world comes in over a few minutes. */
    static final int BATCHES_PER_REPORT = 5;
    /** Lines in the chat per report, whatever the answer says. */
    static final int MAX_ANNOUNCED = 5;
    /** Players per report whose settings are asked for. */
    static final int ASKED_PER_REPORT = 20;
    /** How often hidden players are asked for: they may show their statistics again on the website. */
    static final Duration ASK_HIDDEN_EVERY = Duration.ofMinutes(5);

    /** How often things repeat; shorter in tests. */
    public record Timing(long firstReportMs, long reportMs, long pollMs, long joinsMs) {

        static Timing of(Config config) {
            return new Timing(5_000, config.reportSeconds() * 1_000L, 10_000, 2_000);
        }
    }

    private final Path folder;
    private final Platform platform;
    private final String version;
    private final Logger log;
    private final Storage storage;
    private final Timing timing;
    private final StatisticsTracker tracker;
    private final PlayerCommands players;
    private final LinkReminders reminders;
    private final FeastAndFamine feastAndFamine;
    // Only used while reporting.
    private final WaitingMilestones waitingMilestones;
    /** Whose settings to ask for: a report came back with fewer players accepted, or they're hidden. */
    private final Set<UUID> toAsk = new LinkedHashSet<>();
    private Instant askedHidden = Instant.MIN;
    private final ScheduledExecutorService threads;
    /** One report at a time. Never held on a server thread, unlike this object's own lock. */
    private final ReentrantLock reporting = new ReentrantLock();

    private volatile Config config = Config.defaults();
    private volatile ApiClient api;
    private volatile ScheduledFuture<?> reports;

    // What `smplink status` shows.
    private volatile String connectedTo;
    private volatile Instant lastReport;
    private volatile String problem;

    public LinkService(Path folder, Platform platform, String version, Logger log, NameLookup lookup) {
        this(folder, platform, version, log, lookup, null);
    }

    LinkService(Path folder, Platform platform, String version, Logger log, NameLookup lookup, Timing timing) {
        this.folder = folder;
        this.platform = platform;
        this.version = version;
        this.log = log;
        this.storage = new Storage(folder);
        this.timing = timing;
        this.waitingMilestones = new WaitingMilestones(storage, log);
        this.tracker = new StatisticsTracker(platform, storage, lookup, log);
        AtomicInteger number = new AtomicInteger();
        this.threads = Executors.newScheduledThreadPool(2, task -> {
            Thread thread = new Thread(task, "HungerSMPLink-" + number.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        });
        this.players = new PlayerCommands(this, platform);
        this.reminders = new LinkReminders(this, platform);
        this.feastAndFamine = new FeastAndFamine(this, platform, () -> later(this::feastAndFamine));
    }

    // Starting, reloading, stopping -----------------------------------------------------------

    public void start() {
        try {
            FeastAndFamineShare.migrate(folder, log);
            config = Config.load(folder);
        } catch (IOException e) {
            log.error(e.getMessage() + ". Using the defaults until it's fixed and `smplink reload` is run.");
        }
        feastAndFamine.find();
        connect();
        if (api == null) {
            log.warn("Not connected to HungerNet yet. Create a token under Admin > Minecraft on admin.hungernet.dev, "
                    + "then run: smplink setup <token>");
        }
        schedule();
        long poll = timing().pollMs();
        threads.scheduleWithFixedDelay(guarded(players::poll), poll, poll, TimeUnit.MILLISECONDS);
        threads.scheduleWithFixedDelay(guarded(this::feastAndFamine), poll, poll, TimeUnit.MILLISECONDS);
        long joins = timing().joinsMs();
        threads.scheduleWithFixedDelay(guarded(() -> remind(Instant.now())), joins, joins, TimeUnit.MILLISECONDS);
    }

    /** Re-reads config.yaml and the token. Throws with a message for the admin; then nothing changed. */
    synchronized void reload() throws IOException {
        config = Config.load(folder);
        connect();
        schedule();
    }

    private Timing timing() {
        return timing != null ? timing : Timing.of(config);
    }

    private synchronized void schedule() {
        if (reports != null) reports.cancel(false);
        Timing now = timing();
        reports = threads.scheduleWithFixedDelay(guarded(this::report), now.firstReportMs(), now.reportMs(), TimeUnit.MILLISECONDS);
    }

    private synchronized void connect() {
        ApiClient previous = api;
        api = null;
        connectedTo = null;
        problem = null;
        try {
            String token = storage.token();
            if (token != null) {
                String userAgent = "HungerSMPLink/" + version + " (" + platform.name() + "; " + platform.minecraftVersion() + ")";
                api = new ApiClient(config.apiUrl(), token, userAgent, config.debug() ? line -> log.info("API " + line) : null);
            }
        } catch (IOException e) {
            log.error("Can't read the token: " + e.getMessage());
        }
        if (previous != null) previous.close();
    }

    @Override
    public void close() {
        threads.shutdownNow();
        ApiClient current = api;
        api = null;
        if (current != null) current.close();
        feastAndFamine.close();
        try {
            threads.awaitTermination(2, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** One failing pass must not end the schedule (a thrown exception would). */
    private Runnable guarded(Runnable task) {
        return () -> {
            try {
                task.run();
            } catch (RuntimeException e) {
                if (!threads.isShutdown()) log.error("Unexpected error: " + e);
            }
        };
    }

    /** Runs {@code task} on the mod's threads soon. */
    void later(Runnable task) {
        try {
            threads.execute(guarded(task));
        } catch (RejectedExecutionException e) {
            // The server is stopping.
        }
    }

    // Reporting -------------------------------------------------------------------------------

    /** One report: the player count, and the statistics that changed. Only on the mod's threads. */
    void report() {
        reporting.lock();
        try {
            sendReport();
        } finally {
            reporting.unlock();
        }
    }

    private void sendReport() {
        ApiClient current = api;
        if (current == null) return;
        List<Milestone> milestones = new ArrayList<>();
        try {
            for (int batch = 0; batch < BATCHES_PER_REPORT; batch++) {
                List<PlayerReport> changed = config.statistics() ? tracker.changed(BATCH) : List.of();
                if (batch > 0 && changed.isEmpty()) break;
                send(current, changed, milestones);
                if (changed.size() < BATCH) break;
            }
        } catch (ApiException e) {
            // Unless the token was changed meanwhile, which closes the old connection.
            if (current == api) failed(e);
        }
        announce(milestones);
        askWhoHides(current);
    }

    /**
     * Players can hide their statistics on the website too. HungerNet says how many of a report it
     * accepted, not whom it left out, so the mod asks and stops sending those.
     */
    private void askWhoHides(ApiClient current) {
        if (!config.statistics()) return;
        Instant now = Instant.now();
        if (askedHidden.isBefore(now.minus(ASK_HIDDEN_EVERY))) {
            askedHidden = now;
            toAsk.addAll(tracker.hidden());
        }
        try {
            Iterator<UUID> next = toAsk.iterator();
            for (int asked = 0; asked < ASKED_PER_REPORT && next.hasNext(); asked++) {
                UUID player = next.next();
                tracker.hidden(player, current.player(player).hidden());
                next.remove();
            }
        } catch (ApiException e) {
            // With the next report.
        }
    }

    /** @param milestones takes what the answers say players reached */
    private void send(ApiClient current, List<PlayerReport> batch, List<Milestone> milestones) throws ApiException {
        Platform.Online online = platform.online();
        try {
            ReportAnswer answer = current.report(new ServerReport(online.players(), online.maxPlayers(), platform.name(),
                    platform.minecraftVersion(), version, feastAndFamine.shown(), batch));
            tracker.sent(batch);
            if (answer.accepted() < batch.size()) batch.forEach(player -> toAsk.add(player.uuid()));
            answer.resend().forEach(tracker::again);
            milestones.addAll(answer.milestones());
            if (current == api) succeeded(answer.server());
        } catch (ApiException e) {
            // Refused as invalid: find the player it's about, so the others still get through.
            if (e.status() != 422 || batch.isEmpty()) throw e;
            if (batch.size() == 1) {
                log.warn("HungerNet didn't accept the statistics of " + batch.getFirst().name() + ": " + e.getMessage());
                tracker.sent(batch);
                return;
            }
            int middle = batch.size() / 2;
            send(current, batch.subList(0, middle), milestones);
            send(current, batch.subList(middle, batch.size()), milestones);
        }
    }

    /** What Feast &amp; Famine has to say since the last time. */
    private void feastAndFamine() {
        ApiClient current = api;
        if (current == null) return;
        Instant now = Instant.now();
        try {
            feastAndFamine.send(current, now);
        } catch (ApiException e) {
            if (current == api && !threads.isShutdown()) feastAndFamine.failed(e, now);
        }
    }

    /** Tells everyone, unless the player hides it. For players who just left, once they're back. */
    private void announce(List<Milestone> reached) {
        if (!config.announceMilestones() || threads.isShutdown()) return;
        Platform.Online online = platform.online();
        Set<UUID> hidden = tracker.hidden();
        List<Milestone> milestones = new ArrayList<>(waitingMilestones.take(online.names().keySet()));
        List<Milestone> later = new ArrayList<>();
        for (Milestone milestone : reached) (online.names().containsKey(milestone.player()) ? milestones : later).add(milestone);
        waitingMilestones.add(later);
        int announced = 0;
        for (Milestone milestone : milestones) {
            String name = online.names().get(milestone.player());
            if (hidden.contains(milestone.player()) || online.vanished().contains(milestone.player())) continue;
            if (++announced > MAX_ANNOUNCED) return;
            platform.broadcast(LinkMessage.milestone(name, milestone.title(), milestone.url()));
            log.info(name + " reached " + milestone.title());
        }
    }

    private void succeeded(String server) {
        if (problem != null && server.equals(connectedTo)) log.info("HungerNet can be reached again");
        if (!server.equals(connectedTo)) log.info("Connected to HungerNet as " + server);
        connectedTo = server;
        lastReport = Instant.now();
        problem = null;
    }

    /** Logged when it starts, not every minute. */
    private void failed(ApiException e) {
        if (threads.isShutdown()) return;
        String message = describe(e);
        if (!message.equals(problem)) log.warn(message);
        problem = message;
    }

    /** What went wrong, for the console. */
    static String describe(ApiException e) {
        if (e.status() == ApiException.UNREACHABLE) return "HungerNet can't be reached (" + e.getMessage() + "); trying again every minute";
        if (e.tokenRefused()) {
            return "HungerNet refused the token: it was replaced or revoked. Create a new one under Admin > Minecraft, then run: smplink setup <token>";
        }
        return "HungerNet answered with an error (" + e.status() + ": " + e.getMessage() + "); trying again every minute";
    }

    /** Reminds whoever just joined, or was last reminded long enough ago, to link their account. */
    void remind(Instant now) {
        reminders.run(now);
    }

    // For the commands ------------------------------------------------------------------------

    /** Null until {@code smplink setup}. */
    ApiClient api() {
        return api;
    }

    Logger log() {
        return log;
    }

    Config config() {
        return config;
    }

    Platform platform() {
        return platform;
    }

    String version() {
        return version;
    }

    StatisticsTracker tracker() {
        return tracker;
    }

    FeastAndFamine feastAndFamineStatus() {
        return feastAndFamine;
    }

    String connectedTo() {
        return connectedTo;
    }

    Instant lastReport() {
        return lastReport;
    }

    String problem() {
        return problem;
    }

    /** Saves the token, forgets what was sent with the old one, and connects. */
    void setUp(String token) throws IOException {
        storage.saveToken(token);
        connect();
        sendEveryone();
    }

    /** Everyone's statistics again, soon. */
    void sendEveryone() {
        later(() -> {
            tracker.everyoneAgain();
            report();
        });
    }

    void forget() throws IOException {
        storage.deleteToken();
        connect();
    }

    /** {@code /link} and {@code /unlink}. Returns at once; the answers are sent to the player. */
    public void player(UUID player, String name, String... arguments) {
        players.run(player, name, arguments);
    }

    /** {@code smplink}, for the server console. */
    public List<LinkMessage> console(String... arguments) {
        return ConsoleCommands.run(this, arguments);
    }
}
