# Building and validating Hunger SMP Link

Hunger SMP Link ships **one jar** for Paper, Purpur, Folia and Fabric on every supported
Minecraft version (1.21.11, 26.1.2, 26.2, 26.3, 26.4, 26.4.1). It is built the same way as
[HungerBridge](https://github.com/HungerNet/HungerBridge).

## Layout

```
common/                 everything that isn't loader-specific, + tests
  LinkService           the reporting loop, connecting, trouble and recovery
  PlayerCommands        /link and /unlink      ConsoleCommands   smplink
  FeastAndFamine        what that mod is doing, if it's on the server, for the site and the Discord bot
  LinkReminders         tells players who haven't linked, on joining and while they're on
  api/                  ApiClient: HungerNet's /minecraft/bridge   Milestone: what an answer may put in the chat
  stats/                StatisticsTracker: reads the world's stats folder, notices changes
  message/              LinkMessage: the output model each loader renders   FormattedText: & codes in the config
  Platform              what a loader provides (players, folders, scheduling, sending messages)
paper/                  Paper/Purpur/Folia plugin + plugin.yml
fabric/
  fabric.mod.json       root Fabric mod "hungersmplink" (no code; nests the runtimes below)
  src/main/java         Fabric code shared by every runtime
  variant.gradle        shared build setup of a runtime
  mc1_21/               runtime for Minecraft 1.21.11 (obfuscated; remapped to intermediary)
  mc26/                 runtime for Minecraft 26.1.2 - 26.4.x (Mojang names)
autogen/HungerSMPLink/  config template bundled into the jar; copied only when missing
ci/                     boot_test.py (real servers), player/ (a client for it)
```

## How one jar serves every loader and version

```
HungerSMPLink-<version>.jar
├── com/hungersmplink/common/**, SnakeYAML             shared core
├── com/hungersmplink/paper/**, plugin.yml             Paper / Purpur / Folia
├── fabric.mod.json, icon.png                          Fabric container mod "hungersmplink"
└── META-INF/jars/
    ├── hungersmplink-mc1_21.jar   Fabric runtime for minecraft ~1.21.11
    └── hungersmplink-mc26.jar     Fabric runtime for minecraft >=26.1.2 <26.5
```

* **Paper family**: reads `plugin.yml` and loads the top-level classes. The plugin is compiled
  against the **oldest** supported Paper API; newer Paper stays binary compatible with it, not
  the reverse.
* **Fabric**: the root mod nests one jar per Minecraft *era* (a range whose compiled code is
  identical), and Fabric Loader loads the one whose `minecraft` dependency matches. The root mod
  requires `hungersmplink_runtime`, which every runtime provides, so an unsupported Minecraft
  version fails at startup with Loader's own message instead of loading silently.
* The root `fabric.mod.json`'s `jars` list and `minecraft` ranges are generated from the runtimes
  at build time (`build.gradle`, task `universalJar`).

All bytecode is Java 21, so the jar loads on Java 21 (Minecraft 1.21.11) and Java 25 (26.x).

## Requirements

* JDK 25 to run Gradle (wrapper 9.9.0) and to compile `fabric:mc26`; JDK 21 for everything else.
  Gradle must find both (standard locations, or
  `-Dorg.gradle.java.installations.paths=<jdk21>,<jdk25>`).
* About 3 GB of Gradle heap (set in `gradle.properties`).
* On Windows, keep the checkout out of OneDrive if it locks `build/` files.

## Building

```bash
./gradlew build                            # tests + build/libs/HungerSMPLink-<version>.jar + target.json
./gradlew universalJar                     # just the jar
./gradlew :common:test -Plink.commonOnly   # unit tests, without downloading Minecraft
```

The version comes from `version.yaml`.

## CI

`.github/workflows/build-and-release.yml`:

| Job | What it runs |
|---|---|
| `test` | `./gradlew :common:test -Plink.commonOnly` |
| `build` | `./gradlew build`; uploads the universal jar with `target.json` |
| `boot` | the **same jar** on Paper, Purpur, Folia and Fabric for every supported Minecraft version, with `ci/boot_test.py`. Folia 26.4.x is skipped until Folia publishes it. All but Purpur also have Feast & Famine (`--feast-and-famine <jar>`) |
| `publish` | on push to `main` with `run: true` in `version.yaml`: a GitHub release with the jar. A version that's already released is skipped |

To release: set `version`, `description` and `run: true` in `version.yaml`, add the version to
`CHANGELOG.md`, and merge to `main`.

## Runtime validation

`ci/boot_test.py` is the acceptance test for a server. It needs only Python and runs locally too:

```bash
python ci/boot_test.py --loader fabric --minecraft 26.3 \
    --jar build/libs/HungerSMPLink-<version>.jar --java /path/to/jdk25/bin/java
```

It downloads the real server, plays HungerNet's API itself, and checks over the console what the
mod sends and says: connecting, statistics, `/reload`, command blocks, a revoked token, a clean
stop, and that the token is in no log. The steps are listed at the top of the file.

With a client that joins and runs `/link`, `/unlink` and (refused) `/smplink`, and a second one that
sees the first one's milestones announced, on the versions its library knows (1.21.11 and 26.1.2):

```bash
npm ci --prefix ci/player
python ci/boot_test.py … --player ci/player/index.mjs
```

To try it against the real API on your machine, start the platform's backend, set
`api-url: http://localhost:8000/api/v1` and connect with a token from your local admin app.

## Adding a Minecraft version

1. Add it to `hungersmplink.minecraftVersions` (`gradle.properties`) and to the `boot` matrix in
   the workflow.
2. **Paper**: nothing, as long as the Paper API keeps binary compatibility (the boot job checks).
3. **Fabric**, same era: widen the runtime's `minecraft` range in
   `fabric/<runtime>/src/main/resources/fabric.mod.json`. If a mixin target only exists from (or
   until) the new version, gate it in `MinecraftVersionMixinPlugin`.
4. **Fabric**, new era (compiled code differs): copy `fabric/mc26` to `fabric/<new>` with its own
   Minecraft version, `FabricCompat` and a `minecraft` range that doesn't overlap, and add
   `include("fabric:<new>")` in `settings.gradle.kts`. The root jar nests it automatically.
5. The boot test checks the statistics folder of each version; if Minecraft moves it again, see
   `PaperPlatform` and `FabricPlatform`.
6. Build and run the boot matrix; mixin failures only show up at runtime.
