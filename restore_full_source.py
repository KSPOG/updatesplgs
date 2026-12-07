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
    # v1.1.1: pending interactions use the same transaction deadlines as the offline build.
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
    modify(p/'AccountStarterScript.java', [('scheduledExecutorService.scheduleWithFixedDelay(this::loop, 0, 300, TimeUnit.MILLISECONDS)', 'scheduledExecutorService.scheduleWithFixedDelay(EventLoop.wrap(this::loop), 0, 100, TimeUnit.MILLISECONDS)')])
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
    for src in (ROOT/PACKAGE).rglob('*.java'):
        dst = p/src.relative_to(ROOT/PACKAGE)
        dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(src, dst)

def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('--archive', type=pathlib.Path, help='Optional local ZIP of the pinned upstream commit (otherwise download it).')
    ap.add_argument('--output', type=pathlib.Path, default=ROOT/'AccountStarter-1.1.1-full-source.zip')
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
