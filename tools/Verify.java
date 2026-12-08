package net.runelite.client.plugins.microbot.accountstarter;
import java.nio.file.*;
import java.util.*;
import java.util.jar.JarFile;
import java.lang.reflect.Proxy;
import net.runelite.api.Actor;
import net.runelite.api.GameObject;
import net.runelite.api.Tile;
import net.runelite.api.Scene;
import net.runelite.api.Point;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.coords.WorldArea;
import static net.runelite.api.CollisionDataFlag.*;
import net.runelite.client.plugins.microbot.util.walker.obstacle.Rs2LiveScene;
import net.runelite.api.Client;
import net.runelite.api.Skill;
import net.runelite.api.gameval.InventoryID;
import net.runelite.api.gameval.VarbitID;
import net.runelite.client.plugins.microbot.accountstarter.run.Reach;
import net.runelite.client.plugins.microbot.accountstarter.run.CombatActivity;
import net.runelite.client.plugins.microbot.accountstarter.run.GatherActivity;
import net.runelite.client.plugins.microbot.accountstarter.run.Outcome;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import java.util.concurrent.atomic.AtomicInteger;
import net.runelite.api.IndexedObjectSet;
import net.runelite.api.NPC;
import net.runelite.api.Player;
import net.runelite.api.WorldView;
import net.runelite.api.gameval.ItemID;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.config.ConfigInformation;
import net.runelite.client.plugins.microbot.accountstarter.run.Kit;
import net.runelite.client.plugins.microbot.accountstarter.run.RuneSupply;
import net.runelite.client.plugins.microbot.util.magic.Rs2CombatSpells;
import net.runelite.api.EnumComposition;
import net.runelite.api.StructComposition;
import net.runelite.api.EnumID;
import net.runelite.client.plugins.microbot.accountstarter.logic.*;
import net.runelite.client.plugins.microbot.accountstarter.model.*;
public class Verify {
    static void check(boolean b,String msg){if(!b)throw new AssertionError(msg);}
    @SuppressWarnings("unchecked")
    static <T> T stub(Class<T> type, Map<String,Object> fields) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy,m,args) -> {
            if (m.getName().equals("equals")) return proxy == args[0];
            if (m.getName().equals("hashCode")) return System.identityHashCode(proxy);
            if (fields.containsKey(m.getName())) return fields.get(m.getName());
            if (m.getReturnType() == boolean.class) return false;
            if (m.getReturnType() == int.class) return 0;
            return null;
        });
    }
    static void npcChecks() {
        Map<String,Object> n = new HashMap<>(), local = new HashMap<>(), other = new HashMap<>(), world = new HashMap<>();
        NPC npc = stub(NPC.class,n), unrelated = stub(NPC.class,new HashMap<>());
        Player me = stub(Player.class,local), competitor = stub(Player.class,other);
        WorldView view = stub(WorldView.class,world);
        for (Map<String,Object> fields : List.of(n,local,other)) fields.put("getWorldView",view);
        n.put("getIndex",7); n.put("getHealthRatio",-1);
        Map<String,Object> scene = new HashMap<>(); scene.put("byIndex",npc);
        world.put("npcs",stub(IndexedObjectSet.class,scene));
        world.put("players",new IndexedObjectSet<Player>() {
            public Player byIndex(int i){return i == 0 ? me : competitor;}
            public Iterator<Player> iterator(){return List.of(me,competitor).iterator();}
        });
        check(PatchSupport.available(npc,me),"free NPC");
        check(!PatchSupport.ended(npc,me),"live target remains active");
        check(PatchSupport.candidateAvailable(npc,me,Set.of()),"candidate free");
        check(!PatchSupport.candidateAvailable(npc,me,Set.of(npc)),"candidate reserved by another player");
        other.put("getInteracting",npc);
        check(!PatchSupport.available(npc,me),"another player targets NPC before NPC responds");
        other.clear(); n.put("getInteracting",competitor);
        check(!PatchSupport.available(npc,me),"NPC targeting another player");
        n.remove("getInteracting"); n.put("getHealthRatio",3);
        check(!PatchSupport.available(npc,me),"recently damaged NPC");
        n.put("getHealthRatio",-1); local.put("getInteracting",unrelated);
        check(!PatchSupport.available(npc,me) && !PatchSupport.confirmed(npc,me),"local player targets different NPC");
        n.put("getInteracting",me);
        check(!PatchSupport.confirmed(npc,me),"NPC targeting us while we target another NPC is not confirmation");
        local.remove("getInteracting");
        check(PatchSupport.available(npc,me) && PatchSupport.confirmed(npc,me),"defend against NPC targeting us");
        local.put("getInteracting",npc); n.remove("getInteracting");
        check(PatchSupport.available(npc,me) && PatchSupport.confirmed(npc,me),"correct local interaction");
        n.put("getHealthRatio",0);
        check(!PatchSupport.available(npc,me) && !PatchSupport.confirmed(npc,me),"dead NPC");
        check(PatchSupport.ended(npc,me),"zero health ends fight");
        n.put("getHealthRatio",-1); n.put("isDead",true);
        check(!PatchSupport.available(npc,me),"death flag");
        n.remove("isDead"); scene.put("byIndex",unrelated);
        check(!PatchSupport.available(npc,me) && !PatchSupport.confirmed(npc,me),"despawn or reused NPC index");
        check(PatchSupport.ended(npc,me),"reused index ends old target");
        check(!PatchSupport.ended(npc,null),"missing local player is not confirmed death");
        scene.put("byIndex",npc); local.remove("getInteracting");
        check(PatchSupport.available(npc,me),"previously occupied NPC is available again");
        check(!PatchSupport.available(npc,null),"no local player");
        PatchSupport.clearAttackObservation();
        PendingAction<Rs2NpcModel> attack = new PendingAction<>(null, 8000);
        check(PatchSupport.pendingAttackStatus(attack,npc,me)==PendingAction.WAIT,"unconfirmed available target waits");
        other.put("getInteracting",npc);
        check(PatchSupport.pendingAttackStatus(attack,npc,me)==PendingAction.CANCELLED,"occupied during pending attack cancels");
        other.clear(); local.put("getInteracting",npc);
        check(PatchSupport.pendingAttackStatus(attack,npc,me)==PendingAction.CONFIRMED,"exact target confirms pending attack");
        local.remove("getInteracting");
        PatchSupport.observeAttack(npc);
        PendingAction<Rs2NpcModel> later = new PendingAction<>(null,8000);
        n.put("getHealthRatio",0);
        check(PatchSupport.pendingAttackStatus(later,npc,me)==PendingAction.CANCELLED,"old interaction cannot confirm new attack");
        n.put("getHealthRatio",-1);
        PendingAction<Rs2NpcModel> fast = new PendingAction<>(null,8000);
        PatchSupport.observeAttack(npc);
        n.put("getHealthRatio",0);
        check(PatchSupport.pendingAttackStatus(fast,npc,me)==PendingAction.CONFIRMED,"exact local interaction followed by fast kill confirms");
        StateChanges.SESSION.changed();
        check(PatchSupport.pendingAttackStatus(fast,npc,me)==PendingAction.CANCELLED,"session change invalidates event evidence");
        n.put("getHealthRatio",-1);
        check(PatchSupport.pendingAttackStatus(new PendingAction<>(null,0),npc,me)==PendingAction.TIMED_OUT,"unconfirmed free target expires");
        PatchSupport.clearAttackObservation();
        System.out.println("PASS: NPC availability, competition, death/despawn, exact attack confirmation, pending cancellation, timeout and fast-kill evidence.");
    }
    static void cacheChecks() {
        StateChanges.Cache<Integer> cache = new StateChanges.Cache<>();
        AtomicInteger reads = new AtomicInteger();
        check(cache.get(10,StateChanges.STATS,reads::incrementAndGet)==1,"first read");
        check(cache.get(10,StateChanges.STATS,reads::incrementAndGet)==1,"same tick reuse");
        StateChanges.STATS.changed();
        check(cache.get(10,StateChanges.STATS,reads::incrementAndGet)==2,"same tick invalidation");
        check(cache.get(11,StateChanges.STATS,reads::incrementAndGet)==3,"next tick fallback");
        StateChanges.SESSION.changed();
        check(cache.get(11,StateChanges.STATS,reads::incrementAndGet)==4,"session invalidation");
        cache.clear();
        check(cache.get(11,StateChanges.STATS,reads::incrementAndGet)==5,"explicit cache clear");
        long inv=StateChanges.INVENTORY.revision(), worn=StateChanges.EQUIPMENT.revision();
        StateChanges.containerChanged(InventoryID.INV);
        check(StateChanges.INVENTORY.revision()==inv+1 && StateChanges.EQUIPMENT.revision()==worn,"container-specific invalidation");
        long vars=StateChanges.VARBITS.revision();
        StateChanges.varbitChanged(Integer.MAX_VALUE);
        check(StateChanges.VARBITS.revision()==vars,"irrelevant varbit ignored");
        StateChanges.varbitChanged(ApTask.FISHING_5.doneVarbit());
        check(StateChanges.VARBITS.revision()==vars+1,"progress varbit invalidation");
        StateChanges.varbitChanged(-1);
        check(StateChanges.VARBITS.revision()==vars+2,"unknown varbit fallback");
        for (ApTask t : ApTask.values()) {
            try {
                String prefix="ADVENTUREPATH_"+t.name();
                check(VarbitID.class.getField(prefix+"_COMPLETED").getInt(null)==t.doneVarbit(),"completed mapping: "+t);
                check(VarbitID.class.getField(prefix+"_REWARD_F2P").getInt(null)==t.f2pVarbit(),"reward mapping: "+t);
                check(VarbitID.class.getField(prefix+"_REWARD_P2P").getInt(null)==t.p2pVarbit(),"member mapping: "+t);
            } catch (ReflectiveOperationException e) { throw new AssertionError(t.name(),e); }
        }
        AtomicInteger configReads=new AtomicInteger();
        AccountStarterConfig config=new AccountStarterConfig(){public boolean questOnly(){configReads.incrementAndGet();return true;}};
        Choices first=PatchSupport.choices(config);
        check(PatchSupport.choices(config)==first && configReads.get()==1,"config choices reuse");
        StateChanges.CONFIG.changed();
        check(PatchSupport.choices(config)!=first && configReads.get()==2,"config change invalidates");
        AtomicInteger xpReads=new AtomicInteger();
        Client client=(Client)Proxy.newProxyInstance(Client.class.getClassLoader(),new Class<?>[]{Client.class},(p,m,a)->{
            if(m.getName().equals("getSkillExperience")){xpReads.incrementAndGet();return 100;}
            if(m.getReturnType()==boolean.class)return false;
            if(m.getReturnType()==int.class)return 0;
            return null;
        });
        check(PatchSupport.protectedXpLeak(Map.of(),client,Set.of()).isEmpty() && xpReads.get()==0,"no protected skills, no XP reads");
        check(PatchSupport.protectedXpLeak(Map.of(Skill.ATTACK,100),client,Set.of(Skill.ATTACK)).isEmpty() && xpReads.get()==1,"one unchanged protected skill");
        check(PatchSupport.protectedXpLeak(Map.of(Skill.ATTACK,99),client,Set.of(Skill.ATTACK)).orElseThrow()==Skill.ATTACK,"XP leak detection");
        check(PatchSupport.protectedXpLeak(Map.of(),client,Set.of(Skill.ATTACK)).orElseThrow()==Skill.ATTACK,"missing protected baseline fails closed");
        StateChanges.Cache<Integer> workload = new StateChanges.Cache<>();
        AtomicInteger builds = new AtomicInteger();
        for (int tick=0;tick<100;tick++) for(int poll=0;poll<2;poll++) workload.get(tick,StateChanges.STATS,builds::incrementAndGet);
        check(builds.get()==100,"stable cache workload");
        System.out.println("PASS: event/tick/session cache invalidation, 54 task Varbit constants, config invalidation and direct protected XP checks.");
        System.out.println("Synthetic unchanged-state workload: 200 requests over 100 ticks -> "+builds.get()+" cache builds; client Skill enum count: "+Skill.values().length);
    }
    @SuppressWarnings("unchecked")
    static void sceneChecks() throws Exception {
        int[][] flags=new int[104][104];
        Reach.CollisionWindow window=Reach.CollisionWindow.capture(flags,52,52);
        check(window!=null && window.cells()==67*67,"32-step search plus one-tile halo");
        check(window.matches(flags),"unchanged window");
        flags[0][0]=BLOCK_MOVEMENT_FULL;
        check(window.matches(flags),"irrelevant distant collision change does not invalidate");
        flags[19][52]=BLOCK_MOVEMENT_EAST;
        check(!window.matches(flags),"halo collision invalidates");
        flags[19][52]=0;
        flags[52][53]=BLOCK_MOVEMENT_WEST;
        check(!window.matches(flags),"near collision invalidates");
        flags[52][53]=0;
        check(window.matches(flags),"restored collision flags");
        check(!window.matches(null),"missing collision data never reused");
        check(Reach.CollisionWindow.capture(new int[10][10],5,5)==null,"nonstandard array rejected");
        check(Reach.CollisionWindow.capture(flags,0,0).cells()==34*34,"window clips at scene boundary");
        check(Reach.clearSide(0,BLOCK_MOVEMENT_OBJECT,1,0),"object's occupancy alone does not block interaction");
        check(!Reach.clearSide(BLOCK_MOVEMENT_EAST,0,1,0),"east wall on approach tile");
        check(!Reach.clearSide(0,BLOCK_MOVEMENT_WEST,1,0),"west wall on object tile");
        check(!Reach.clearSide(BLOCK_MOVEMENT_NORTH,0,0,1),"north wall on approach tile");
        check(!Reach.clearSide(0,BLOCK_MOVEMENT_SOUTH,0,1),"south wall on object tile");
        check(!Reach.clearSide(-1,0,1,0),"out of bounds is not passable");
        WorldPoint at=new WorldPoint(3252,3252,0), target=at.dx(1);
        Map<WorldPoint,Integer> reach=Map.of(at,0);
        Rs2LiveScene nativeScene=new Rs2LiveScene(at,reach);
        check(nativeScene.isReachable(at) && !nativeScene.isReachable(target),"native LiveScene membership");
        var ctor=Class.forName(Reach.class.getName()+"$SceneReach").getDeclaredConstructor(WorldPoint.class,Map.class,Reach.CollisionWindow.class,int.class,int.class);
        ctor.setAccessible(true);
        Set<WorldPoint> adapted=(Set<WorldPoint>)ctor.newInstance(at,reach,window,3200,3200);
        check(adapted.contains(at) && !adapted.contains(target),"existing callers use native LiveScene");
        check(Reach.touches(new WorldArea(target,1,1),adapted),"open approach to resource");
        flags[52][52]=BLOCK_MOVEMENT_EAST;
        Set<WorldPoint> blocked=(Set<WorldPoint>)ctor.newInstance(at,reach,Reach.CollisionWindow.capture(flags,52,52),3200,3200);
        check(!Reach.touches(new WorldArea(target,1,1),blocked),"resource behind wall is rejected");
        check(!Reach.touches(new WorldArea(target,1,1),Set.of()),"no reachable tile");
        Map<String,Object> fields=new HashMap<>(), objectFields=new HashMap<>();
        WorldView view=stub(WorldView.class,fields), other=stub(WorldView.class,new HashMap<>());
        objectFields.put("getWorldView",view); objectFields.put("getSceneMinLocation",new Point(52,52)); objectFields.put("getSceneMaxLocation",new Point(52,52)); objectFields.put("getId",100);
        GameObject object=stub(GameObject.class,objectFields), replacement=stub(GameObject.class,objectFields);
        Map<String,Object> tileFields=new HashMap<>(); tileFields.put("getGameObjects",new GameObject[]{object}); tileFields.put("getWorldLocation",at); tileFields.put("getSceneLocation",new Point(52,52));
        Tile[][][] sceneTiles=new Tile[1][104][104]; Tile tile=stub(Tile.class,tileFields); sceneTiles[0][52][52]=tile;
        fields.put("getScene",stub(Scene.class,Map.of("getTiles",sceneTiles)));
        check(PatchSupport.resourcePresent(object,view),"live resource identity found");
        check(!PatchSupport.resourcePresent(object,other),"wrong world view rejected");
        tileFields.put("getGameObjects",new GameObject[]{replacement});
        check(!PatchSupport.resourcePresent(object,view),"same-ID replacement is not the selected object");
        check(PatchSupport.resourcePresent(replacement,view),"replacement available for fresh selection");
        tileFields.put("getGameObjects",new GameObject[0]);
        check(!PatchSupport.resourcePresent(replacement,view),"depleted resource rejected");
        check(PatchSupport.resourceAffected(view,0,52,52,tile,object),"same tile and ID invalidates probe");
        GameObject unrelated=stub(GameObject.class,Map.of("getId",101,"getWorldView",view,"getSceneMinLocation",new Point(60,52),"getSceneMaxLocation",new Point(60,52)));
        GameObject sameIdElsewhere=stub(GameObject.class,Map.of("getId",100,"getWorldView",view,"getSceneMinLocation",new Point(60,52),"getSceneMaxLocation",new Point(60,52)));
        GameObject overlapping=stub(GameObject.class,Map.of("getId",101,"getWorldView",view,"getSceneMinLocation",new Point(51,51),"getSceneMaxLocation",new Point(53,53)));
        GameObject differentView=stub(GameObject.class,Map.of("getId",100,"getWorldView",other));
        Tile far=stub(Tile.class,Map.of("getWorldLocation",at.dx(8),"getSceneLocation",new Point(60,52)));
        check(!PatchSupport.resourceAffected(view,0,52,52,far,unrelated),"unrelated object event ignored");
        check(!PatchSupport.resourceAffected(view,0,52,52,far,sameIdElsewhere),"same ID at another tile ignored");
        check(PatchSupport.resourceAffected(view,0,52,52,tile,unrelated),"replacement at same tile invalidates");
        check(PatchSupport.resourceAffected(view,0,52,52,far,overlapping),"overlapping footprint invalidates");
        check(!PatchSupport.resourceAffected(view,0,52,52,tile,differentView),"different world view ignored");
        check(PatchSupport.resourceAffected(view,0,52,52,null,object),"unknown event invalidates");
        System.out.println("PASS: native LiveScene membership, bounded collision window, wall-side validation, resource identity and scoped invalidation checks.");
        System.out.println("Collision cells per centered unchanged-scene comparison: 10816 -> "+window.cells()+" ("+(100.0*(10816-window.cells())/10816)+"% fewer).");
    }
    static void rankingChecks() {
        Random random=new Random(531);
        for(int i=0;i<2000;i++) {
            List<Integer> values=new ArrayList<>();
            for(int j=0,n=random.nextInt(101);j<n;j++) values.add(random.nextInt(25));
            List<Integer> expected=new ArrayList<>(values), actual=new ArrayList<>(values);
            expected.sort(Integer::compare);
            PatchSupport.promoteClosest(actual,Integer::intValue,3);
            check(actual.subList(0,Math.min(3,actual.size())).equals(expected.subList(0,Math.min(3,expected.size()))),"closest three match full sort");
            actual.sort(Integer::compare); check(actual.equals(expected),"all candidates retained for crowd count");
        }
        List<Integer> sample=new ArrayList<>(); for(int i=0;i<64;i++) sample.add(random.nextInt(1000));
        AtomicInteger before=new AtomicInteger(),after=new AtomicInteger();
        List<Integer> sorted=new ArrayList<>(sample),bounded=new ArrayList<>(sample);
        sorted.sort(Comparator.comparingInt(v->{before.incrementAndGet();return v;}));
        PatchSupport.promoteClosest(bounded,v->{after.incrementAndGet();return v;},3);
        check(after.get()==64 && sorted.subList(0,3).equals(bounded.subList(0,3)),"one distance evaluation per candidate");
        System.out.println("PASS: 2000 randomized nearest-three equivalence and candidate preservation cases.");
        System.out.println("Synthetic 64-candidate workload: "+before.get()+" full-sort distance evaluations -> "+after.get()+" bounded evaluations.");
    }
    static void pendingChecks() throws Exception {
        int combinations=0;
        for(boolean valid:new boolean[]{false,true}) for(boolean confirmed:new boolean[]{false,true})
            for(boolean available:new boolean[]{false,true}) for(boolean expired:new boolean[]{false,true}) {
                int expected=!valid?PendingAction.CANCELLED:confirmed?PendingAction.CONFIRMED:!available?PendingAction.CANCELLED:expired?PendingAction.TIMED_OUT:PendingAction.WAIT;
                check(PendingAction.resolve(valid,confirmed,available,expired)==expected,"pending truth table"); combinations++;
            }
        check(PendingAction.timeoutMs(0)==1800 && PendingAction.timeoutMs(1)==2400 && PendingAction.timeoutMs(10)==7800 && PendingAction.timeoutMs(11)==8000,"distance timeout parity");
        check(PendingAction.timeoutMs(Integer.MAX_VALUE)==8000 && PendingAction.timeoutMs(-1)==1800,"bounded timeout arithmetic");
        PendingAction<Integer> loot = new PendingAction<>(314,3000);
        check(loot.valid() && !loot.expired(),"new pending loot");
        StateChanges.SESSION.changed();
        check(!PatchSupport.lootPending(loot,0),"invalidated pickup does not read client inventory");
        WorldPoint at=new WorldPoint(3200,3200,0);
        AccountSnapshot snapshot=AccountSnapshot.builder().location(at).build();
        Choices choices=Choices.from(Preset.EVERYTHING,Map.of(),false,false,false);
        GatherActivity gather=new GatherActivity(ApTask.MINING_5,choices,()->snapshot,ApPace.draw(1),new Random(1),Habits.draw(1),1);
        var start=GatherActivity.class.getDeclaredMethod("started",boolean.class,WorldPoint.class,AccountSnapshot.class);
        var resolve=GatherActivity.class.getDeclaredMethod("resolveGather",AccountSnapshot.class);
        var gatherPending=GatherActivity.class.getDeclaredField("pendingGather");
        start.setAccessible(true);resolve.setAccessible(true);gatherPending.setAccessible(true);
        check(((Outcome)start.invoke(gather,true,at,snapshot)).getKind()==Outcome.Kind.CONTINUE,"actual gather click-success path returns without client or wait");
        check(gatherPending.get(gather) instanceof PendingAction,"actual gather transaction recorded");
        StateChanges.SESSION.changed();
        check(((Outcome)resolve.invoke(gather,snapshot)).getKind()==Outcome.Kind.CONTINUE && gatherPending.get(gather)==null,"actual gather cancellation clears transaction");
        CombatActivity combat=new CombatActivity(ApTask.ATTACK_5,choices,()->snapshot,ApPace.draw(1),new Random(1),Habits.draw(1),1,new java.util.concurrent.atomic.AtomicReference<>(),true);
        var attackPending=CombatActivity.class.getDeclaredField("pendingAttack");
        var attackResolve=CombatActivity.class.getDeclaredMethod("resolveAttack",long.class);
        var target=CombatActivity.class.getDeclaredField("target");
        attackPending.setAccessible(true);attackResolve.setAccessible(true);target.setAccessible(true);
        attackPending.set(combat,new PendingAction<Rs2NpcModel>(null,8000));
        StateChanges.SESSION.changed();
        check(((Outcome)attackResolve.invoke(combat,System.currentTimeMillis())).getKind()==Outcome.Kind.CONTINUE && attackPending.get(combat)==null && target.get(combat)==null,"actual combat cancellation clears transaction and target");
        System.out.println("PASS: "+combinations+" pending-state combinations, bounded deadlines, session cancellation and actual gather/combat transaction integration.");
    }
    static void focusTransactions() throws Exception {
        var f = new net.runelite.client.plugins.microbot.accountstarter.run.FocusActivity(ApTask.FISHING_5,0,ApPace.draw(1),new Random(1));
        var type = f.getClass();
        var started = type.getDeclaredField("started"); started.setAccessible(true); started.set(f,true);
        var session = type.getDeclaredField("session"); session.setAccessible(true); session.setLong(f,StateChanges.SESSION.revision());
        var pending = type.getDeclaredField("pending"); pending.setAccessible(true);
        var step = type.getDeclaredField("step"); step.setAccessible(true);
        var retry = type.getDeclaredMethod("retry",String.class); retry.setAccessible(true);
        retry.invoke(f,"one"); check(step.get(f).toString().equals("OPEN"),"focus retry returns to open");
        retry.invoke(f,"two"); retry.invoke(f,"three"); check(step.get(f).toString().equals("CLOSE"),"focus retry cap closes UI");
        pending.set(f,new PendingAction<>(null,3000));
        StateChanges.SESSION.changed();
        Outcome result = f.tick(null);
        check(PatchSupport.focusFailed(result) && pending.get(f)==null,"session change cancels pending focus without client reads");
        System.out.println("PASS: focus retry cap, close transition and session cancellation.");
    }
    static void consolidatedChecks() throws Exception {
        String descriptor=AccountStarterPlugin.class.getAnnotation(PluginDescriptor.class).version();
        String info=AccountStarterConfig.class.getAnnotation(ConfigInformation.class).value();
        check(descriptor.equals("1.1.8") && info.startsWith("<b>Version "+descriptor+"</b>"),"matching version metadata");
        Choices c=Choices.from(Preset.EVERYTHING,Map.of(),false,false,false);
        int[] runes={554,555,556,557,558,559,560,561,562,563,564,565,566,9075,21880,4694,4695,4696,4697,4698,4699,28929,30843};
        check(LootRules.RUNES.size()==runes.length,"rune allowlist size");
        for(int id:runes){check(LootRules.take(id,1,c,false),"rune "+id);check(!LootRules.take(id,0,c,false),"zero rune "+id);}
        check(ItemID._3DOSE1ENERGY==3010 && LootRules.take(3010,1,c,false),"Energy potion(3)");
        check(ItemID._4DOSE1ENERGY==3008 && LootRules.take(3008,1,c,false) && !LootRules.take(3008,0,c,false),"Energy potion(4)");
        check(!LootRules.take(3010,0,c,false) && !LootRules.take(3012,1,c,false),"specific potion dose and quantity");
        check(!LootRules.take(1436,1,c,false) && !LootRules.take(ItemID.BONES,1,c,false),"essence and disabled bones excluded");
        check(!Kit.withdrawReady(true,true) && !Kit.withdrawReady(false,false) && Kit.withdrawReady(true,false),"withdraw item-mode guard");
        check(Kit.deposits(3010,false,Set.of(),false) && !Kit.deposits(ItemID.AIRRUNE,false,Set.of(ItemID.AIRRUNE),false),"banking loot respects keep list");
        check(Kit.deposits(ItemID.AIRRUNE,true,Set.of(ItemID.AIRRUNE),false),"deposit noted runes");
        check(!Kit.deposits(ApTask.LAMP_ID,true,Set.of(),false) && !Kit.deposits(ItemID.BONES,false,Set.of(),true),"protected deposits");
        check(Kit.extrasMissing(List.of(ItemID.FEATHER,ItemID.FEATHER,ItemID.COINS),Map.of(ItemID.FEATHER,12)).equals(Map.of(ItemID.COINS,1)),"stack-aware extra supplies");
        // Waiting and session cancellation do not consume Kit's planning step budget or touch live bank APIs.
        AccountSnapshot snapshot=AccountSnapshot.builder().inventory(Map.of()).notedInventory(Map.of()).equipment(Map.of()).build();
        Kit kit=new Kit(ApTask.FISHING_5,c,()->snapshot,null,new Random(1));
        var pending=Kit.class.getDeclaredField("pending");pending.setAccessible(true);
        var steps=Kit.class.getDeclaredField("steps");steps.setAccessible(true);
        pending.set(kit,new PendingAction<java.util.function.Predicate<AccountSnapshot>>(x->false,8000));
        check(kit.prepare(List.of(),Set.of()).getKind()==Outcome.Kind.CONTINUE && steps.getInt(kit)==0,"pending kit does not consume steps");
        StateChanges.SESSION.changed();
        check(kit.prepare(List.of(),Set.of()).getKind()==Outcome.Kind.CONTINUE && pending.get(kit)==null && steps.getInt(kit)==0,"kit session cancellation");
        // A scheduled invocation always executes; no revision gate can suppress startup.
        AtomicInteger runs=new AtomicInteger();
        Runnable worker=EventLoop.wrap(()->{runs.incrementAndGet();EventLoop.stage("activity executing");});
        for(int i=0;i<20;i++)worker.run();
        check(runs.get()==20,"no suppressed scheduler invocations");
        check(EventLoop.rebaseFirstTick(7,-1)==7 && EventLoop.rebaseFirstTick(3,100)==3 && EventLoop.rebaseFirstTick(8,7)==7,"tick baseline recovery");
        AssertionError sample=new AssertionError("synthetic worker failure");
        try{EventLoop.wrap(()->{throw sample;}).run();throw new IllegalStateException("worker failure swallowed");}
        catch(AssertionError actual){check(actual==sample,"worker failure propagates visibly");}
        EventLoop.clear();
        AtomicInteger routeReads=new AtomicInteger();WorldPoint safe=new WorldPoint(3200,3200,0),unsafe=new WorldPoint(3200,3600,0);
        java.util.function.Predicate<WorldPoint> wild=w->{routeReads.incrementAndGet();return w.equals(unsafe);};
        List<WorldPoint> route=new ArrayList<>(Collections.nCopies(100,safe));
        for(int i=0;i<10;i++)check(RouteSafety.routeSafe(route,wild),"cached safe route");
        check(routeReads.get()==100,"unchanged route predicate calls");
        route.set(99,unsafe);check(!RouteSafety.routeSafe(route,wild),"mutated route invalidates safety");
        check(routeReads.get()==200,"mutation rechecked");
        StateChanges.SESSION.changed();check(!RouteSafety.routeSafe(route,wild) && routeReads.get()==300,"route session invalidation");
        RouteSafety.clear();
        AtomicInteger enums=new AtomicInteger(),structs=new AtomicInteger(),category=new AtomicInteger(1);
        EnumComposition all=stub(EnumComposition.class,Map.of("getIntValue",99));
        EnumComposition styles=stub(EnumComposition.class,Map.of("getIntVals",new int[]{1,2,3,4}));
        StructComposition struct=stub(StructComposition.class,Map.of("getStringValue","Accurate"));
        Client client=(Client)Proxy.newProxyInstance(Client.class.getClassLoader(),new Class<?>[]{Client.class},(p,m,a)->{
            switch(m.getName()){
                case "getVarbitValue":return category.get();
                case "getEnum":enums.incrementAndGet();return ((Integer)a[0])==EnumID.WEAPON_STYLES?all:styles;
                case "getStructComposition":structs.incrementAndGet();return struct;
                default:throw new AssertionError(m.getName());
            }
        });
        Class<?> combatStyle=Class.forName("net.runelite.client.plugins.microbot.accountstarter.run.CombatStyle");
        var types=combatStyle.getDeclaredMethod("types",Client.class);types.setAccessible(true);
        for(int i=0;i<10;i++)check(((String[])types.invoke(null,client)).length==4,"style lookup");
        check(enums.get()==2&&structs.get()==4,"style definitions reused");
        category.set(2);types.invoke(null,client);check(enums.get()==4&&structs.get()==8,"weapon category invalidates style lookup");
        StateChanges.SESSION.changed();types.invoke(null,client);check(enums.get()==6&&structs.get()==12,"style session invalidation");
        Performance.enabled(false);check(Performance.LOOP.begin()==0,"diagnostics disabled fast path");
        System.out.println("PASS: matching descriptor/config version 1.1.8; 23 runes and Energy potion(3)/(4), preserved loot rules; bank mode, noted item and pending transaction tests.");
        System.out.println("PASS: fixed-delay worker (20/20 invocations), tick baseline recovery, fatal-error propagation, route validation (1000 -> 100 predicate calls), style definitions (60 -> 6 enum/struct lookups), session invalidation and diagnostics fast path.");
    }
    private static void questProgressChecks() {
        final int[] stages={0,0,1,2,3,4,4,4,5,5,5,6,6,6,7,7};
        final int[] routes={0,0,0,2,1,0,0,3,3,0,4,4,0,5,5,0};
        for(int p=0;p<=30;p+=2) {
            int state=net.runelite.client.plugins.microbot.accountstarter.run.QuestProgress.encode(p,0);
            check(net.runelite.client.plugins.microbot.accountstarter.run.QuestProgress.stage(state)==stages[p/2],"quest stage "+p);
            check(net.runelite.client.plugins.microbot.accountstarter.run.QuestProgress.route(state)==routes[p/2],"quest route "+p);
        }
        int early=net.runelite.client.plugins.microbot.accountstarter.run.QuestProgress.encode(6,net.runelite.api.gameval.NpcID.MBA_MUDFOOT_FOLLOWER);
        check(net.runelite.client.plugins.microbot.accountstarter.run.QuestProgress.route(early)==0,"initial follower present");
        for(int p:new int[]{16,22,28}) {
            int following=net.runelite.client.plugins.microbot.accountstarter.run.QuestProgress.encode(p,net.runelite.api.gameval.NpcID.MBA_MUDFOOT_FOLLOWER_SPEAR);
            check(net.runelite.client.plugins.microbot.accountstarter.run.QuestProgress.route(following)==0,"follower recovery complete "+p);
            check(net.runelite.client.plugins.microbot.accountstarter.run.QuestProgress.lootStage(following)>0,"previous outlaw loot retained "+p);
        }
        check(net.runelite.client.plugins.microbot.accountstarter.run.QuestProgress.encode(9,0)==-1,"unknown intermediate progress");
        check(net.runelite.client.plugins.microbot.accountstarter.run.QuestProgress.encode(32,0)==-1,"completion handled by QuestState");
        check(net.runelite.api.gameval.VarbitID.MBA==16779,"quest progress varbit");
        System.out.println("PASS: all 16 published quest stages, 16 no-follower routes, 4 follower-present routes, post-fight loot preservation, unknown-state safety and MBA varbit ID.");
    }
    static void recoveryLootChecks() throws Exception {
        var r = new net.runelite.client.plugins.microbot.accountstarter.run.RecoveryLoot();
        Class<?> type = r.getClass();
        int[] arrows = {882,884,886,888,890,892,9706};
        int cases = 0;
        for (int id : new int[]{882,884,886,888,890,892,9706,526,532,995,556,3008}) {
            for (int mask=0; mask<64; mask++) {
                boolean owned=(mask&1)!=0, member=(mask&2)!=0, reachable=(mask&4)!=0, fits=(mask&8)!=0, a=(mask&16)!=0, b=(mask&32)!=0;
                boolean arrow=java.util.Arrays.stream(arrows).anyMatch(x->x==id);
                boolean expected=owned && !member && reachable && fits && ((arrow&&a)||((id==526||id==532)&&b));
                check(net.runelite.client.plugins.microbot.accountstarter.run.RecoveryLoot.eligible(id,1,owned,member,reachable,fits,a,b)==expected,"recovery eligibility "+id+" "+mask);
                cases++;
            }
        }
        check(!net.runelite.client.plugins.microbot.accountstarter.run.RecoveryLoot.eligible(882,0,true,false,true,true,true,true),"zero quantity");
        check(net.runelite.client.plugins.microbot.accountstarter.run.RecoveryLoot.priority(882,15)<net.runelite.client.plugins.microbot.accountstarter.run.RecoveryLoot.priority(526,0),"arrow priority");
        check(net.runelite.client.plugins.microbot.accountstarter.run.RecoveryLoot.mayRetry(1,1,1),"retry once");
        check(!net.runelite.client.plugins.microbot.accountstarter.run.RecoveryLoot.mayRetry(2,1,1),"same stack bounded");
        check(net.runelite.client.plugins.microbot.accountstarter.run.RecoveryLoot.mayRetry(2,1,2),"changed stack eligible");
        // Same ID/tile but new native object must not inherit another object's failed attempts.
        var retry = type.getDeclaredMethod("retry",net.runelite.client.plugins.microbot.api.tileitem.models.Rs2TileItemModel.class);
        var fail = type.getDeclaredMethod("failure",net.runelite.client.plugins.microbot.api.tileitem.models.Rs2TileItemModel.class);
        retry.setAccessible(true);fail.setAccessible(true);
        Map<String,Object> fields=new HashMap<>();fields.put("getId",526);fields.put("getQuantity",1);fields.put("getOwnership",net.runelite.api.TileItem.OWNERSHIP_SELF);
        net.runelite.api.Tile tile=stub(net.runelite.api.Tile.class,Map.of("getWorldLocation",new net.runelite.api.coords.WorldPoint(3200,3200,0)));
        var first = new net.runelite.client.plugins.microbot.api.tileitem.models.Rs2TileItemModel(tile,stub(net.runelite.api.TileItem.class,fields));
        var second = new net.runelite.client.plugins.microbot.api.tileitem.models.Rs2TileItemModel(tile,stub(net.runelite.api.TileItem.class,new HashMap<>(fields)));
        check(first.isOwned(),"native ownership SELF");
        fail.invoke(r,first);check((Boolean)retry.invoke(r,first),"one failure still eligible");
        fail.invoke(r,first);check(!(Boolean)retry.invoke(r,first),"two failures suppressed");
        check((Boolean)retry.invoke(r,second),"distinct bone on same tile eligible");
        fields.put("getQuantity",2);check((Boolean)retry.invoke(r,first),"quantity change re-enables stack");
        fields.put("getOwnership",net.runelite.api.TileItem.OWNERSHIP_NONE);check(!first.isOwned(),"public arrows rejected");
        fields.put("getOwnership",net.runelite.api.TileItem.OWNERSHIP_OTHER);check(!first.isOwned(),"other players' arrows rejected");
        Choices c=Choices.from(Preset.EVERYTHING,Map.of(),false,false,false);
        check(!r.recover(AccountSnapshot.builder().build(),c,false,null,null),"disabled options do not read scene or dispatch");
        check(LootRules.takeOrdinary(995,1,c,false) && LootRules.takeOrdinary(556,1,c,false) && LootRules.takeOrdinary(3008,1,c,false),"ordinary loot preserved");
        check(!LootRules.takeOrdinary(882,1,c,true) && !LootRules.takeOrdinary(526,1,c,false),"no duplicate path for recovery loot");
        System.out.println("PASS: "+cases+" recovery eligibility combinations; priority, disabled fast path, native SELF ownership, bounded retries, same-tile replacement, quantity change and ordinary loot isolation.");
    }
    static void runeSupplyChecks() throws Exception {
        var fire=Rs2CombatSpells.FIRE_STRIKE;
        var wind=Rs2CombatSpells.WIND_STRIKE;
        var air=GearPlan.AIR;var mind=GearPlan.MIND;var fireRune=GearPlan.FIRE;
        var staff=Map.of(GearPlan.STAFF_FIRE,1);
        check(RuneSupply.required(fire,staff).equals(Map.of(air,2,mind,1)),"fire staff supplies fire runes");
        check(RuneSupply.required(fire,Map.of()).equals(Map.of(air,2,mind,1,fireRune,3)),"fire strike without elemental staff");
        check(RuneSupply.required(wind,Map.of(GearPlan.STAFF_AIR,1)).equals(Map.of(mind,1)),"air staff supplies air");
        for(int i=0;i<12;i++) {
            var inv=Map.of(air,i*2,mind,i);
            check(RuneSupply.casts(fire,staff,inv)==i,"cast threshold "+i);
        }
        AccountSnapshot one=AccountSnapshot.builder().levels(Map.of(Skill.MAGIC,13)).equipment(staff)
            .inventory(Map.of(air,2,mind,1)).bank(Map.of(air,5000,mind,3000,fireRune,2000,GearPlan.EARTH,1000)).bankKnown(true).build();
        check(RuneSupply.select(one,fire,wind)==fire,"keep active spell at one cast");
        var other=new Need("food",Set.of(315),1,null,315,"food");
        var planned=new Need("runes",Set.of(GearPlan.EARTH),100,null,GearPlan.EARTH,"earth");
        var needs=RuneSupply.activeNeeds(List.of(other,planned),one,fire);
        check(needs.contains(other)&&!needs.contains(planned),"active rune requirements replace only planned runes");
        check(RuneSupply.stackIds(needs).equals(Set.of(air,mind)),"full stacks only for active spell, staff and unrelated runes excluded");
        check(RuneSupply.bankHasStack(one,RuneSupply.stackIds(needs)),"restock even when inventory has enough");
        var empty=one.toBuilder().inventory(Map.of(air,1,mind,1)).build();
        check(RuneSupply.casts(fire,staff,empty.getInventory())==0 && RuneSupply.canRestock(empty,fire),"incomplete cast triggers available bank");
        var exhausted=empty.toBuilder().bank(Map.of(fireRune,2000,GearPlan.EARTH,1000)).build();
        check(!RuneSupply.canRestock(exhausted,fire)&&!RuneSupply.bankHasStack(exhausted,Set.of(air,mind)),"unrelated stock cannot trigger rune restocking");
        var notes=one.toBuilder().notedInventory(Map.of(air,2)).build();
        check(RuneSupply.usableCasts(notes,fire,notes.getInventory())==0,"noted runes cannot cast");
        var knownEmpty=one.toBuilder().bank(Map.of()).build();
        check(!RuneSupply.bankHasStack(knownEmpty,Set.of(air,mind)),"empty bank does not cause repeated bank visits");
        check(RuneSupply.bankHasStack(knownEmpty.toBuilder().bankKnown(false).build(),Set.of(air,mind)),"unknown bank opened once");
        // Exercise the final compiled CombatActivity.supplies directly with an active spell, not just the helper.
        Choices c=Choices.from(Preset.EVERYTHING,Map.of(),false,false,false);
        var activity=new CombatActivity(ApTask.MAGIC_20,c,()->one,ApPace.draw(1),new Random(1),Habits.draw(1),1L,new java.util.concurrent.atomic.AtomicReference<>(),false);
        var active=CombatActivity.class.getDeclaredField("activeSpell");active.setAccessible(true);active.set(activity,fire);
        var style=CombatActivity.class.getDeclaredField("styleSet");style.setAccessible(true);style.setBoolean(activity,true);
        var supplies=CombatActivity.class.getDeclaredMethod("supplies",AccountSnapshot.class);supplies.setAccessible(true);
        for(int i=1;i<10;i++) check(supplies.invoke(activity,one.toBuilder().inventory(Map.of(air,i*2,mind,i)).build())==null,"compiled supply gate retains "+i+" casts");
        check(((Outcome)supplies.invoke(activity,empty)).getKind()==Outcome.Kind.CONTINUE,"compiled zero-cast gate initiates restock");
        var kitField=CombatActivity.class.getDeclaredField("kit");kitField.setAccessible(true);
        var preferred=Kit.class.getDeclaredField("preferredSpell");preferred.setAccessible(true);
        check(preferred.get(kitField.get(activity))==fire,"compiled bank method carries active spell to Kit");
        check(((Outcome)supplies.invoke(activity,exhausted)).isReplan(),"empty required bank returns to acquisition planner");
        System.out.println("PASS: rune costs and staff discounts, 12 cast-count cases, nine compiled low-stock supply cases, active spell preservation, full-stack IDs, note exclusion and empty-bank recovery.");
    }
    public static void main(String[] args)throws Exception {
        runeSupplyChecks();
        recoveryLootChecks();
        npcChecks();
        cacheChecks();
        sceneChecks();
        rankingChecks();
        pendingChecks();
        focusTransactions();
        consolidatedChecks();
        questProgressChecks();
        String[] labels={"Stab","Slash","Lunge","Block"}, types={"Accurate","Aggressive","Aggressive","Defensive"};
        check(net.runelite.client.plugins.microbot.accountstarter.run.CombatStyle.stabIndex(labels,types,Set.of())==0,"exact Stab");
        check(net.runelite.client.plugins.microbot.accountstarter.run.CombatStyle.stabIndex(labels,types,Set.of(Skill.ATTACK))==-1,"protected Attack blocks Stab");
        check(net.runelite.client.plugins.microbot.accountstarter.run.CombatStyle.stabIndex(new String[]{"Slash","Stab"},new String[]{"Accurate","Aggressive"},Set.of())==1,"Stab not hardcoded index");
        check(net.runelite.client.plugins.microbot.accountstarter.run.CombatStyle.stabIndex(new String[]{"Slash"},new String[]{"Accurate"},Set.of())==-1,"no fallback to Slash");
        System.out.println("PASS: exact Stab selection, nonzero index, protected XP and no Slash fallback.");
        check(net.runelite.client.plugins.microbot.accountstarter.run.WarriorPreparation.required(22*4+2),"warrior travel preparation");
        check(net.runelite.client.plugins.microbot.accountstarter.run.WarriorPreparation.required(24*4),"warrior resume preparation");
        check(!net.runelite.client.plugins.microbot.accountstarter.run.WarriorPreparation.required(20*4),"mage unchanged");
        check(!net.runelite.client.plugins.microbot.accountstarter.run.WarriorPreparation.required(26*4),"post fight unchanged");
        for (net.runelite.api.EquipmentInventorySlot slot : net.runelite.api.EquipmentInventorySlot.values()) {
            boolean armour = slot != net.runelite.api.EquipmentInventorySlot.WEAPON && slot != net.runelite.api.EquipmentInventorySlot.AMMO;
            check(net.runelite.client.plugins.microbot.accountstarter.run.WarriorPreparation.negativeArmour(slot.getSlotIdx(),-1)==armour,"negative magic bonus "+slot);
            check(!net.runelite.client.plugins.microbot.accountstarter.run.WarriorPreparation.negativeArmour(slot.getSlotIdx(),0),"neutral kept");
            check(!net.runelite.client.plugins.microbot.accountstarter.run.WarriorPreparation.negativeArmour(slot.getSlotIdx(),1),"positive kept");
        }
        System.out.println("PASS: warrior stage gating and magic attack equipment filtering.");
        Class<?> lamp=net.runelite.client.plugins.microbot.accountstarter.run.LampActivity.class;
        java.lang.reflect.Method component=lamp.getMethod("component",Skill.class);
        Map<Skill,Integer> rewardWidgets=Map.of(Skill.ATTACK,15728642,Skill.STRENGTH,15728643,Skill.RANGED,15728644,Skill.MAGIC,15728645,Skill.DEFENCE,15728646,Skill.HITPOINTS,15728648,Skill.PRAYER,15728649,Skill.MINING,15728657,Skill.FISHING,15728659,Skill.WOODCUTTING,15728662);
        for (var entry:rewardWidgets.entrySet()) check(component.invoke(null,entry.getKey()).equals(entry.getValue()),"lamp widget "+entry.getKey());
        var rub=lamp.getMethod("canRub",boolean.class,boolean.class,boolean.class,int.class);
        for(int mask=0;mask<8;mask++) for(int tries=0;tries<4;tries++)
            check(rub.invoke(null,(mask&1)!=0,(mask&2)!=0,(mask&4)!=0,tries).equals(mask==0&&tries<2),"lamp rub gate");
        var award=lamp.getMethod("awardVerified",int.class,int.class,int.class,int.class,int.class);
        check(award.invoke(null,ApTask.QUEST_LAMP_ID,100,600,4,3).equals(true),"antique lamp consumed +500 XP");
        check(award.invoke(null,ApTask.QUEST_LAMP_ID,100,100,4,3).equals(false),"consumed without chosen XP");
        check(award.invoke(null,ApTask.QUEST_LAMP_ID,100,600,4,4).equals(false),"XP without lamp consumption");
        check(award.invoke(null,ApTask.QUEST_LAMP_ID,100,599,4,3).equals(false),"insufficient XP");
        check(award.invoke(null,ApTask.LAMP_ID,100,250,1,0).equals(true),"gatherer lamp consumed +150 XP");
        System.out.println("PASS: 10 live-client reward widget IDs, 32 synthetic rub-gate cases and 5 XP/inventory confirmation cases.");
        int count=0;
        try(JarFile jar=new JarFile(args[0])) {
            for(var entries=jar.entries();entries.hasMoreElements();) {
                var e=entries.nextElement();String n=e.getName();
                if(n.startsWith("net/runelite/client/plugins/microbot/accountstarter/")&&n.endsWith(".class")) {
                    Class<?> type=Class.forName(n.substring(0,n.length()-6).replace('/','.'),false,Verify.class.getClassLoader());
                    check(java.nio.file.Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()).toRealPath().equals(java.nio.file.Path.of(args[0]).toRealPath()), "class loaded from final JAR: " + n);
                    type.getDeclaredConstructors(); type.getDeclaredMethods(); type.getDeclaredFields(); count++;
                }
            }
        }
        check(AccountStarterPlugin.class.getAnnotation(PluginDescriptor.class).version().equals("1.1.8"),"version");
        Choices c=Choices.from(Preset.EVERYTHING,Map.of(),false,false,false);
        check(LootRules.take(ItemID.FEATHER,5,c,false),"feathers");
        check(!LootRules.take(ItemID.FEATHER,0,c,false),"zero feathers");
        check(!LootRules.take(ItemID.BONES,1,c,false),"bones disabled");
        check(!FocusPlan.needed(ApTask.FISHING_5,1,1,1),"gatherer focused");
        check(FocusPlan.needed(ApTask.FISHING_5,0,1,1),"wrong path");
        check(FocusPlan.needed(ApTask.MINING_5,1,1,1),"wrong gatherer task");
        Path dir=Files.createTempDirectory("accountstarter-test-");
        AccountPersonality a=AccountPersonality.load(dir,1234L),b=AccountPersonality.load(dir,1234L);
        check(a.persistent()&&a.key().equals(b.key())&&a.seedFor("habits")==b.seedFor("habits"),"persistent personality");
        Files.writeString(dir.resolve("personality").resolve(a.key()+".json"),"{invalid");
        AccountPersonality bad=AccountPersonality.load(dir,1234L);
        check(!bad.persistent()&&a.key().equals(bad.key()),"corrupt personality preserves account key");
        check(AccountPersonality.load(dir,1234L).key().equals(a.key()),"recovery retains key");
        try(var paths=Files.walk(dir)){for(Path p:paths.sorted(Comparator.reverseOrder()).toArray(Path[]::new))Files.deleteIfExists(p);}
        System.out.println("PASS: "+count+" plugin classes loaded; descriptor, feather rules, focus mapping and personality continuity checks passed.");
    }
}
