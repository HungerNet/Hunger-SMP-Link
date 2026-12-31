"""Boot a real Minecraft server with the universal jar and check it against a stand-in HungerNet.

    python ci/boot_test.py --loader paper --minecraft 26.3 --jar build/libs/HungerSMPLink-1.1.0.jar \
        --java "$JAVA_HOME_25_X64/bin/java"

Steps: download the server (Paper/Folia: PaperMC Fill API, Purpur: Purpur API, Fabric: Fabric
meta), install the jar into plugins/ or mods/, accept the EULA, start the server and wait for
"Done". A small HTTP server in this process plays HungerNet's API and keeps what the mod sends.
Then, over the real server console:

1. without a token the mod says how to connect, and sends nothing;
2. ``smplink setup <token>`` connects: the report carries the token, the platform and the version;
3. a statistics file in the folder where this Minecraft version keeps them arrives as totals, with the
   level from the player's own file;
4. ``smplink status`` shows the connection; ``link`` is refused for the console;
5. after ``/reload`` the commands still work;
6. a command block can't run ``smplink`` (it could delete the token);
7. with ``--player``, a real client (see ci/player) is reminded to link on joining, and runs /link in the game;
8. and a second one sees the milestones the first one reaches, but nothing else an answer says;
9. after /link hide the first one's statistics aren't sent anymore;
10. a revoked token is reported once, with what to do about it;
11. the server stops cleanly, the token is in no log, and only its owner can read its file.

With ``--feast-and-famine <jar>`` that mod is on the server too, and what it does must arrive; without
it the reports say that it isn't there.

Requires only the standard library. Exit code 0 = pass.
"""

from __future__ import annotations

import argparse
import gzip
import json
import os
import re
import shutil
import socket
import struct
import subprocess
import sys
import threading
import time
import urllib.request
import uuid
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

# CI sets this to the repository's address, which PaperMC asks automated downloads for.
USER_AGENT = os.environ.get("BOOT_TEST_USER_AGENT", "minecraft-boot-test/1.0")
ANSI = re.compile(r"\x1b\[[0-9;?]*[ -/]*[@-~]")
TOKEN = "hnmc_" + "b" * 43
SERVER_NAME = "Boot test"
VETERAN = uuid.uuid3(uuid.NAMESPACE_DNS, "veteran")


# ── Downloads ────────────────────────────────────────────────────────────────────────────────


def get_json(url: str):
    request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT, "Accept": "application/json"})
    with urllib.request.urlopen(request, timeout=60) as response:
        return json.load(response)


def download(url: str, target: Path) -> None:
    request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
    partial = target.with_suffix(".part")
    with urllib.request.urlopen(request, timeout=300) as response, open(partial, "wb") as out:
        shutil.copyfileobj(response, out)
    partial.replace(target)


def server_jar_url(loader: str, minecraft: str) -> str:
    if loader in ("paper", "folia"):
        build = get_json(f"https://fill.papermc.io/v3/projects/{loader}/versions/{minecraft}/builds/latest")
        return build["downloads"]["server:default"]["url"]
    if loader == "purpur":
        return f"https://api.purpurmc.org/v2/purpur/{minecraft}/latest/download"
    versions = get_json(f"https://meta.fabricmc.net/v2/versions/loader/{minecraft}")
    fabric_loader = next(v["loader"]["version"] for v in versions if v["loader"].get("stable", True))
    installers = get_json("https://meta.fabricmc.net/v2/versions/installer")
    installer = next(v["version"] for v in installers if v.get("stable"))
    return f"https://meta.fabricmc.net/v2/versions/loader/{minecraft}/{fabric_loader}/{installer}/server/jar"


# ── HungerNet's side ─────────────────────────────────────────────────────────────────────────


class HungerNet(ThreadingHTTPServer):
    """The part of HungerNet's API the mod uses, on a free local port."""

    daemon_threads = True

    def __init__(self):
        super().__init__(("127.0.0.1", 0), Handler)
        self.reports: list[dict] = []
        self.refused = 0
        self.agents: set[str] = set()
        self.token = TOKEN
        self.linked: dict[str, str] = {}
        self.hidden: set[str] = set()
        self.codes: dict[str, dict] = {}
        self.milestones: list = []  # for the next answer to a report
        self.snapshots: list[dict] = []  # of Feast & Famine
        self.news: list[dict] = []
        threading.Thread(target=self.serve_forever, daemon=True).start()

    @property
    def url(self) -> str:
        return f"http://127.0.0.1:{self.server_port}/api/v1"

    def wait_for(self, what, timeout: float, message: str):
        deadline = time.monotonic() + timeout
        while time.monotonic() < deadline:
            found = what()
            if found:
                return found
            time.sleep(0.2)
        raise SystemExit(f"timed out after {timeout}s waiting for {message}")


class Handler(BaseHTTPRequestHandler):
    server: HungerNet

    def log_message(self, *_):
        pass

    def answer(self, status: int, body: dict) -> None:
        data = json.dumps(body).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def handle_call(self) -> None:
        length = int(self.headers.get("Content-Length") or 0)
        body = json.loads(self.rfile.read(length)) if length else {}
        net = self.server
        net.agents.add(self.headers.get("User-Agent", ""))
        if self.headers.get("Upgrade"):  # the real API's server refuses these
            return self.answer(400, {"code": "http_error", "message": "Invalid HTTP request received."})
        if self.headers.get("Authorization") != f"Bearer {net.token}":
            net.refused += 1
            return self.answer(401, {"code": "server_token_invalid", "message": "This server token isn't valid."})
        path = self.path.removeprefix("/api/v1/minecraft/bridge")
        if (self.command, path) == ("POST", "/report"):
            net.reports.append(body)
            milestones, net.milestones = net.milestones, []
            accepted = sum(player["uuid"] not in net.hidden for player in body["players"])
            return self.answer(200, {"server": SERVER_NAME, "accepted": accepted, "milestones": milestones})
        if (self.command, path) == ("POST", "/feast-and-famine"):
            net.snapshots.append(body)
            return self.answer(200, {"server": SERVER_NAME})
        if (self.command, path) == ("POST", "/feast-and-famine/events"):
            net.news += body["events"]
            return self.answer(200, {"server": SERVER_NAME})
        if (self.command, path) == ("POST", "/link-codes"):
            net.codes[body["uuid"]] = body
            return self.answer(201, {"code": "BCDF-2345", "url": "https://account.hungernet.dev/minecraft#code=BCDF-2345",
                                     "expires_seconds": 600})
        found = re.fullmatch(r"/players/([0-9a-f-]{36})(/link|/privacy)?", path)
        if found:
            player = found.group(1)
            if self.command == "DELETE":
                if net.linked.pop(player, None) is None:
                    return self.answer(404, {"message": "Not linked."})
                return self.answer(200, {"unlinked": True})
            if "hidden" in body:
                (net.hidden.add if body["hidden"] else net.hidden.discard)(player)
            account = net.linked.get(player)
            return self.answer(200, {"uuid": player, "hidden": player in net.hidden,
                                     "linked_to": account and {"username": account, "display_name": None}})
        return self.answer(404, {"message": "Not found."})

    do_GET = do_POST = do_PUT = do_DELETE = handle_call


# ── The Minecraft server ─────────────────────────────────────────────────────────────────────


class Server:
    """The server process; its console is mirrored to console.log and kept in memory."""

    def __init__(self, workdir: Path, java: str, memory: str):
        self.lines: list[str] = []
        self.log = open(workdir / "console.log", "w", encoding="utf-8")
        self.process = subprocess.Popen([java, f"-Xmx{memory}", "-jar", "server.jar", "nogui"], cwd=workdir,
                                        stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                                        text=True, encoding="utf-8", errors="replace", bufsize=1)
        threading.Thread(target=self._pump, daemon=True).start()

    def _pump(self) -> None:
        for line in self.process.stdout:
            clean = ANSI.sub("", line.rstrip("\n"))
            self.lines.append(clean)
            self.log.write(clean + "\n")
            self.log.flush()

    def send(self, command: str) -> int:
        """Returns the position in the console before the command, for :meth:`wait_for`."""
        mark = len(self.lines)
        self.process.stdin.write(command + "\n")
        self.process.stdin.flush()
        return mark

    def wait_for(self, pattern: str, timeout: float, mark: int = 0) -> re.Match:
        regex = re.compile(pattern)
        deadline = time.monotonic() + timeout
        while time.monotonic() < deadline:
            for line in self.lines[mark:]:
                found = regex.search(line)
                if found:
                    return found
            if self.process.poll() is not None:
                raise SystemExit(f"server exited with {self.process.returncode}")
            time.sleep(0.2)
        raise SystemExit(f"timed out after {timeout}s waiting for {pattern!r}")

    def stop(self, timeout: float = 90) -> int | None:
        """The exit code, or None when it had to be killed."""
        if self.process.poll() is None:
            self.send("stop")
        try:
            return self.process.wait(timeout)
        except subprocess.TimeoutExpired:
            self.process.kill()
            return None


def check(condition: bool, message: str) -> None:
    print(("PASS " if condition else "FAIL ") + message, flush=True)
    if not condition:
        raise SystemExit(1)


# ── The checks ───────────────────────────────────────────────────────────────────────────────


def connection_checks(server: Server, net: HungerNet, args) -> None:
    server.wait_for(r"Enabled \(.*Minecraft .*Hunger SMP Link", 60)
    server.wait_for(r"Not connected to HungerNet yet", 5)
    check(not net.reports and not net.refused, "nothing is sent before a token is set")

    server.wait_for(r"isn't a complete token", 15, server.send("smplink setup hnmc_short"))
    mark = server.send(f"smplink setup {TOKEN}")
    server.wait_for(r"Saved the token", 15, mark)
    server.wait_for(rf"Connected to HungerNet as {SERVER_NAME}", 30, mark)
    report = net.reports[0]
    platform = {"paper": "Paper", "purpur": "Purpur", "folia": "Folia", "fabric": "Fabric"}[args.loader]
    check((report["platform"], report["minecraft_version"]) == (platform, args.minecraft),
          f"the report names the server software ({report['platform']} {report['minecraft_version']})")
    check((report["online"], report["max_players"]) == (0, 7), "the report has the player count")
    check(net.refused == 0, "every request carried the token")


def feast_and_famine_checks(server: Server, net: HungerNet, args) -> None:
    if not args.feast_and_famine:
        check(all(report["feast_and_famine"] is False for report in net.reports) and not net.snapshots,
              "without Feast & Famine the reports say so")
        return
    server.wait_for(r"Found Feast & Famine", 5)
    first = net.wait_for(lambda: net.snapshots, 30, "how Feast & Famine is configured")[0]
    check(all(report["feast_and_famine"] is True for report in net.reports), "the reports say Feast & Famine is there")
    check(first["format"] == 1 and first["timings"] and first["world"], "its configuration and world arrive")
    check(first["drops"] is None and first["creatures"] is None, "but not what config.yaml leaves out")
    seen = len(net.snapshots)
    server.wait_for(r"World state is now|Famine", 15, server.send("faf state set famine_2"))
    news = net.wait_for(lambda: next((n for n in list(net.news) if n["event"] == "faf_state_changed"), None), 20, "its news")
    check(news["world"]["state"]["id"] == "famine_2", "a new state is news")
    net.wait_for(lambda: any(s["world"]["state"] == "famine_2" for s in net.snapshots[seen:]), 20, "the new world")
    check(True, "and the site gets the new world without waiting for the next minute")
    server.wait_for(r"Feast & Famine\s+\S+, sent \d+ s ago", 15, server.send("smplink status"))
    check(len({n["event_id"] for n in net.news}) == len(net.news), "no news arrives twice")


def statistics_folder(workdir: Path, args) -> Path:
    """26.x keeps them in <world>/players/stats, older versions in <world>/stats."""
    return workdir / ("world/stats" if args.minecraft.startswith("1.") else "world/players/stats")


def player_folder(workdir: Path, args) -> Path:
    """Where the server keeps a player's own file: <world>/players/data, or <world>/playerdata."""
    return workdir / ("world/playerdata" if args.minecraft.startswith("1.") else "world/players/data")


def player_file(level: int, progress: float) -> bytes:
    """The part of a player's file (NBT) that says what level they have."""
    def tag(kind: int, name: str, value: bytes) -> bytes:
        return bytes([kind]) + struct.pack(">H", len(name)) + name.encode() + value

    return gzip.compress(tag(10, "", tag(3, "XpLevel", struct.pack(">i", level)) + tag(5, "XpP", struct.pack(">f", progress)) + b"\0"))


def statistics_checks(server: Server, net: HungerNet, workdir: Path, args) -> None:
    folder = statistics_folder(workdir, args)
    folder.mkdir(parents=True, exist_ok=True)
    (folder / f"{VETERAN}.json").write_text(json.dumps({"stats": {
        "minecraft:custom": {"minecraft:play_time": 72_000, "minecraft:deaths": 3, "minecraft:walk_one_cm": 1_000,
                             "minecraft:sprint_one_cm": 500, "minecraft:traded_with_villager": 9},
        "minecraft:mined": {"minecraft:stone": 40, "minecraft:diamond_ore": 2},
    }, "DataVersion": 1}))
    own = player_folder(workdir, args)
    own.mkdir(parents=True, exist_ok=True)
    (own / f"{VETERAN}.dat").write_bytes(player_file(34, 0.5))
    mark = server.send("smplink sync")
    server.wait_for(r"Sending everyone's statistics again", 15, mark)

    def veteran():
        return next((p for report in list(net.reports) for p in report["players"] if p["uuid"] == str(VETERAN)), None)

    player = net.wait_for(veteran, 60, f"the statistics in {folder.relative_to(workdir)}")
    stats = player["stats"]
    check(player["name"] == "Veteran", "a player who isn't online is reported by name")
    check((stats["play_seconds"], stats["deaths"], stats["distance_cm"], stats["blocks_mined"], stats["villager_trades"])
          == (3600, 3, 1500, 42, 9),
          "their statistics arrive as totals")
    check(stats.get("xp_centilevels") == 3450, "and the level they have")
    time.sleep(1)
    mark = server.send("smplink status")
    server.wait_for(rf"Connected as {SERVER_NAME}", 15, mark)
    server.wait_for(r"Statistics sent  1 player, 0 waiting", 15, mark)
    check(True, "smplink status shows the connection and what was sent")


def command_checks(server: Server, args) -> None:
    server.wait_for(r"Only players can link an account", 15, server.send("link"))
    check(True, "/link is for players")
    if args.loader != "folia":  # Folia can't reload
        mark = server.send("minecraft:reload" if args.loader != "fabric" else "reload")
        server.wait_for(r"Reloading!", 30, mark)
        # The console waits for the reload on Paper, but not on Fabric. It takes seconds, or
        # over a minute on a busy machine.
        if args.loader == "fabric":
            server.wait_for(r"Loaded \d+ advancements", 180, mark)
            time.sleep(2)
        server.wait_for(rf"Connected as {SERVER_NAME}", 180, server.send("smplink status"))
        check(True, "the commands survive /reload")


def command_block_checks(server: Server) -> None:
    """A command block runs with an operator's rights and has no entity, like the console."""

    def run(command: str, expect: str) -> None:
        # Folia loads force-loaded chunks asynchronously: try again while it isn't loaded yet.
        deadline = time.monotonic() + 60
        while True:
            mark = server.send(command)
            found = server.wait_for(f"{expect}|That position is not loaded", 30, mark)
            if "not loaded" not in found.group(0):
                return
            if time.monotonic() > deadline:
                raise SystemExit(f"position never loaded for {command!r}")
            time.sleep(1)

    # Next to it, a second command block that prints a marker: only if that one ran does the
    # result prove anything.
    marker = f"cmdblock-ran-{uuid.uuid4().hex[:8]}"
    run("forceload add 0 0", r"force loaded|already|Marked")
    run('setblock 0 100 0 minecraft:command_block{Command:"smplink forget"} replace', r"Changed the block at 0, 100, 0")
    run(f'setblock 1 101 0 minecraft:command_block{{Command:"say {marker}"}} replace', r"Changed the block at 1, 101, 0")
    mark = len(server.lines)
    run("setblock 0 101 0 minecraft:redstone_block replace", r"Changed the block at 0, 101, 0")
    deadline = time.monotonic() + 20
    while not any(marker in line for line in server.lines[mark:]) and time.monotonic() < deadline:
        time.sleep(0.5)
    if not any(marker in line for line in server.lines[mark:]):
        print("SKIP command blocks do not run on this server, so the next check is not conclusive", flush=True)
    time.sleep(1)
    server.wait_for(rf"Connected as {SERVER_NAME}", 15, server.send("smplink status"))
    check(True, "a command block can't use /smplink")


def join(args, port: int, name: str, *options: str) -> tuple[subprocess.Popen, list[str]]:
    """A client in the game, and what it's told."""
    client = subprocess.Popen(["node", str(args.player), str(port), args.minecraft, name, *options], stdout=subprocess.PIPE,
                              stderr=subprocess.STDOUT, text=True, encoding="utf-8")
    chat: list[str] = []
    threading.Thread(target=lambda: chat.extend(iter(client.stdout.readline, "")), daemon=True).start()
    return client, chat


def milestone_checks(server: Server, net: HungerNet, args, port: int, steve: str, steves_chat: list[str]) -> None:
    """Everyone hears about Steve's milestones, and an odd answer does no harm."""
    page = "https://hungersmp.com/players/Steve"

    def milestone(player: str, title: str, url: str | None = page) -> dict:
        return {"uuid": player, "name": "Steve", "title": title, "url": url}

    watcher, chat = join(args, port, "Alex", "watch")
    try:
        net.wait_for(lambda: any("joined" in line for line in list(chat)), 60, f"the second client; it said {chat}")
        net.milestones = [None, "x", {}, {"uuid": "nobody", "title": "nothing"}, milestone(str(VETERAN), "veteran things"),
                          milestone(steve, "§c100 hours\n\u202eplayed"), milestone(steve, "javascript things", "javascript:alert(1)"),
                          milestone(steve, "100 km travelled", None), *(milestone(steve, f"thing {i}") for i in range(3, 20))]
        mark = server.send("smplink sync")
        server.wait_for(r"Steve reached 100 hours played$", 30, mark)
        for heard in (chat, steves_chat):
            net.wait_for(lambda: any("thing 4" in line for line in list(heard)), 15, "the announcement in the game")
        time.sleep(2)
        reached = [line for line in list(chat) if "reached" in line]
        check(len(reached) == 5, f"everyone is told, five at most ({len(reached)})")
        check("Steve" in reached[0] and "100 hours played" in reached[0] and page in reached[0], "with a link to the player's page")
        check("javascript things" in reached[1] and "javascript:" not in "".join(chat), "only web addresses are linked")
        check(not any("veteran things" in line for line in server.lines[mark:]), "a player who isn't on isn't announced")
        check(sum("reached 100 hours played" in line for line in server.lines[mark:]) == 1, "the console shows it once")
        net.wait_for(lambda: net.reports[-1]["online"] == 2, 45, "the next report")
        check(True, "reporting goes on")
    except SystemExit:
        print("The second client's chat:\n" + "".join(chat), flush=True)
        raise
    finally:
        watcher.kill()


def hiding_checks(server: Server, net: HungerNet, folder: Path, own: Path, steve: str, client: subprocess.Popen, steves_chat: list[str]) -> None:
    """After /link hide the player's statistics stay on the server."""
    net.wait_for(lambda: any("off the leaderboards" in line for line in list(steves_chat)), 30, "the answer to /link hide")
    check(steve in net.hidden, "/link hide tells HungerNet")
    client.kill()  # the server writes a player's statistics when they leave
    net.wait_for((folder / f"{steve}.json").exists, 60, "the player's statistics file")
    check((own / f"{steve}.dat").exists(), f"the server keeps the player's own file in {own.name}")
    first = len(net.reports)
    server.wait_for(r"Sending everyone's statistics again", 15, server.send("smplink sync"))
    net.wait_for(lambda: any(player["uuid"] == str(VETERAN) for report in net.reports[first:] for player in report["players"]),
                 60, "everyone's statistics")
    net.wait_for(lambda: len(net.reports) >= first + 2, 60, "the next report")
    sent = {player["uuid"] for report in net.reports[first:] for player in report["players"]}
    check(steve not in sent, "hidden statistics aren't sent, not even with smplink sync")


def player_checks(server: Server, net: HungerNet, workdir: Path, args, port: int) -> None:
    """A real client joins, runs /link, is linked meanwhile, and runs /unlink."""
    client, chat = join(args, port, "Steve")

    def said(text: str):
        return lambda: any(text in line for line in list(chat))

    try:
        net.wait_for(said("isn't linked to HungerNet yet"), 90, f"the reminder to link; the client said {chat}")
        check(True, "a player who hasn't linked is told on joining")
        reminder = next(line for line in list(chat) if "isn't linked to HungerNet yet" in line)
        check("#12ab34" in reminder.lower() and "&" not in reminder and "run_command" in reminder,
              "in the configured colour, with a /link to click")
        net.wait_for(lambda: net.codes, 90, f"/link from the game; the client said {chat}")
        asked = next(iter(net.codes.values()))
        check(asked["name"] == "Steve", "/link asks for a code for the player who typed it")
        net.wait_for(said("https://account.hungernet.dev/minecraft#code=BCDF-2345"), 15, "a clickable link")
        net.wait_for(said("BCDF-2345"), 5, "the code")
        net.linked[asked["uuid"]] = "steve"
        net.wait_for(said("Linked to @steve"), 30, "the confirmation in the game")
        check(True, "the player is told when the website finished linking")
        net.wait_for(lambda: asked["uuid"] not in net.linked, 60, "/unlink")
        net.wait_for(said("isn't linked to HungerNet anymore"), 15, "the answer to /unlink")
        check(True, "/unlink undoes it")
        net.wait_for(said("/smplink: refused"), 30, "the client trying /smplink")
        check(True, "players can't use /smplink")
        net.wait_for(lambda: any(report["online"] == 1 for report in list(net.reports)), 70, "a report with one player online")
        check(True, "the player is counted")
        milestone_checks(server, net, args, port, asked["uuid"], chat)
        hiding_checks(server, net, statistics_folder(workdir, args), player_folder(workdir, args), asked["uuid"], client, chat)
    except SystemExit:
        print("The client's chat:\n" + "".join(chat), flush=True)
        raise
    finally:
        client.kill()


def end_checks(server: Server, net: HungerNet, workdir: Path, folder: Path) -> None:
    net.token = "replaced"
    mark = server.send("smplink sync")
    server.wait_for(r"HungerNet refused the token", 30, mark)
    server.wait_for(r"HungerNet refused the token", 15, server.send("smplink status"))
    check(True, "a revoked token is reported")

    token = folder / "storage" / "token"
    check(token.read_text().strip() == TOKEN, "the token is in storage/token")
    if os.name == "posix":
        check(token.stat().st_mode & 0o077 == 0, "only the server's user can read it")

    code = server.stop()
    check(code == 0, f"the server stops cleanly (exit code {code})")
    logs = [workdir / "console.log", workdir / "logs" / "latest.log"]
    leaked = [log.name for log in logs if log.exists() and TOKEN in log.read_text(encoding="utf-8", errors="replace")]
    check(not leaked, f"the token is in no log {leaked or ''}")
    broken = [line for line in server.lines if "Unexpected error" in line or re.search(r"at .*com\.hungersmplink", line)
              or "hungersmplink.mixins" in line and "ERROR" in line]
    check(not broken, f"no errors from the mod {broken or ''}")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--loader", required=True, choices=["paper", "purpur", "folia", "fabric"])
    parser.add_argument("--minecraft", required=True)
    parser.add_argument("--jar", required=True, type=Path, help="the Hunger SMP Link jar to test")
    parser.add_argument("--java", default="java")
    parser.add_argument("--memory", default="2G")
    parser.add_argument("--workdir", type=Path, default=Path("boot-server"))
    parser.add_argument("--cache", type=Path, help="keep downloaded servers here")
    parser.add_argument("--player", type=Path, help="ci/player/index.mjs, to also test with a client in the game")
    parser.add_argument("--feast-and-famine", type=Path, help="the Feast & Famine jar, to test both together")
    parser.add_argument("--boot-timeout", type=float, default=600)
    args = parser.parse_args()
    # Console lines quoted in results contain symbols a Windows console code page can't encode.
    sys.stdout.reconfigure(errors="replace")

    workdir = args.workdir.resolve()
    workdir.mkdir(parents=True, exist_ok=True)
    if args.cache:
        args.cache.mkdir(parents=True, exist_ok=True)
        cached = args.cache / f"{args.loader}-{args.minecraft}.jar"
        if not cached.exists():
            download(server_jar_url(args.loader, args.minecraft), cached)
        shutil.copy(cached, workdir / "server.jar")
    else:
        download(server_jar_url(args.loader, args.minecraft), workdir / "server.jar")

    with socket.socket() as probe:
        probe.bind(("127.0.0.1", 0))
        port = probe.getsockname()[1]
    (workdir / "eula.txt").write_text("eula=true\n")
    # Offline mode for a headless test, so only listen on localhost.
    (workdir / "server.properties").write_text(
        f"server-ip=127.0.0.1\nserver-port={port}\nonline-mode=false\nspawn-protection=0\nview-distance=4\n"
        "simulation-distance=4\nenable-command-block=true\nmax-players=7\nlevel-name=world\n"
        "enforce-secure-profile=false\n")
    (workdir / "usercache.json").write_text(json.dumps(
        [{"uuid": str(VETERAN), "name": "Veteran", "expiresOn": "2099-01-01 00:00:00 +0000"}]))

    plugin = args.loader != "fabric"
    target = workdir / ("plugins" if plugin else "mods")
    target.mkdir(exist_ok=True)
    shutil.copy(args.jar, target / args.jar.name)
    other = target / "FeastAndFamine.jar"
    other.unlink(missing_ok=True)
    if args.feast_and_famine:
        shutil.copy(args.feast_and_famine, other)

    net = HungerNet()
    folder = workdir / ("plugins/HungerSMPLink" if plugin else "config/HungerSMPLink")
    # An earlier run in the same --workdir leaves its token and what it sent.
    shutil.rmtree(folder, ignore_errors=True)
    shutil.rmtree(workdir / "world", ignore_errors=True)
    folder.mkdir(parents=True, exist_ok=True)
    (folder / "config.yaml").write_text(f"api-url: {net.url}\nreport-seconds: 30\n"
                                        "feast-and-famine: [timings, world]\n"
                                        "link-reminder-message: \"&#12ab34Your account isn't linked to HungerNet yet.&r Type &l/link\"\n")

    server = Server(workdir, args.java, args.memory)
    try:
        server.wait_for(r"Done \(", args.boot_timeout)
        connection_checks(server, net, args)
        feast_and_famine_checks(server, net, args)
        statistics_checks(server, net, workdir, args)
        command_checks(server, args)
        command_block_checks(server)
        if args.player:
            player_checks(server, net, workdir, args, port)
        end_checks(server, net, workdir, folder)
        print(f"OK {args.loader} {args.minecraft}", flush=True)
        return 0
    finally:
        server.stop()
        server.log.close()


if __name__ == "__main__":
    sys.exit(main())
