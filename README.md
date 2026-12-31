# Hunger SMP Link

Connects the Hunger SMP Minecraft server to [HungerNet](https://hungernet.dev):

* **Account linking.** A player types `/link`, clicks the message, and their Minecraft account
  belongs to their HungerNet account.
* **Link reminders.** Players who haven't linked are told how when they join, and again every
  30 minutes. The message and the interval are yours to choose.
* **Leaderboards and player pages** on [hungersmp.com](https://hungersmp.com/leaderboards), from
  the statistics Minecraft already keeps and the level each player has. Players can take theirs down with `/link hide`.
* **Milestones.** When a player reaches one, such as 100 hours played or 1,000 mob kills,
  everyone on the server sees it in the chat, with a link to their page.
* **Feast & Famine.** If the server runs the [mod](https://github.com/HungerNet/Feast-and-Famine),
  hungersmp.com shows how it is set up and how the world is right now, and the Discord bot has its
  news. There is nothing to set up.
* **The live player count** and its history on [hungersmp.com/players](https://hungersmp.com/players).

It's a server-side **Paper / Purpur / Folia** plugin and **Fabric** mod in one jar. Players
install nothing.

## Supported platforms

| Minecraft | Paper / Purpur | Folia | Fabric (Loader ≥ 0.19.2, no Fabric API needed) | Java |
|---|---|---|---|---|
| 1.21.11 | ✅ | ✅ | ✅ | 21+ |
| 26.1.2 | ✅ | ✅ | ✅ | 25+ |
| 26.2 | ✅ | ✅ (Folia beta) | ✅ | 25+ |
| 26.3 | ✅ | ✅ (Folia alpha) | ✅ | 25+ |
| 26.4, 26.4.1 | ✅ | ⏳ | ✅ | 25+ |

**One jar for everything**: the same `HungerSMPLink-<version>.jar` goes into `plugins/` on
Paper, Purpur and Folia, and into `mods/` on Fabric. Every cell is boot-tested in CI on a real
server with that one jar (see [BUILDING.md](BUILDING.md#ci)); ⏳ = Folia has not published that
version yet.

## Setting it up

1. Download the jar from the [releases](https://github.com/HungerNet/Hunger-SMP-Link/releases),
   put it into `plugins/` or `mods/`, and start the server.
2. On [admin.hungernet.dev](https://admin.hungernet.dev/minecraft), open **Minecraft** and create a
   token for the server. It is shown once.
3. Run the command it gives you in the **server console**:

   ```text
   > smplink setup hnmc_…
   Hunger SMP Link » Set up
     ✔ Saved the token
     • Connecting; the result is in the log in a moment, or run smplink status
   [HungerSMPLink] Connected to HungerNet as Hunger SMP
   ```

The first report after that includes everyone who ever played there, so the leaderboards start
complete.

## Commands

For players (permission `hungersmplink.link` on Paper, everyone by default):

| Command | Does |
|---|---|
| `/link` | Shows a link and a code that work for ten minutes. When already linked, shows to whom |
| `/link status` | Shows the linked account, and whether the statistics are public |
| `/link hide` | Deletes the player's statistics from the website and stops sending them. Hiding them on the website does the same, from the next report on |
| `/link show` | Sends them again |
| `/unlink` | Undoes the link |

For the **server console** (also RCON; never players or command blocks):

| Command | Does |
|---|---|
| `smplink status` | What it's connected to, and what was sent |
| `smplink setup <token>` | Connects with a token from the admin app |
| `smplink sync` | Sends everyone's statistics again |
| `smplink reload` | Reads `config.yaml` again |
| `smplink forget` | Deletes the token from this server |

## Configuration

`plugins/HungerSMPLink/config.yaml` or `config/HungerSMPLink/config.yaml`, explained in the file:

```yaml
api-url: https://api.hungernet.dev/api/v1
report-seconds: 60         # 30 to 120
statistics: true           # false: only the player count; linking works either way
announce-milestones: true  # tell everyone in the chat when a player reaches one
# what players who haven't linked are told when they join; "" turns it off.
# takes colour codes: &a, &l, &#ff8800, ... Web addresses and /link can be clicked
link-reminder-message: "Your Minecraft account isn't linked to HungerNet yet. Type /link to link it."
link-reminder-minutes: 30  # and how often again while they're on; 0: only when they join
# what hungersmp.com shows of Feast & Famine, if it's on this server; []: nothing, and no news for the bot
feast-and-famine: [timings, drops, creatures, world]
debug: false               # logs every request, never the token
```

## What it sends, and what it doesn't

The server only makes requests; nothing listens, so no port has to be opened. The only thing an
answer can do unasked is announce milestones: at most five lines of plain text per report, about
players who are on. Players who hid their statistics aren't announced, nor are those a vanish plugin
hides on Paper, Purpur or Folia. If a player left before that, it's announced when they're back.

| When | What |
|---|---|
| Every minute | How many players are online, the player limit, the server software and versions |
| With it, for players whose numbers changed | Name, UUID, when they first and last played, and totals from Minecraft's own statistics: time played, deaths, kills, distance, blocks mined, villager trades, jumps, damage dealt, items crafted, and the most mined blocks and killed mobs. Also the experience level they have |
| On `/link`, `/link hide`, `/unlink` | The player's name and UUID |
| When a player joins, and every `link-reminder-minutes` while they're on | The player's UUID, to ask whether they're linked. Not with reminders turned off |
| When a report wasn't accepted for everyone, and every 5 minutes for hidden players | The player's UUID, to ask whether their statistics are hidden |
| With Feast & Famine (1.0-dev.15 or newer) on the server: when it changes, and every minute | How the mod is configured and the state of its world, as far as `feast-and-famine` allows. Never what comes next |
| When something happens in it | Its news, such as a new state or a defeated Scourge, with the names of the players who took part |

It never sends chat, positions, inventories or IP addresses. For someone who last played so long
ago that the server forgot their name, it asks Mojang.

The token is as good as the server's word for who a player is, so treat it like a password. It's
kept in `storage/token` (readable by the server's user only) and never written to the log. If it
leaks, press **New token** in the admin app: the old one stops working at once.

## Building

See [BUILDING.md](BUILDING.md). Changes: [CHANGELOG.md](CHANGELOG.md). The API it talks to is
described in HungerNet's platform documentation (`docs/minecraft.md`).

License: [GPL-3.0](LICENSE).
