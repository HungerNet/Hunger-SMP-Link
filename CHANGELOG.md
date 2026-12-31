# Changelog

## 1.5.0

* Feast & Famine: if the mod (1.0-dev.15 or newer) is on the same server, Hunger SMP Link sends how it
  is set up and how its world is to hungersmp.com, and its news to the Discord bot. Until now the mod
  needed a link and webhooks of its own; `smplink setup` is now enough for everything. Also `smplink
  status` shows it.
* `feast-and-famine` in `config.yaml` says what the site shows. A choice made in the mod's `link.yaml`
  is taken over; otherwise everything is shown, and a config file from an earlier version needs no change.
* If HungerNet can't be reached, the mod's news waits for up to an hour.

## 1.4.0

* Link reminders: players who haven't linked a HungerNet account are told how when they join, and
  again every 30 minutes while they're on. `link-reminder-message` and `link-reminder-minutes` in
  `config.yaml` change the text and the interval; an empty message turns reminders off. The
  message takes colour codes such as `&a`, `&l` and `&#ff8800`, and `/link` and web addresses in it
  can be clicked. Reminders are on after the update: a config file from an earlier version works
  without the two lines, and can have them added.

## 1.3.0

* Current XP: the mod sends the level each player has right now, with the progress to the next one,
  for the new leaderboard on hungersmp.com. It's read from the player's own file, because
  Minecraft's statistics don't have it; nothing else in that file is used. After the update everyone
  is sent once more, so nobody has to join first.

## 1.2.0

* Villager trades: the mod sends how often a player traded with villagers, for the new leaderboard
  on hungersmp.com. After the update it sends everyone once more, so nobody has to join first.

## 1.1.1

* `/link hide` really stops the mod from sending the player's statistics. Until now HungerNet
  received them and threw them away. Players who hid them on the website aren't sent either.
* Once a player who hid their statistics shows them again on the website, they come back within
  minutes instead of when the player is next on, if they had played while hidden.
* `/link show` isn't lost anymore when a report is on its way at that moment.
* A milestone that shows only when a player leaves is announced when they're back.
* Slow name lookups at Mojang don't hold up the player count anymore.
* A `max-players` above 1,000,000 doesn't make HungerNet refuse the report anymore.

## 1.1.0

* Milestones: everyone on the server sees it in the chat when a player reaches one, such as 100
  hours played or 1,000 mob kills, with a link to the player's page. Not for players who hid
  their statistics, or are vanished on Paper, Purpur or Folia. `announce-milestones: false` in
  `config.yaml` turns it off; a config file from 1.0.0 needs no change.

## 1.0.0

The first release.

* `/link` and `/unlink`: connect a Minecraft account to a HungerNet account, with a clickable
  message or a code. The game says when it's done.
* Leaderboards and player pages on hungersmp.com, from Minecraft's own statistics.
  `/link hide` and `/link show` decide whether a player is on them.
* The live player count for hungersmp.com and its history.
* One jar for Paper, Purpur, Folia and Fabric on Minecraft 1.21.11, 26.1.2, 26.2, 26.3, 26.4 and
  26.4.1.
