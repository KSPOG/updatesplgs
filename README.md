# Account Starter 1.1.8 — Full-stack Magic rune restocking

Unofficial update of irkedMATT's Account Starter v1.0.2 (chsami/Microbot-Hub, BSD-2-Clause). Upstream revision: `91225bb92fcff0c578874181eb454404c7d3e735`. Built against the supplied Microbot 2.6.72 client and verified as Java 11 classfiles.

## New in 1.1.8

- Withdraw the entire bank stack for each required rune using the native `Rs2Bank.withdrawAll(int)` path and existing confirmed, item-mode transactions. This includes required runes already held above their estimated training quantities.
- Continue training with one or more complete casts remaining. A rune-supply bank visit starts at zero usable casts if the bank can supply the spell (or has not yet been read). Food, inventory capacity and safety can still independently require banking.
- Preserve the successfully selected F2P strike spell for the active combat activity and pass it to the bank kit. Exclude runes supplied by its equipped elemental staff; preserve that staff during supported active-spell restocking. If the required stock is unavailable, fall back to the existing planner/acquisition logic.
- Use per-cast quantities rather than a ten-cast minimum for the rune planner. Noted runes cannot be cast directly. No new configuration toggle or dependency.
- Verified nine compiled low-stock supply cases (1–9 remaining casts), zero-cast bank and depleted-bank fallback, staff discounts, stack selection, note handling and prior regression tests. Live bank clicks and game behavior are not tested.

## Retained from 1.1.7

- Recover player-owned arrows before starting another fight whenever **Pick up arrows** is enabled. Recognizes standard bronze through rune arrows and training arrows; the existing F2P item restrictions still apply. Uses the current setting, with the original activity setting as fallback when no config manager is available.
- Recover owned bones and big bones whenever **Bury bones** is enabled and Prayer XP is permitted by the active choices. Retains protected-skill guards and existing bone-burying behavior.
- Use the active world-view ground-item cache and shared LiveScene reachability. Recovery searches up to 15 tiles from the player, independently of the most recent kill and ordinary loot's six-attempt limit. Arrows take priority over bones. Skip unreachable, non-owned, members-only and inventory-incompatible items.
- Validate live object identity, current ownership, available inventory space and reachability immediately before attempting pickup. Confirm inventory quantity increases through the shared non-blocking PendingAction deadline.
- Permit at most two failed attempts per unchanged native ground-item stack. Quantity changes and distinct ground-item identities at the same tile remain eligible. Reset on session changes, and use event revisions to avoid repeating an identical empty scan within a game tick.
- Cancel pending recovery when the session or relevant settings invalidate it, or combat takes priority. Do not start recovery while engaged, moving, animating, in dialogue or under attack. Ordinary coins/runes/feathers/potions retain their original loot path; its active window is extended during recovery so priority recovery does not consume it.
- No new configuration toggle or runtime dependency. Updated version descriptor, config description and startup log to 1.1.7.
- Offline eligibility/identity/retry and JVM verification passed. Live pickup behavior, actual ownership visibility and throughput are not yet tested. The 15-tile radius and two-failure cap are deliberate limits; items beyond the radius, unreachable, public, expired or uncollectable are not guaranteed to be recovered.

## Retained 1.1.6 warrior preparation and lamp fixes

- Before the Warrior route (MBA progress 22/24), when idle, disable the native RuneLite Spellbook plugin and confirm that it is no longer active or enabled. This changes the plugin's enabled setting and does not restore it afterward.
- Inspect equipment using `ItemManager.getItemStats` on the client thread. Remove non-weapon, non-ammunition equipment with a negative Magic attack bonus; preserve zero or positive bonuses. Check free inventory slots and confirm removal. If stats or removal cannot be verified, defer/fail through the existing quest recovery path rather than travel unprepared. Existing staff/rune selection and autocast handling remain in the quest combat path.
- Antique lamps: detect the group 240 XP reward interface from its root/confirm/skill components. Select the configured skill by the current `InterfaceID.Xpreward` component (including the post-Sailing layout), not by icon text or obsolete child indexes. Separate selection from confirmation; never confirm a different named skill in a text confirmation dialogue. Keep the existing protected-skill guard.
- Do not rub while a reward interface or dialogue is present. Limit Rub to two attempts per lamp activity, with a 3.5-second opening grace and a 30-second pause-aware deadline. After confirmation, wait for both the lamp count to decrease and the selected skill to gain at least the expected XP (500 for quest lamps, 150 for Gatherer lamps) before processing another lamp. Park unsuccessful attempts and log the state.
- Offline checks cover all ten supported reward component IDs, the synthetic rub gate and XP/inventory evidence; actual reward widget behavior and pre-travel equipment changes still require in-game testing.

## Retained verification and startup hotfixes (1.1.4–1.1.5)

- During the Ranger stage, enforce the actual Stab combat option, preserve protected-skill checks, and retain the compatible weapon recovery logic.

- Correct the invalid `invokeinterface` instruction used for static `List.of` in `MudfootActivity.weapon`.
- Read the standalone quest progress varbit, not packed MBA_PRIMARY; confirmed by upstream Quest Helper `QuestVarbits.java`.
- Verify every plugin class from the final JAR with `-Xverify:all` and reflection over declared constructors, methods and fields.
- Reproduce the old JAR failure with the same linkage test and confirm the corrected JAR passes.

- Restore the original 300 ms fixed-delay scheduler (no revision gate). All cache/event invalidation, LiveScene, pending interactions, banking, and quest-stage fixes remain.
- Reset the startup tick baseline if the client tick counter goes backwards; retain the three-tick safety gate.
- Log the last startup checkpoint, distinguish pause-all, human input, native readiness, login, break handling, account identity, camera/welcome, snapshot, planning and execution. Report the first observed MBA progress value from each session snapshot.
- Log full stack traces for loop exceptions. Log and propagate an unchecked worker error (do not blindly resume unsafe actions). GameTick checks for prolonged lack of worker progress without dispatching actions.
- The reported live freeze has not been reproduced; this is a targeted recovery and diagnostic hotfix, not a confirmed live resolution. If startup still stalls, share the worker-state or no-progress line and any error stack trace.

## Retained v1.1.2 quest changes

- Fix the reported loop at the RANGER stage of Mudfoot's Big Adventure. The quest now reconciles the saved activity with the live `VarbitID.MBA` (16779) before taking action. Value 8 requires Captain Harlan's quest conversation, even with a weapon equipped. The `WEAPON` stage no longer advances solely because of equipment.
- Use published quest progress values 0–30 (even values) and the follower NPC ID encoded in the upper 16 bits of `FOLLOWER_NPC` to recover missing Mudfoot and route post-fight conversations. Preserve the previous outlaw's nearby loot during post-fight recovery. Unknown progress readings defer execution rather than invent a stage. Existing completion detection still uses RuneLite `QuestState.FINISHED`.
- Continue an open quest conversation instead of starting another click sequence. Log observed MBA progress transitions and follower state to help diagnose live progression.
- Quest progress and follower requirements cross-checked against the [Quest Helper Mudfoot implementation](https://github.com/Zoinkwiz/quest-helper/blob/master/src/main/java/com/questhelper/helpers/quests/mudfootsbigadventure/MudfootsBigAdventure.java) and `VarplayerRequirement`, plus the supplied client constants. Live quest completion has not been tested; the source reconstruction script has not undergone a full Gradle build.

## Retained from 1.1.0–1.1.1

- Recompiled `AccountStarterConfig` against the same `AccountStarterPlugin.version` constant as the descriptor. The settings description now displays **Version 1.1.8**. Original configuration keys remain unchanged.
- Shared combat loot allowlist: 23 standard/combination/special rune IDs and Energy potion(3) (3010) and Energy potion(4) (3008), in addition to coins, feathers, eligible bones and recovered arrows. Ownership, reachability, inventory capacity, positive quantity and members-item exclusions are retained. The item allowlist does not bypass the F2P restriction.
- Kit banking and equipment use bounded, session-aware pending confirmations. Re-evaluate current inventory quantities before each bank withdrawal, check item mode again before withdrawing, protect retained items and noted-item rules, and avoid re-opening an already-open bank. Equipment and bank confirmation paths use the shared PendingAction class. Native banking and walking calls may still block internally; shop and tutor dialogue confirmation waits remain.
- Batch live combat mode, defensive-autocast mode and weapon category checks; cache static style enum/struct definitions by client/session/category, never cache the player's current combat mode. Avoid duplicating native combat-tab confirmation.
- Non-blocking defensive attack and welcome-screen confirmation. Camera hold checks throttled to at most one per 600 ms of active time. Retain the original three-game-tick login settling guard rather than add another post-login sleep.
- Single native fixed-delay scheduler; the v1.1.0 event gate was reverted in v1.1.3. No concurrent action tasks.
- Reuse the native Wilderness route check for identical route contents, session and predicate; revalidate mutated or new routes. Actual player Wilderness safety checks remain active every game tick.
- Filter 13 additional NPC/object/loot query sites in the quest, reward, voucher and food-run activities to the local world view. Two Kit NPC query sites also use this filter. Quest-specific confirmation logic is retained except for the targeted Mudfoot progression changes above.
- Optional **Overlay > Performance diagnostics** reports aggregate operation counts and mean/max elapsed wall time every 30 seconds when enabled and the loop can report. Covers loop, snapshots, reachability, NPC candidate selection, combat style, kit, route checks and quest/food/reward/voucher activities. Disabled by default. These are elapsed timings including waits, not CPU measurements.

## Retained fixes from 1.0.3–1.0.8

Lamp skill/confirmation handling, focus Varbit verification and retry handling, feather collection, occupied-NPC revalidation and exact interaction confirmation, quicker idle combat release, object-ID tracking, event-invalidated account caches, protected-skill watchdogs, persistent identity, overlay/bank caching, native LiveScene, bounded nearest-three candidate ranking, localized collision map comparisons, directional wall checks, world-view-aware target validation, and pending combat/gathering/loot/focus confirmations.

## Installation

Close Microbot; back up/remove the previous Account Starter JAR. Install `AccountStarter-1.1.8.jar` using your normal sideload process. Restart, enable only one version, and confirm the settings description and plugin descriptor both say 1.1.8. A Hub refresh can replace an unofficial local build.

## Source and build

This ZIP includes all replacement Java sources, localized offline integration source, regression tests and full-source reconstruction instructions. It is not a standalone offline copy of every unchanged upstream source file. Direct GitHub archive retrieval was blocked in the build environment. The original plugin JAR and client JAR are required for an exact reproducible offline build. No new runtime dependency or GitHub modification was made.

With Python 3 and JDK 21:

```powershell
python .\build.py C:\path\to\AccountStarterPlugin.jar C:\path\to\microbot-2.6.72.jar -o .\AccountStarter-1.1.8.jar
```

To reconstruct conventional upstream Java sources from the pinned archive, run:

```powershell
python .\restore_full_source.py
```

Or supply the pinned archive with `--archive C:\path\to\Microbot-Hub-91225bb92fcff0c578874181eb454404c7d3e735.zip`. The reconstruction script includes source-level integrations; its complete Gradle build has not been run in this environment.

## Verification and limitations

See `verification.txt` and `optimization.csv`. The verified artifact contains 133 plugin classfiles, all major version 55, and passes the offline JVM, metadata, loot-rule, cache, route, pending-transaction and prior regression checks. Tests use synthetic data for state transitions; they do not prove live bank/widget interactions or real CPU/FPS/XP rates. Native WebWalker, certain bank helpers, quest and dialogue confirmations still have bounded synchronous waits. Their removal without live testing is not claimed. A real login/session and performance profile are required to establish full in-game correctness and determine whether further optimization is justified. No PR was created.

The scheduler idle-cycle reduction from v1.1.0 is intentionally rolled back in v1.1.7. Reconstructed full upstream source requires the pinned archive; the supplied offline build script is the verified build path.
