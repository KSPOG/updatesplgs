package net.runelite.client.plugins.microbot.accountstarter;

import java.util.*;
import java.util.function.ToIntFunction;
import net.runelite.api.Client;
import net.runelite.api.Skill;
import net.runelite.api.Actor;
import net.runelite.api.NPC;
import net.runelite.api.GameState;
import net.runelite.api.Player;
import net.runelite.api.GameObject;
import net.runelite.api.Tile;
import net.runelite.api.Scene;
import net.runelite.api.Point;
import net.runelite.api.TileObject;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.api.WorldView;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.ScriptPauseController;
import net.runelite.api.events.InteractingChanged;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.accountstarter.logic.PanelModel;
import net.runelite.client.plugins.microbot.accountstarter.logic.Choices;
import net.runelite.client.plugins.microbot.accountstarter.logic.LoopRules;
import net.runelite.client.plugins.microbot.accountstarter.logic.Spot;
import net.runelite.client.plugins.microbot.accountstarter.run.Outcome;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;

/** Small shared routines used by the updated activities and overlay. */
public final class PatchSupport {
    private PatchSupport() {}
    private static final Map<AccountStarterScript, CachedView> views = new WeakHashMap<>();
    private static final class CachedView {
        final long at, session;
        final PanelModel.View view;
        CachedView(long at, long session, PanelModel.View view) { this.at = at; this.session = session; this.view = view; }
    }
    public static synchronized PanelModel.View overlayView(AccountStarterScript script) {
        long now = System.currentTimeMillis(), session = script.getSessionStartMs();
        CachedView old = views.get(script);
        if (old != null && old.session == session && now >= old.at && now - old.at < 300) return old.view;
        PanelModel.Live live = PanelModel.Live.builder().activity(script.getStatus()).settled(script.isSettled())
                .walking(script.isWalking()).walkingTo(script.walkingTo()).finished(script.isFinished()).stopped(script.isStopping())
                .sample(script.getXpSample()).nowMs(now).sessionMs(now - session).build();
        PanelModel.View view = PanelModel.from(script.getLastSnapshot(), script.choices(), script.getCurrentDecision(), script.getParked(), live);
        views.put(script, new CachedView(now, session, view));
        return view;
    }
    private static volatile ResourceProbe probe;
    private static final class ResourceProbe {
        final WorldPoint tile;
        final int id;
        final long session;
        final WorldView view;
        final int x,y;
        ResourceProbe(WorldPoint tile,int id,long session,WorldView view,int x,int y) {
            this.tile=tile; this.id=id; this.session=session; this.view=view; this.x=x; this.y=y;
        }
        boolean matches(WorldPoint t,int i,long s) { return id==i && session==s && tile.equals(t); }
    }
    public static void clearResourceProbe() { probe=null; }
    /** Only object events concerning the active resource invalidate its negative lookup. */
    public static void resourceChanged(Tile tile,GameObject object) {
        ResourceProbe p=probe;
        if (p!=null && resourceAffected(p.view,p.tile.getPlane(),p.x,p.y,tile,object)) probe=null;
    }
    public static boolean resourceAffected(WorldView view,int plane,int x,int y,Tile tile,GameObject object) {
        if(tile==null || object==null || object.getWorldView()==null) return true;
        if(object.getWorldView()!=view || object.getPlane()!=plane) return false;
        Point at=tile.getSceneLocation(), min=object.getSceneMinLocation(), max=object.getSceneMaxLocation();
        if(at!=null && at.getX()==x && at.getY()==y) return true;
        return min==null || max==null || (x>=min.getX() && x<=max.getX() && y>=min.getY() && y<=max.getY());
    }
    public static boolean resourceDepleted(WorldPoint tile,int id) {
        if (tile==null) return false;
        long session=StateChanges.SESSION.revision();
        ResourceProbe last=probe;
        if (last!=null && last.matches(tile,id,session)) return false;
        return Microbot.getClientThread().runOnClientThreadOptional(() -> {
            Player me=Microbot.getClient().getLocalPlayer();
            if (me==null || Microbot.getClient().getGameState()!=GameState.LOGGED_IN || me.getWorldLocation().distanceTo(tile)>32) return false;
            WorldView view=me.getWorldView();
            if (view==null || view.getPlane()!=tile.getPlane() || view.getScene()==null) return false;
            LocalPoint local=LocalPoint.fromWorld(view,tile);
            if (local==null || !local.isInScene()) return false;
            GameObject[] objects=objectsAt(view,view.getPlane(),local.getSceneX(),local.getSceneY());
            if (objects==null) return false;
            for (GameObject o:objects) if (o!=null && o.getId()==id) {
                // Publish on the client thread so a despawn cannot race a later negative-cache write.
                probe=new ResourceProbe(tile,id,StateChanges.SESSION.revision(),view,local.getSceneX(),local.getSceneY());
                return false;
            }
            return true;
        }).orElse(false);
    }
    /** Null denotes missing scene data, not a confirmed empty tile. */
    private static GameObject[] objectsAt(WorldView view,int plane,int x,int y) {
        Scene scene=view.getScene();
        Tile[][][] tiles=scene==null?null:scene.getTiles();
        if(tiles==null || plane<0 || plane>=tiles.length || tiles[plane]==null || x<0 || x>=tiles[plane].length
                || tiles[plane][x]==null || y<0 || y>=tiles[plane][x].length || tiles[plane][x][y]==null) return null;
        return tiles[plane][x][y].getGameObjects();
    }
    public static boolean resourcePresent(GameObject object,WorldView view) {
        if(object==null || view==null || object.getWorldView()!=view || object.getPlane()!=view.getPlane()) return false;
        Point p=object.getSceneMinLocation();
        if(p==null) return false;
        GameObject[] current=objectsAt(view,object.getPlane(),p.getX(),p.getY());
        if(current!=null) for(GameObject o:current) if(o==object) return true;
        return false;
    }
    /** Revalidate the actual selected object after the reaction delay, never click a stale cache model. */
    public static boolean canGather(Rs2TileObjectModel target) {
        return target!=null && Microbot.getClientThread().runOnClientThreadOptional(() -> {
            Player me=Microbot.getClient().getLocalPlayer();
            TileObject object=target.getTileObject();
            return me!=null && object instanceof GameObject && resourcePresent((GameObject)object,me.getWorldView());
        }).orElse(false);
    }
    /** Recheck live ownership after the reaction delay, on the client thread. */
    public static boolean canAttack(Rs2NpcModel target) {
        return target != null && Microbot.getClientThread().runOnClientThreadOptional(() ->
                available(target.getNpc(), Microbot.getClient().getLocalPlayer())).orElse(false);
    }
    static boolean available(NPC npc, Player me) {
        if (!candidateAvailable(npc, me, Set.of())) return false;
        for (Player p : me.getWorldView().players())
            if (p != me && p.getInteracting() == npc) return false;
        return true;
    }
    static boolean candidateAvailable(NPC npc, Player me, Set<Actor> others) {
        if (!live(npc, me) || npc.isDead() || npc.getHealthRatio() == 0 || others.contains(npc)) return false;
        Actor mine = me.getInteracting(), theirs = npc.getInteracting();
        if ((mine != null && mine != npc) || (theirs != null && theirs != me)) return false;
        return mine == npc || theirs == me || npc.getHealthRatio() == -1;
    }
    /** One client-thread query, including the competition snapshot and distance ordering. */
    public static List<Rs2NpcModel> freeTargets(int within, Set<WorldPoint> reach, Spot spot, Set<Integer> refused) {
        long t=Performance.NPC_SELECTION.begin();
        try{return Microbot.getClientThread().runOnClientThreadOptional(() -> {
            Player me = Microbot.getClient().getLocalPlayer();
            if (me == null || me.getWorldView() == null) return Collections.<Rs2NpcModel>emptyList();
            Set<Actor> others = new HashSet<>();
            for (Player p : me.getWorldView().players()) if (p != me && p.getInteracting() != null) others.add(p.getInteracting());
            WorldPoint at = me.getWorldLocation();
            if (at == null) return Collections.<Rs2NpcModel>emptyList();
            WorldPoint centre = at.distanceTo(spot.getCenter()) <= spot.getRadius() + 8 ? at : spot.getCenter();
            List<Rs2NpcModel> free = Microbot.getRs2NpcCache().query().fromWorldView().withNames(spot.getTargets().toArray(new String[0]))
                    .within(centre, Math.max(within, 10)).where(n -> !refused.contains(n.getIndex())
                            && candidateAvailable(n.getNpc(), me, others) && reach.contains(n.getWorldLocation())).toList();
            promoteClosest(free,n -> n.getWorldLocation().distanceTo(at),3);
            return free;
        }).orElse(List.of());}finally{Performance.NPC_SELECTION.end(t);}
    }
    /** The caller only samples the first three; preserve full list size for crowd checks. */
    public static <T> void promoteClosest(List<T> values,ToIntFunction<T> distance,int limit) {
        int k=Math.min(limit,values.size());
        if(k<=0) return;
        int[] indexes=new int[k],scores=new int[k];
        int used=0;
        for(int i=0;i<values.size();i++) {
            int d=distance.applyAsInt(values.get(i)),j=used;
            while(j>0 && scores[j-1]>d) j--;
            if(j==k) continue;
            for(int t=Math.min(used,k-1);t>j;t--) { indexes[t]=indexes[t-1]; scores[t]=scores[t-1]; }
            indexes[j]=i;scores[j]=d;used=Math.min(k,used+1);
        }
        for(int i=0;i<k;i++) {
            int source=indexes[i];
            Collections.swap(values,i,source);
            for(int j=i+1;j<k;j++) if(indexes[j]==i) indexes[j]=source;
        }
    }
    /** Check identity, death and health in one live indexed world-view read. */
    public static boolean targetEnded(Rs2NpcModel target) {
        return target!=null && Microbot.getClientThread().runOnClientThreadOptional(() ->
                ended(target.getNpc(),Microbot.getClient().getLocalPlayer())).orElse(false);
    }
    static boolean ended(NPC npc,Player me) {
        return me!=null && me.getWorldView()!=null && (!live(npc,me) || npc.isDead() || npc.getHealthRatio()==0);
    }
    /** Only the protected skills need direct XP reads; missing baselines still fail closed. */
    public static Optional<Skill> protectedXpLeak(Map<Skill, Integer> baseline, Client client, Set<Skill> protectedSkills) {
        for (Skill s : protectedSkills) {
            Integer before = baseline.get(s);
            if (before == null || client.getSkillExperience(s) > before) return Optional.of(s);
        }
        return Optional.empty();
    }
    private static final class CachedChoices {
        final AccountStarterConfig config;
        final long revision, session, at;
        final Choices choices;
        CachedChoices(AccountStarterConfig config, long revision, long session, long at, Choices choices) {
            this.config = config; this.revision = revision; this.session = session; this.at = at; this.choices = choices;
        }
    }
    private static volatile CachedChoices cachedChoices;
    public static Choices choices(AccountStarterConfig config) {
        long revision = StateChanges.CONFIG.revision(), session = StateChanges.SESSION.revision(), now = System.nanoTime();
        CachedChoices cached = cachedChoices;
        // Bounded fallback for configuration providers that do not post change events.
        if (cached != null && cached.config == config && cached.revision == revision && cached.session == session
                && now - cached.at < 300_000_000L) return cached.choices;
        Choices choice = config.questOnly() ? Choices.questOnly() : Choices.from(config.preset(),
                LoopRules.targets(config.attackTarget(), config.strengthTarget(), config.defenceTarget(), config.rangedTarget(),
                        config.magicTarget(), config.fishingTarget(), config.woodcuttingTarget(), config.miningTarget()),
                config.buryBones(), config.cookFood(), config.cookFood());
        cachedChoices = new CachedChoices(config, revision, session, now, choice);
        return choice;
    }
    private static boolean live(NPC npc, Player me) {
        return npc != null && me != null && me.getWorldView() != null && npc.getWorldView() == me.getWorldView()
                && me.getWorldView().npcs().byIndex(npc.getIndex()) == npc;
    }
    public static boolean attackConfirmed(Rs2NpcModel target) {
        return Microbot.getClientThread().runOnClientThreadOptional(() -> {
            Player me = Microbot.getClient().getLocalPlayer();
            NPC npc = target.getNpc();
            return confirmed(npc, me);
        }).orElse(false);
    }
    static boolean confirmed(NPC npc, Player me) {
        if (!live(npc, me) || npc.isDead() || npc.getHealthRatio() == 0) return false;
        Actor mine = me.getInteracting(), theirs = npc.getInteracting();
        return (theirs == null || theirs == me) && (mine == npc || (mine == null && theirs == me));
    }
    private static volatile AttackObservation observedAttack;
    private static final class AttackObservation {
        final NPC npc;
        final long at = ScriptPauseController.activeTimeNanos(), session = StateChanges.SESSION.revision();
        AttackObservation(NPC npc) { this.npc = npc; }
    }
    public static void clearAttackObservation() { observedAttack = null; }
    public static void interactionChanged(InteractingChanged event) {
        if (event.getSource() instanceof Player && event.getTarget() instanceof NPC
                && event.getSource() == Microbot.getClient().getLocalPlayer())
            observeAttack((NPC) event.getTarget());
    }
    static void observeAttack(NPC npc) { observedAttack = new AttackObservation(npc); }
    private static boolean observed(PendingAction<Rs2NpcModel> pending, NPC npc) {
        AttackObservation o = observedAttack;
        return o != null && o.npc == npc && o.session == StateChanges.SESSION.revision() && pending.observes(o.at);
    }
    /** One coherent live read while an attack is pending; occupied or replaced targets cancel cleanly. */
    public static int pendingAttackStatus(PendingAction<Rs2NpcModel> pending) {
        if (!pending.valid()) return PendingAction.CANCELLED;
        return Microbot.getClientThread().runOnClientThreadOptional(() -> {
            Player me = Microbot.getClient().getLocalPlayer();
            NPC npc = pending.target.getNpc();
            return pendingAttackStatus(pending, npc, me);
        }).orElseGet(() -> pending.expired() ? PendingAction.CANCELLED : PendingAction.WAIT);
    }
    static int pendingAttackStatus(PendingAction<Rs2NpcModel> pending, NPC npc, Player me) {
        boolean confirmed = confirmed(npc, me);
        // A very fast kill can finish between two scheduler cycles. Only accept an exact local-player event.
        if (!confirmed && npc != null && me != null && me.getWorldView() != null
                && npc.getWorldView() == me.getWorldView() && observed(pending, npc) && ended(npc, me)) confirmed = true;
        return pending.status(confirmed, confirmed || available(npc, me));
    }
    /** Quantity confirmation uses the same inventory API as the original blocking predicate. */
    public static boolean lootPending(PendingAction<Integer> pending, int before) {
        return pending.valid() && !pending.expired()
                && net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory.itemQuantity(pending.target) <= before;
    }
    public static boolean focusFailed(Outcome o) { return o.getReason() != null && o.getReason().startsWith("focus not set:"); }
    public static boolean combatBusy() { return Rs2Player.isAnimating(600) || Rs2Player.isMoving(); }
    public static boolean focusBusy() { return Rs2Player.isAnimating(600) || Rs2Player.getInteracting() != null; }
    public static long idleFightDelay() { return Rs2Player.getInteracting() == null ? 600L : 3000L; }
}
