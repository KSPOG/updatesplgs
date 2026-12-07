# Account Starter 1.1.1 — consolidated local optimization release

Unofficial update of irkedMATT's Account Starter v1.0.2 (chsami/Microbot-Hub, BSD-2-Clause). Upstream revision: `91225bb92fcff0c578874181eb454404c7d3e735`. Built against the supplied Microbot 2.6.72 client and verified as Java 11 classfiles.

## New in 1.1.1

- Recompiled `AccountStarterConfig` against the same `AccountStarterPlugin.version` constant as the descriptor. The settings description now displays **Version 1.1.1**. Original configuration keys remain unchanged.
- Shared combat loot allowlist: 23 standard/combination/special rune IDs and Energy potion(3) (3010) and Energy potion(4) (3008), in addition to coins, feathers, eligible bones and recovered arrows. Ownership, reachability, inventory capacity, positive quantity and members-item exclusions are retained. The item allowlist does not bypass the F2P restriction.
- Kit banking and equipment use bounded, session-aware pending confirmations. Re-evaluate current inventory quantities before each bank withdrawal, check item mode again before withdrawing, protect retained items and noted-item rules, and avoid re-opening an already-open bank. Equipment and bank confirmation paths use the shared PendingAction class. Native banking and walking calls may still block internally; shop and tutor dialogue confirmation waits remain.
- Batch live combat mode, defensive-autocast mode and weapon category checks; cache static style enum/struct definitions by client/session/category, never cache the player's current combat mode. Avoid duplicating native combat-tab confirmation.
- Non-blocking defensive attack and welcome-screen confirmation. Camera hold checks throttled to at most one per 600 ms of active time. Retain the original three-game-tick login settling guard rather than add another post-login sleep.
- Coalesced event-gated scheduler: one native periodic future, a lightweight 100 ms gate, full cycle at least 300 ms after the preceding cycle completes when relevant events occurred, or a 600 ms fallback interval without changes (plus scheduling jitter). No concurrent action tasks. A quiet interaction without a matching event can wait longer for fallback than in 1.0.8.
- Reuse the native Wilderness route check for identical route contents, session and predicate; revalidate mutated or new routes. Actual player Wilderness safety checks remain active every game tick.
- Filter 13 additional NPC/object/loot query sites in the quest, reward, voucher and food-run activities to the local world view. Two Kit NPC query sites also use this filter. Existing quest-specific confirmation logic remains intact.
- Optional **Overlay > Performance diagnostics** reports aggregate operation counts and mean/max elapsed wall time every 30 seconds when enabled and the loop can report. Covers loop, snapshots, reachability, NPC candidate selection, combat style, kit, route checks and quest/food/reward/voucher activities. Disabled by default. These are elapsed timings including waits, not CPU measurements.

## Retained fixes from 1.0.3–1.0.8

Lamp skill/confirmation handling, focus Varbit verification and retry handling, feather collection, occupied-NPC revalidation and exact interaction confirmation, quicker idle combat release, object-ID tracking, event-invalidated account caches, protected-skill watchdogs, persistent identity, overlay/bank caching, native LiveScene, bounded nearest-three candidate ranking, localized collision map comparisons, directional wall checks, world-view-aware target validation, and pending combat/gathering/loot/focus confirmations.

## Installation

Close Microbot; back up/remove the previous Account Starter JAR. Install `AccountStarter-1.1.1.jar` using your normal sideload process. Restart, enable only one version, and confirm the settings description and plugin descriptor both say 1.1.1. A Hub refresh can replace an unofficial local build.

## Source and build

This ZIP includes all replacement Java sources, localized offline integration source, regression tests and full-source reconstruction instructions. It is not a standalone offline copy of every unchanged upstream source file. Direct GitHub archive retrieval was blocked in the build environment. The original plugin JAR and client JAR are required for an exact reproducible offline build. No new runtime dependency or GitHub modification was made.

With Python 3 and JDK 21:

```powershell
python .\build.py C:\path\to\AccountStarterPlugin.jar C:\path\to\microbot-2.6.72.jar -o .\AccountStarter-1.1.1.jar
```

To reconstruct conventional upstream Java sources from the pinned archive, run:

```powershell
python .\restore_full_source.py
```

Or supply the pinned archive with `--archive C:\path\to\Microbot-Hub-91225bb92fcff0c578874181eb454404c7d3e735.zip`. The reconstruction script includes source-level integrations; its complete Gradle build has not been run in this environment.

## Verification and limitations

See `verification.txt` and `optimization.csv`. The verified artifact contains 129 plugin classfiles, all major version 55, and passes the offline JVM, metadata, loot-rule, cache, route, pending-transaction and prior regression checks. Tests use synthetic data for state transitions; they do not prove live bank/widget interactions or real CPU/FPS/XP rates. Native WebWalker, certain bank helpers, quest and dialogue confirmations still have bounded synchronous waits. Their removal without live testing is not claimed. A real login/session and performance profile are required to establish full in-game correctness and determine whether further optimization is justified. No PR was created.
