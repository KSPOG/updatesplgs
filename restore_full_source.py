#!/usr/bin/env python3
"""Reconstruct the full modified upstream Java tree from the pinned Microbot-Hub revision."""
import argparse
import pathlib
import shutil
import tempfile
import urllib.request
import zipfile

ROOT = pathlib.Path(__file__).resolve().parent
REVISION = '91225bb92fcff0c578874181eb454404c7d3e735'
PACKAGE = pathlib.Path('src/main/java/net/runelite/client/plugins/microbot/accountstarter')
URL = f'https://codeload.github.com/chsami/Microbot-Hub/zip/{REVISION}'

def replace(text, old, new, count=1):
    actual = text.count(old)
    if actual != count:
        raise ValueError(f'Expected {count} match(es), found {actual}: {old[:120]!r}')
    return text.replace(old, new)

def modify(path, changes):
    text = path.read_text(encoding='utf-8')
    for old, new, *count in changes:
        text = replace(text, old, new, *count)
    path.write_text(text, encoding='utf-8')

def patch(root):
    p = root / PACKAGE
    imp = 'import net.runelite.client.plugins.microbot.Microbot;'
    sup = imp + '\nimport net.runelite.client.plugins.microbot.accountstarter.PatchSupport;'
    modify(p/'run/CombatActivity.java', [
        (imp, sup + '\nimport net.runelite.client.plugins.microbot.accountstarter.StateChanges;'),
        ('    private long lootUntil;', '    private long lootUntil;\n    private long emptyLootRevision;'),
        ("if (gone || target.isDead() || target.getHealthRatio() == 0)", "if (gone)"),
        ("        int idx = target.getIndex();\n        boolean gone = Microbot.getRs2NpcCache().query().where(n -> n.getIndex() == idx).firstOnClientThread() == null;", "        boolean gone = PatchSupport.targetEnded(target);"),
        ('            lootTiles.clear();\n            lootTiles.addAll(fightTiles);', '            lootSeen.clear();\n            emptyLootRevision = 0;\n            lootTiles.clear();\n            lootTiles.addAll(fightTiles);'),
        ('''        if (now - lastBusyAt > LOST_MS) {
            refused.add(target.getIndex());
            target = null;
        }''', '''        if (now - lastBusyAt > PatchSupport.idleFightDelay()) {
            refused.add(target.getIndex());
            target = null;
            return null;
        }'''),
        ('return Rs2Player.isAnimating(BUSY_GAP_MS) || Rs2Player.isMoving() || Rs2Player.getInteracting() != null;', 'return PatchSupport.combatBusy();'),
        ("            int dist = s.getLocation().distanceTo2D(npc.getWorldLocation());", "            if (!PatchSupport.canAttack(npc)) return Outcome.cont();\n            int dist = s.getLocation().distanceTo2D(npc.getWorldLocation());"),
        ("() -> picked.isInteractingWithPlayer() || Rs2Player.getInteracting() != null,", "() -> PatchSupport.attackConfirmed(picked),"),
        ('            refused.add(npc.getIndex());\n            return fail("the " + npcName + " did not fight back");', '            if (!PatchSupport.canAttack(npc)) return Outcome.cont();\n            refused.add(npc.getIndex());\n            return fail("the " + npcName + " did not fight back");'),
        ('        Set<Integer> own = ownArrows(s);', '''        long scanRevision = StateChanges.LOOT.revision();
        if (emptyLootRevision == scanRevision) return true;
        Set<Integer> own = ownArrows(s);'''),
        ('        if (here.isEmpty()) return true;', '''        if (here.isEmpty()) {
            if (lootPicks == 0) { emptyLootRevision = scanRevision; return true; }
            lootUntil = 0;
            return false;
        }'''),
    ])
    path = p/'run/CombatActivity.java'
    text = path.read_text(encoding='utf-8')
    start = text.index('    private List<Rs2NpcModel> freeTargets(')
    end = text.index('    private boolean leaveCrowd(', start)
    text = text[:start] + """    private List<Rs2NpcModel> freeTargets(int within, Set<WorldPoint> reach) {
        return PatchSupport.freeTargets(within, reach, spot, refused);
    }

""" + text[end:]
    start = text.index('    /** A health bar means it was hit recently:')
    end = text.index('    private Outcome escape(', start)
    text = text[:start] + text[end:]
    path.write_text(text, encoding='utf-8')
    modify(p/'run/GatherActivity.java', [
        (imp, sup),
        ('    private long idleWait;', '    private long idleWait;\n    private WorldPoint resourceTile;\n    private int resourceId;'),
        ('''        if (busy()) {
            idleSince = 0;
            return Outcome.cont();
        }
        if (idleSince == 0) {
            idleSince = now;
            boolean gatherNext = spot != null && side == null && s.getFreeSlots() > Math.max(0, bankAt);
            idleWait = gatherNext ? pace.reclickMs(random) : pace.reactionMs(random);
            return Outcome.cont();
        }
        if (now - idleSince < idleWait) return Outcome.cont();''', '''        if (resourceDepleted()) {
            resourceTile = null;
        } else {
            if (busy()) {
                idleSince = 0;
                return Outcome.cont();
            }
            if (idleSince == 0) {
                idleSince = now;
                boolean gatherNext = spot != null && side == null && s.getFreeSlots() > Math.max(0, bankAt);
                idleWait = gatherNext ? pace.reclickMs(random) : pace.reactionMs(random);
                return Outcome.cont();
            }
            if (now - idleSince < idleWait) return Outcome.cont();
        }'''),
        ('Microbot.getRs2NpcCache().query().withNames(spot.getTargets().toArray(new String[0]))', 'Microbot.getRs2NpcCache().query().fromWorldView().withNames(spot.getTargets().toArray(new String[0]))'),
        ('Microbot.getRs2TileObjectCache().query().ofType(TileObjectType.GAME)\n                    .withNames(spot.getTargets().toArray(new String[0]))', 'Microbot.getRs2TileObjectCache().query().fromWorldView().ofType(TileObjectType.GAME)\n                    .withNames(spot.getTargets().toArray(new String[0]))'),
        ('                return started(obj.click(op), obj.getWorldLocation(), s);', '''                if (!PatchSupport.canGather(obj)) return Outcome.cont();
                boolean clicked = obj.click(op);
                if (clicked) {
                    resourceId = obj.getId();
                    resourceTile = obj.getWorldLocation();
                } else resourceTile = null;
                return started(clicked, obj.getWorldLocation(), s);'''),
        ('Global.sleepUntil(this::busy, Math.min(8000, 1800 + 600 * dist))', 'Global.sleepUntil(this::startedOrDepleted, Math.min(8000, 1800 + 600 * dist))'),
        ('    private boolean busy() {', '''    private boolean resourceDepleted() { return PatchSupport.resourceDepleted(resourceTile, resourceId); }
    private boolean startedOrDepleted() { return busy() || resourceDepleted(); }

    private boolean busy() {'''),
    ])
    # v1.1.7: pending interactions use the same transaction deadlines as the offline build.
    pending_import = sup + '\nimport net.runelite.client.plugins.microbot.accountstarter.PendingAction;'
    modify(p/'run/CombatActivity.java', [
        (sup, pending_import),
        ('    private long emptyLootRevision;', '    private long emptyLootRevision;\n    private PendingAction<Rs2NpcModel> pendingAttack;\n    private PendingAction<Integer> pendingLoot;\n    private int lootBefore;'),
        ('            int dist = s.getLocation().distanceTo2D(npc.getWorldLocation());', '            lastTargetTile = npc.getWorldLocation();\n            int dist = s.getLocation().distanceTo2D(lastTargetTile);'),
        ('            boolean ok = npc.click("Attack") && Global.sleepUntil(\n                    () -> PatchSupport.attackConfirmed(picked),\n                    Math.min(8000, 1800 + 600 * dist));', '            PendingAction<Rs2NpcModel> pending = PendingAction.forDistance(npc, dist);\n            boolean ok = npc.click("Attack");'),
        ('                target = npc;', '                target = npc;\n                pendingAttack = pending;'),
        ('        WorldPoint at = target.getWorldLocation();', '        Outcome pending = resolveAttack(now);\n        if (pending != null) return pending;\n        WorldPoint at = target.getWorldLocation();'),
        ('        if (lootUntil > now) {', '''        if (pendingLoot != null) {
            if (PatchSupport.lootPending(pendingLoot, lootBefore)) return Outcome.cont();
            pendingLoot = null;
        }
        if (lootUntil > now) {'''),
        ('Microbot.getRs2TileItemCache().query()', 'Microbot.getRs2TileItemCache().query().fromWorldView()'),
        ('            if (lootPicks == 0) return true;', '            if (lootPicks == 0) { emptyLootRevision = scanRevision; return true; }'),
        ('        if (item.pickup()) Global.sleepUntil(() -> Rs2Inventory.itemQuantity(id) > before, 3000);', '''        if (item.pickup()) {
            pendingLoot = new PendingAction<>(id, 3000);
            lootBefore = before;
        }'''),
        ('    private Outcome attack(AccountSnapshot s, long now) {', '''    private Outcome resolveAttack(long now) {
        if (pendingAttack == null) return null;
        int result = PatchSupport.pendingAttackStatus(pendingAttack);
        if (result == PendingAction.WAIT) return Outcome.cont();
        pendingAttack = null;
        if (result == PendingAction.CONFIRMED) {
            lastBusyAt = fightSince = now;
            return null;
        }
        Rs2NpcModel npc = target;
        target = null;
        if (result == PendingAction.TIMED_OUT && npc != null) {
            refused.add(npc.getIndex());
            return fail("attack confirmation timed out");
        }
        return Outcome.cont();
    }

    private Outcome attack(AccountSnapshot s, long now) {'''),
    ])
    # v1.1.7: independent arrow/bone recovery before ordinary post-kill looting.
    modify(p/'run/CombatActivity.java', [
        ('    private PendingAction<Integer> pendingLoot;', '    private final RecoveryLoot recoveryLoot = new RecoveryLoot();\n    private PendingAction<Integer> pendingLoot;'),
        ('        if (lootUntil > now) {', '        if (recoveryLoot.recover(s, choices, pickUpArrows, pace, random)) {\n            if (lootUntil > 0) lootUntil = now + 4800;\n            return Outcome.cont();\n        }\n        if (lootUntil > now) {'),
        ('LootRules.take(', 'LootRules.takeOrdinary('),
        ('Set<Integer> own = ownArrows(s);', 'Set<Integer> own = java.util.Collections.emptySet();'),
    ])
    # v1.1.8: preserve the selected autocast spell and only restock at zero usable casts.
    modify(p/'run/CombatActivity.java', [
        ('    private boolean styleSet;', '    private boolean styleSet;\n    private Rs2CombatSpells activeSpell;'),
        ('if (carried >= FIGHT_CASTS) return null;', 'if (carried >= 1) return null;'),
        ('    private Rs2CombatSpells spell(AccountSnapshot s) {', '''    private Rs2CombatSpells spell(AccountSnapshot s) {
        if (styleSet && activeSpell != null) return activeSpell;
        activeSpell = RuneSupply.select(s, activeSpell, plannedSpell(s));
        return activeSpell;
    }

    private Rs2CombatSpells plannedSpell(AccountSnapshot s) {'''),
        ('        kit = newKit();\n        return Outcome.cont();', '        kit = newKit();\n        kit.preferSpell(activeSpell);\n        return Outcome.cont();'),
        ('''        int casts = Integer.MAX_VALUE;
        for (Map.Entry<Integer, Integer> e : GearPlan.cost(spell(s)).entrySet()) {
            int staff = GearPlan.staffFor(e.getKey());
            if (staff != 0 && s.getEquipment().containsKey(staff)) continue;
            casts = Math.min(casts, runes.getOrDefault(e.getKey(), 0) / e.getValue());
        }
        return casts;''', '        return RuneSupply.usableCasts(s, spell(s), runes);'),
    ])
    modify(p/'logic/Needs.java', [('Math.max(per * GearPlan.MIN_CASTS, snap.owned(rune))', 'Math.max(per, snap.owned(rune))')])
    # Whenever upstream abandons its target, its pending attack must also be abandoned.
    import re
    combat_path = p/'run/CombatActivity.java'
    text = combat_path.read_text(encoding='utf-8')
    text = re.sub(r'(?m)^([ \t]*)target = null;$', r'\1target = null;\n\1pendingAttack = null;', text)
    combat_path.write_text(text, encoding='utf-8')
    modify(p/'run/GatherActivity.java', [
        (sup, pending_import),
        ('    private int resourceId;', '    private int resourceId;\n    private PendingAction<WorldPoint> pendingGather;'),
        ('        if (attacker != null) {', '        if (attacker != null) {\n            pendingGather = null;\n            resourceTile = null;'),
        ('        if (resourceDepleted()) {', '        Outcome pending = resolveGather(s);\n        if (pending != null) return pending;\n        if (resourceDepleted()) {'),
        ('        boolean ok = clicked && Global.sleepUntil(this::startedOrDepleted, Math.min(8000, 1800 + 600 * dist));\n        if (ok) {\n            failures = 0;', '        if (clicked) {\n            pendingGather = PendingAction.forDistance(at, dist);'),
        ('    private boolean resourceDepleted() {', '''    private Outcome resolveGather(AccountSnapshot s) {
        if (pendingGather == null) return null;
        if (!pendingGather.valid()) {
            pendingGather = null;
            resourceTile = null;
            return Outcome.cont();
        }
        if (startedOrDepleted()) {
            pendingGather = null;
            failures = 0;
            return null;
        }
        if (!pendingGather.expired()) return Outcome.cont();
        WorldPoint at = pendingGather.target;
        pendingGather = null;
        resourceTile = null;
        return started(false, at, s);
    }

    private boolean resourceDepleted() {'''),
    ])
    modify(p/'AccountStarterScript.java', [
        ('''        int now = Microbot.getClientThread().invoke(() -> {
            return Microbot.getClient().getTickCount();
        });
        if (firstTick < 0) firstTick = now;
        AccountSnapshot s = read();''', '''        AccountSnapshot s = read();
        int now = reader.getLastTick();
        if (firstTick < 0) firstTick = now;'''),
        ('    private ApTask lastFocused;', '    private ApTask lastFocused;\n    private ApTask lastFocusAttempted;'),
        ('        lastFocused = null;', '        lastFocused = null;\n        lastFocusAttempted = null;', 2),
        ('if (d.getTask() != lastFocused && !Rs2Player.isInCombat() && !Rs2Player.isMoving()) {\n                    lastFocused = d.getTask();', 'if (d.getTask() != lastFocusAttempted && !PatchSupport.focusBusy() && !Rs2Player.isMoving()) {\n                    lastFocusAttempted = d.getTask();'),
        ('        Global.sleep(random.nextInt(300));\n', ''),
        ('    private void settle(Outcome o, AccountSnapshot s) {\n        switch', '''    private void settle(Outcome o, AccountSnapshot s) {
        if (current instanceof FocusActivity) {
            if (o.getKind() == Outcome.Kind.DONE) {
                Decision d = currentDecision;
                if (d != null) lastFocused = d.getTask();
            } else if (PatchSupport.focusFailed(o)) {
                log.warn("Account Starter: {}; continuing training without verified focus", o.getReason());
                clearCurrent();
                return;
            }
        }
        switch'''),
    ])
    path = p/'AccountStarterScript.java'
    text = path.read_text(encoding='utf-8')
    start = text.index('    Choices choices() {')
    end = text.index('    private long guidePrice(', start)
    text = text[:start] + """    Choices choices() {
        return PatchSupport.choices(config);
    }

""" + text[end:]
    path.write_text(text, encoding='utf-8')
    path = p/'run/Watchdogs.java'
    modify(path, [(imp, sup),
        ('XpGuard.protectedSkillGained(base, xpNow(Microbot.getClient()), protectedSkills)',
         'PatchSupport.protectedXpLeak(base, Microbot.getClient(), protectedSkills)')])
    text = path.read_text(encoding='utf-8')
    start = text.index('    private static Map<Skill, Integer> xpNow(')
    end = text.index('\n    }', start) + len('\n    }')
    path.write_text(text[:start] + text[end:], encoding='utf-8')
    path = p/'AccountStarterOverlay.java' 
    text = path.read_text(encoding='utf-8')
    start = text.index('        long now = System.currentTimeMillis();', text.index('public Dimension render(Graphics2D graphics)'))
    end = text.index('        return paint(graphics, v, compact, script.getHistoryLine());', start)
    text = text[:start] + '        PanelModel.View v = PatchSupport.overlayView(script);\n' + text[end:]
    path.write_text(text, encoding='utf-8')
    modify(p/'AccountStarterScript.java', [('scheduledExecutorService.scheduleWithFixedDelay(this::loop, 0, 300, TimeUnit.MILLISECONDS)', 'scheduledExecutorService.scheduleWithFixedDelay(EventLoop.wrap(this::loop), 0, 300, TimeUnit.MILLISECONDS)')])
    modify(p/'AccountStarterScript.java', [
        ('log.warn("Account Starter: loop error ({} in a row): {}", loopErrors, e.toString());', 'log.warn("Account Starter: loop error (full stack trace)", e);'),
        ('        if (!super.run()) {', '        EventLoop.stage("waiting for Microbot readiness (pause, human input, blocking event or game state)");\n        if (!super.run()) {\n            EventLoop.readinessBlocked();'),
        ('        if (!Microbot.isLoggedIn()) {\n            watchdogs.paused();', '        EventLoop.stage("checking login");\n        if (!Microbot.isLoggedIn()) {\n            watchdogs.paused();'),
        ('            String why = setup.whileLoggedOut();', '            EventLoop.stage("waiting for login");\n            String why = setup.whileLoggedOut();'),
        ('        if (SessionSetup.breakActive() || !ensureAccount() || setup.busy()) {', '        EventLoop.stage("checking break handler");\n        if (SessionSetup.breakActive()) { watchdogs.paused(); return; }\n        EventLoop.stage("waiting for account identity");\n        if (!ensureAccount()) { watchdogs.paused(); return; }\n        EventLoop.stage("waiting for camera/welcome setup");\n        if (setup.busy()) {'),
        ('        BreakPreparation.Handle prep = breakPrep;\n        if (prep != null && prep.isRequested()) {', '        BreakPreparation.Handle prep = breakPrep;\n        EventLoop.stage("checking break preparation");\n        if (prep != null && prep.isRequested()) {'),
        ('                prep.ready();\n                return;', '                EventLoop.stage("waiting for requested break");\n                prep.ready();\n                return;'),
        ('        AccountSnapshot s = read();\n        int now = reader.getLastTick();\n        if (firstTick < 0) firstTick = now;', '        EventLoop.stage("reading account snapshot");\n        AccountSnapshot s = read();\n        int now = reader.getLastTick();\n        firstTick = EventLoop.rebaseFirstTick(now, firstTick);\n        EventLoop.settling(now, firstTick);'),
        ('        sampleXp(s);\n        Set<Skill> protectedNow = choices().getProtectedSkills();', '        EventLoop.stage("account settled; sampling XP");\n        sampleXp(s);\n        EventLoop.stage("reading choices");\n        Set<Skill> protectedNow = choices().getProtectedSkills();'),
        ('            watchdogs.arm(s, protectedNow);', '            EventLoop.stage("arming protected-skill watchdog");\n            watchdogs.arm(s, protectedNow);'),
        ('        Optional<Outcome> w = watchdogs.check(s, activityKey());', '        EventLoop.stage("checking safety watchdogs");\n        Optional<Outcome> w = watchdogs.check(s, activityKey());'),
        ('        if (current == null || !current.walking()) setup.hold();\n        if (current == null && !plan(s)) return;', '        if (current == null || !current.walking()) { EventLoop.stage("checking camera"); setup.hold(); }\n        if (current == null) { EventLoop.stage("planning next activity"); if (!plan(s)) return; }'),
        ('        settle(a.tick(s), s);', '        EventLoop.stage("activity executing");\n        settle(a.tick(s), s);'),
    ])
    modify(p/'run/Watchdogs.java', [('WildernessGuard.routeSafe(path, Rs2PathApi::isInWilderness)', 'net.runelite.client.plugins.microbot.accountstarter.RouteSafety.routeSafe(path, Rs2PathApi::isInWilderness)')])
    for name in ('FoodRunActivity','MudfootActivity','JonActivity','VoucherActivity'):
        f=p/'run'/f'{name}.java'
        text=f.read_text(encoding='utf-8')
        for cache in ('getRs2NpcCache','getRs2TileObjectCache','getRs2TileItemCache'):
            text=text.replace(f'{cache}().query()',f'{cache}().query().fromWorldView()')
        marker='    public Outcome tick(AccountSnapshot s) {'
        if marker not in text: raise ValueError(f'No tick method in {name}')
        text=text.replace(marker,'    public Outcome tick(AccountSnapshot s) {\n        long t=net.runelite.client.plugins.microbot.accountstarter.Performance.QUEST.begin();\n        try{return tickProfiled(s);}finally{net.runelite.client.plugins.microbot.accountstarter.Performance.QUEST.end(t);}\n    }\n    private Outcome tickProfiled(AccountSnapshot s) {',1)
        f.write_text(text,encoding='utf-8')
    # Match the MBA_PRIMARY integration in tools/PatchJar.java for the reconstructed source.
    f = p/'run/MudfootActivity.java'
    text = f.read_text(encoding='utf-8')
    text = replace(text, '    private volatile Step step;', '    private volatile Step step;\n    private int serverStatePlusOne;')
    start = text.index('        if (qs == QuestState.NOT_STARTED && step != Step.START)')
    end = text.index('        Outcome eat = eatIfLow(s);', start)
    text = text[:start] + """        int state = QuestProgress.read();
        if (state < 0) { net.runelite.client.plugins.microbot.accountstarter.EventLoop.stage("waiting for valid MBA_PRIMARY quest progress"); return Outcome.cont(); }
        if (serverStatePlusOne != state + 1) {
            QuestProgress.logTransition(serverStatePlusOne - 1, state);
            serverStatePlusOne = state + 1;
        }
        if (step.ordinal() != QuestProgress.stage(state)) {
            fought = false;
            styleSet = false;
            triedHarlan = false;
            lastRead = "";
            save(Step.values()[QuestProgress.stage(state)]);
        }
""" + text[end:]
    text = replace(text, '        kitTries = 0;\n        switch (step) {', """        kitTries = 0;
        if (!Rs2Dialogue.isInDialogue()) {
            int last = QuestProgress.lootStage(state);
            Set<Integer> drops = last == 3 ? RANGER_DROP : last == 4 ? MAGE_DROP : last == 5 ? WARRIOR_DROP : null;
            if (drops != null && loot(drops)) return Outcome.cont();
        }
        switch (QuestProgress.route(state)) {
            case 1: return weapon(s);
            case 2: return talk("Mudfoot", MUDFOOT, WHERE_TO, null);
            case 3: return talk("Mudfoot", RANGER_AT, WHERE_TO, null);
            case 4: return talk("Mudfoot", MAGE_AT, WHERE_TO, null);
            case 5: return talk("Mudfoot", WARRIOR_AT, WHERE_TO, null);
            default: break;
        }
        if (QuestProgress.equipStabIfUnarmed(state)) return Outcome.cont();
        if (WarriorPreparation.required(state) && WarriorPreparation.idle()) {
            String reason = WarriorPreparation.prepare();
            if (reason != null) return fail(reason);
        }
        switch (step) {""")
    start = text.index('    private Outcome weapon(AccountSnapshot s) {')
    end = text.index('    enum Style', start)
    text = text[:start] + """    private Outcome weapon(AccountSnapshot s) {
        return talk("Captain Harlan", HARLAN, List.of("So, about those thieves...", "Could I have a weapon for stabbing?", "Thanks. I'd best get going."), null);
    }

""" + text[end:]
    text = replace(text, '        if (there && !lastRead.contains("all of those thieves")) save(Step.WARRIOR);', '        // Server progress determines recovery, not dialogue guesses.')
    text = replace(text, '                save(after);', '                // Wait for server progress before moving to the next outlaw.')
    text = replace(text, '        save(Step.values()[Math.min(step.ordinal() + 1, Step.values().length - 1)]);', '        // The server progress value is authoritative.')
    start = text.index('        Rs2NpcModel npc = npc(name, at);', text.index('    private Outcome talk('))
    end = text.index('        String read = converse(options);', start)
    text = text[:start] + '        if (!Rs2Dialogue.isInDialogue()) {\n' + ''.join('    '+line if line.strip() else line for line in text[start:end].splitlines(keepends=True)) + '        }\n' + text[end:]
    text = replace(text, 'if (magicKit && kitPending(s))', 'if (magicKit && step != Step.RANGER && kitPending(s))')
    text = replace(text, 'if (!styleSet) {\n            String why = style(s, prefer);', 'if (step == Step.RANGER) {\n            String why = CombatStyle.ensureStab(choices.getProtectedSkills());\n            if (why != null) return fail(why);\n        } else if (!styleSet) {\n            String why = style(s, prefer);')
    f.write_text(text, encoding='utf-8')
    for src in (ROOT/PACKAGE).rglob('*.java'):
        dst = p/src.relative_to(ROOT/PACKAGE)
        dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(src, dst)

def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('--archive', type=pathlib.Path, help='Optional local ZIP of the pinned upstream commit (otherwise download it).')
    ap.add_argument('--output', type=pathlib.Path, default=ROOT/'AccountStarter-1.1.8-full-source.zip')
    args = ap.parse_args()
    with tempfile.TemporaryDirectory(prefix='accountstarter-src-') as td:
        t=pathlib.Path(td)
        archive=args.archive
        if archive is None:
            archive=t/'upstream.zip'
            request=urllib.request.Request(URL, headers={'User-Agent':'AccountStarter-source-reconstruction'})
            with urllib.request.urlopen(request, timeout=120) as response, archive.open('wb') as out:
                shutil.copyfileobj(response, out)
        project=t/'Microbot-Hub'
        project.mkdir()
        with zipfile.ZipFile(archive) as z:
            for info in z.infolist():
                parts=pathlib.PurePosixPath(info.filename).parts
                if len(parts)<2 or '..' in parts or info.is_dir(): continue
                if parts[0] != f'Microbot-Hub-{REVISION}':
                    raise ValueError(f'Use the exact upstream archive at {URL}')
                dst=project.joinpath(*parts[1:]);dst.parent.mkdir(parents=True,exist_ok=True)
                dst.write_bytes(z.read(info))
        patch(project)
        out=args.output.resolve();out.parent.mkdir(parents=True,exist_ok=True)
        with zipfile.ZipFile(out,'w',zipfile.ZIP_DEFLATED) as z:
            for f in project.rglob('*'):
                if f.is_file(): z.write(f,f.relative_to(project).as_posix())
        print(f'Created full source archive: {out}')

if __name__=='__main__': main()
