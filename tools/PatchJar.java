import java.nio.file.*;
import java.util.*;
import java.util.jar.JarFile;
import jdk.internal.org.objectweb.asm.*;
import jdk.internal.org.objectweb.asm.tree.*;

/** Offline integration for the exact v1.0.2 base JAR; no ASM dependency in the delivered plugin. */
public final class PatchJar implements Opcodes {
    private static final String P = "net/runelite/client/plugins/microbot/accountstarter/";
    private static final String M = "net/runelite/client/plugins/microbot/";
    private static final String W = "Lnet/runelite/api/coords/WorldPoint;";
    private static final String TASK = "L" + P + "model/ApTask;";
    private static final String DEC = "L" + P + "logic/Decision;";
    private static final String OUT = P + "run/Outcome";
    private static final String KIND = OUT + "$Kind";
    private static final String SCRIPT = P + "AccountStarterScript";
    private static final String GATHER = P + "run/GatherActivity";
    private static final String COMBAT = P + "run/CombatActivity";
    private static final String WATCHDOG = P + "run/Watchdogs";
    private static final String READER = P + "run/SnapshotReader";
    private static final String CHANGES = P + "StateChanges";
    private static final String OVERLAY = P + "AccountStarterOverlay";
    private static final String VIEW = "L" + P + "logic/PanelModel$View;";
    private static final String OBJECT = M + "api/tileobject/models/Rs2TileObjectModel";
    private static final String NPC = "L" + M + "api/npc/models/Rs2NpcModel;";
    private static final String SUPPORT = P + "PatchSupport";
    private static final String PLAYER = M + "util/player/Rs2Player";
    private static final String CONFIG = P + "AccountStarterConfig";
    private static final String PENDING = P + "PendingAction";
    private static final String PD = "L" + PENDING + ";";
    private static final String ACT = "L" + P + "run/Activity;";

    private static void require(boolean value, String message) { if (!value) throw new IllegalStateException(message); }
    private static MethodNode method(ClassNode c, String name) {
        return c.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow(() -> new IllegalStateException(c.name + "." + name));
    }
    private static AbstractInsnNode prev(AbstractInsnNode n) {
        do { n = n.getPrevious(); } while (n != null && n.getOpcode() < 0); return n;
    }
    private static AbstractInsnNode next(AbstractInsnNode n) {
        do { n = n.getNext(); } while (n != null && n.getOpcode() < 0); return n;
    }
    private static boolean call(AbstractInsnNode n, String owner, String name) {
        return n instanceof MethodInsnNode && ((MethodInsnNode)n).owner.equals(owner) && ((MethodInsnNode)n).name.equals(name);
    }
    private static boolean field(AbstractInsnNode n, int op, String name) {
        return n instanceof FieldInsnNode && n.getOpcode() == op && ((FieldInsnNode)n).name.equals(name);
    }
    private static InsnList ins(AbstractInsnNode... nodes) { InsnList l = new InsnList(); for (AbstractInsnNode n : nodes) l.add(n); return l; }
    private static VarInsnNode a(int i) { return new VarInsnNode(ALOAD, i); }
    private static InsnNode op(int i) { return new InsnNode(i); }
    private static FieldInsnNode get(String o,String n,String d) { return new FieldInsnNode(GETFIELD,o,n,d); }
    private static FieldInsnNode put(String o,String n,String d) { return new FieldInsnNode(PUTFIELD,o,n,d); }
    private static MethodInsnNode virt(String o,String n,String d) { return new MethodInsnNode(INVOKEVIRTUAL,o,n,d,false); }
    private static MethodInsnNode stat(String o,String n,String d) { return new MethodInsnNode(INVOKESTATIC,o,n,d,false); }
    private static MethodInsnNode iface(String o,String n,String d) { return new MethodInsnNode(INVOKEINTERFACE,o,n,d,true); }
    private static JumpInsnNode jump(int op,LabelNode l) { return new JumpInsnNode(op,l); }
    private static void body(MethodNode m, InsnList l) { m.instructions.clear(); m.instructions.add(l); m.tryCatchBlocks.clear(); m.localVariables = null; }
    private static void removeRange(MethodNode m, AbstractInsnNode first, AbstractInsnNode last) {
        for (AbstractInsnNode n=first;;) {
            AbstractInsnNode following=n.getNext(); m.instructions.remove(n);
            if(n==last) break; n=following;
        }
    }
    private static AbstractInsnNode uniqueCall(MethodNode m,String owner,String name) {
        List<AbstractInsnNode> found=new ArrayList<>();
        for(AbstractInsnNode n:m.instructions.toArray()) if(call(n,owner,name)) found.add(n);
        require(found.size()==1,m.name+": unexpected "+name+" count "+found.size());
        return found.get(0);
    }
    /** Drop the synchronous confirmation predicate, preserving the original click-success branch. */
    private static void deferConfirmation(MethodNode m,AbstractInsnNode clickBranch) {
        AbstractInsnNode wait=uniqueCall(m,M+"util/Global","sleepUntil");
        require(clickBranch.getOpcode()==IFEQ && next(wait).getOpcode()==IFEQ,"confirmation branch mismatch: "+m.name);
        removeRange(m,next(clickBranch),next(wait));
    }
    private static void patchPendingCombat(ClassNode c) {
        c.fields.add(new FieldNode(ACC_PRIVATE,"pendingAttack",PD,null,null));
        c.fields.add(new FieldNode(ACC_PRIVATE,"pendingLoot",PD,null,null));
        c.fields.add(new FieldNode(ACC_PRIVATE,"lootBefore","I",null,null));
        MethodNode attack=method(c,"attack");
        AbstractInsnNode click=uniqueCall(attack,M+"api/npc/models/Rs2NpcModel","click");
        deferConfirmation(attack,next(click));
        int pendingSlot=attack.maxLocals;
        AbstractInsnNode location=uniqueCall(attack,M+"api/npc/models/Rs2NpcModel","getWorldLocation");
        attack.instructions.insert(location,ins(op(DUP),a(0),op(SWAP),put(COMBAT,"lastTargetTile",W)));
        // Record the start before dispatch so a very fast interaction event is not lost.
        attack.instructions.insertBefore(prev(prev(click)),ins(a(7),new VarInsnNode(ILOAD,10),stat(PENDING,"forDistance","(Ljava/lang/Object;I)"+PD),new VarInsnNode(ASTORE,pendingSlot)));
        AbstractInsnNode assign=Arrays.stream(attack.instructions.toArray()).filter(n->field(n,PUTFIELD,"target")).findFirst().orElseThrow();
        attack.instructions.insert(assign,ins(a(0),a(pendingSlot),put(COMBAT,"pendingAttack",PD)));
        c.methods.removeIf(m->m.name.equals("lambda$attack$5"));
        MethodNode resolve=new MethodNode(ACC_PRIVATE,"resolveAttack","(J)L"+OUT+";",null,null);
        LabelNode noPending=new LabelNode(),notWaiting=new LabelNode(),notConfirmed=new LabelNode(),cancelled=new LabelNode();
        resolve.instructions.add(ins(a(0),get(COMBAT,"pendingAttack",PD),jump(IFNULL,noPending),
            a(0),get(COMBAT,"pendingAttack",PD),stat(SUPPORT,"pendingAttackStatus","("+PD+")I"),new VarInsnNode(ISTORE,3),
            new VarInsnNode(ILOAD,3),jump(IFNE,notWaiting),stat(OUT,"cont","()L"+OUT+";"),op(ARETURN),notWaiting,
            a(0),op(ACONST_NULL),put(COMBAT,"pendingAttack",PD),new VarInsnNode(ILOAD,3),op(ICONST_1),jump(IF_ICMPNE,notConfirmed),
            a(0),new VarInsnNode(LLOAD,1),put(COMBAT,"lastBusyAt","J"),a(0),new VarInsnNode(LLOAD,1),put(COMBAT,"fightSince","J"),jump(GOTO,noPending),
            notConfirmed,a(0),get(COMBAT,"target",NPC),new VarInsnNode(ASTORE,4),a(0),op(ACONST_NULL),put(COMBAT,"target",NPC),
            new VarInsnNode(ILOAD,3),new IntInsnNode(BIPUSH,-2),jump(IF_ICMPNE,cancelled),a(4),jump(IFNULL,cancelled),
            a(0),get(COMBAT,"refused","Ljava/util/Set;"),a(4),virt(M+"api/npc/models/Rs2NpcModel","getIndex","()I"),stat("java/lang/Integer","valueOf","(I)Ljava/lang/Integer;"),iface("java/util/Set","add","(Ljava/lang/Object;)Z"),op(POP),
            a(0),new LdcInsnNode("attack confirmation timed out"),virt(COMBAT,"fail","(Ljava/lang/String;)L"+OUT+";"),op(ARETURN),
            cancelled,stat(OUT,"cont","()L"+OUT+";"),op(ARETURN),noPending,op(ACONST_NULL),op(ARETURN)));
        c.methods.add(resolve);
        MethodNode fighting=method(c,"fighting");
        AbstractInsnNode loc=uniqueCall(fighting,M+"api/npc/models/Rs2NpcModel","getWorldLocation");
        LabelNode active=new LabelNode();
        // Insert before the shared destination label of the style/ammunition checks.
        AbstractInsnNode start=prev(prev(loc));
        fighting.instructions.insertBefore(start,ins(a(0),new VarInsnNode(LLOAD,2),virt(COMBAT,"resolveAttack","(J)L"+OUT+";"),op(DUP),jump(IFNULL,active),op(ARETURN),active,op(POP)));
        // Drop any obsolete pending attack whenever another path clears the target.
        for(MethodNode m:c.methods) for(AbstractInsnNode n:m.instructions.toArray())
            if(field(n,PUTFIELD,"target") && prev(n).getOpcode()==ACONST_NULL)
                m.instructions.insert(n,ins(a(0),op(ACONST_NULL),put(COMBAT,"pendingAttack",PD)));
        MethodNode loot=method(c,"loot");
        AbstractInsnNode query=uniqueCall(loot,M+"api/tileitem/Rs2TileItemCache","query");
        String itemQuery=M+"api/tileitem/Rs2TileItemQueryable";
        loot.instructions.insert(query,ins(virt(itemQuery,"fromWorldView","()L"+M+"api/IEntityQueryable;"),new TypeInsnNode(CHECKCAST,itemQuery)));
        AbstractInsnNode pickup=uniqueCall(loot,M+"api/tileitem/models/Rs2TileItemModel","pickup");
        AbstractInsnNode branch=next(pickup),wait=uniqueCall(loot,M+"util/Global","sleepUntil");
        require(branch.getOpcode()==IFEQ && next(wait).getOpcode()==POP,"loot confirmation mismatch");
        AbstractInsnNode tail=next(wait);
        loot.instructions.insertBefore(next(branch),ins(a(0),new TypeInsnNode(NEW,PENDING),op(DUP),new VarInsnNode(ILOAD,8),stat("java/lang/Integer","valueOf","(I)Ljava/lang/Integer;"),new IntInsnNode(SIPUSH,3000),new MethodInsnNode(INVOKESPECIAL,PENDING,"<init>","(Ljava/lang/Object;I)V",false),put(COMBAT,"pendingLoot",PD),
            a(0),new VarInsnNode(ILOAD,9),put(COMBAT,"lootBefore","I")));
        // Original load of the item ID follows the new instructions.
        AbstractInsnNode original=prev(prev(prev(prev(prev(tail)))));
        require(original instanceof VarInsnNode && ((VarInsnNode)original).var==8,"loot predicate anchor mismatch");
        removeRange(loot,original,tail);
        c.methods.removeIf(m->m.name.startsWith("lambda$loot$") && m.desc.equals("(II)Z"));
        // Same revision and no eligible item: don't repeat the identical scan until state changes.
        int negative=0;
        for(AbstractInsnNode n:loot.instructions.toArray()) if(field(n,GETFIELD,"lootPicks") && next(n).getOpcode()==IFNE && next(next(n)).getOpcode()==ICONST_1) {
            // Reuse the revision local assigned by the v1.0.5 loot patch.
            AbstractInsnNode rev=uniqueCall(loot,CHANGES,"revision");
            int slot=((VarInsnNode)next(rev)).var;
            loot.instructions.insertBefore(next(next(n)),ins(a(0),new VarInsnNode(LLOAD,slot),put(COMBAT,"emptyLootRevision","J")));negative++;
        }
        require(negative==1,"no-eligible loot branch mismatch");
        MethodNode run=method(c,"run");
        AbstractInsnNode lootGate=Arrays.stream(run.instructions.toArray()).filter(n->field(n,GETFIELD,"lootUntil")).findFirst().orElseThrow();
        LabelNode noLoot=new LabelNode(),clearLoot=new LabelNode();
        run.instructions.insertBefore(prev(lootGate),ins(a(0),get(COMBAT,"pendingLoot",PD),jump(IFNULL,noLoot),
            a(0),get(COMBAT,"pendingLoot",PD),a(0),get(COMBAT,"lootBefore","I"),stat(SUPPORT,"lootPending","("+PD+"I)Z"),jump(IFEQ,clearLoot),
            stat(OUT,"cont","()L"+OUT+";"),op(ARETURN),clearLoot,a(0),op(ACONST_NULL),put(COMBAT,"pendingLoot",PD),noLoot));
    }
    private static void patchPendingGather(ClassNode c) {
        c.fields.add(new FieldNode(ACC_PRIVATE,"pendingGather",PD,null,null));
        MethodNode started=method(c,"started");
        AbstractInsnNode clickBranch=Arrays.stream(started.instructions.toArray()).filter(n->n.getOpcode()==IFEQ).findFirst().orElseThrow();
        deferConfirmation(started,clickBranch);
        AbstractInsnNode success=Arrays.stream(started.instructions.toArray()).filter(n->field(n,PUTFIELD,"failures")).findFirst().orElseThrow();
        // Set the pending action instead of resetting failures until startup is observed.
        started.instructions.insertBefore(prev(prev(success)),ins(a(0),a(2),new VarInsnNode(ILOAD,4),stat(PENDING,"forDistance","(Ljava/lang/Object;I)"+PD),put(GATHER,"pendingGather",PD)));
        removeRange(started,prev(prev(success)),success);
        MethodNode resolve=new MethodNode(ACC_PRIVATE,"resolveGather","(L"+P+"logic/AccountSnapshot;)L"+OUT+";",null,null);
        LabelNode noPending=new LabelNode(),valid=new LabelNode(),notStarted=new LabelNode(),timeout=new LabelNode();
        resolve.instructions.add(ins(a(0),get(GATHER,"pendingGather",PD),jump(IFNULL,noPending),
            a(0),get(GATHER,"pendingGather",PD),virt(PENDING,"valid","()Z"),jump(IFNE,valid),
            a(0),op(ACONST_NULL),put(GATHER,"pendingGather",PD),a(0),op(ACONST_NULL),put(GATHER,"resourceTile",W),stat(OUT,"cont","()L"+OUT+";"),op(ARETURN),valid,
            a(0),virt(GATHER,"startedOrDepleted","()Z"),jump(IFEQ,notStarted),a(0),op(ACONST_NULL),put(GATHER,"pendingGather",PD),a(0),op(ICONST_0),put(GATHER,"failures","I"),jump(GOTO,noPending),notStarted,
            a(0),get(GATHER,"pendingGather",PD),virt(PENDING,"expired","()Z"),jump(IFNE,timeout),stat(OUT,"cont","()L"+OUT+";"),op(ARETURN),timeout,
            a(0),get(GATHER,"pendingGather",PD),get(PENDING,"target","Ljava/lang/Object;"),new TypeInsnNode(CHECKCAST,"net/runelite/api/coords/WorldPoint"),new VarInsnNode(ASTORE,2),
            a(0),op(ACONST_NULL),put(GATHER,"pendingGather",PD),a(0),op(ACONST_NULL),put(GATHER,"resourceTile",W),
            a(0),op(ICONST_0),a(2),a(1),virt(GATHER,"started","(Z"+W+"L"+P+"logic/AccountSnapshot;)L"+OUT+";"),op(ARETURN),noPending,op(ACONST_NULL),op(ARETURN)));
        c.methods.add(resolve);
        MethodNode tick=method(c,"tick");
        AbstractInsnNode gate=uniqueCall(tick,GATHER,"resourceDepleted");
        LabelNode ready=new LabelNode();
        tick.instructions.insertBefore(prev(gate),ins(a(0),a(1),virt(GATHER,"resolveGather","(L"+P+"logic/AccountSnapshot;)L"+OUT+";"),op(DUP),jump(IFNULL,ready),op(ARETURN),ready,op(POP)));
        // Find the ALOAD starting the fightBack argument sequence by walking back to the null test.
        AbstractInsnNode onUs=uniqueCall(tick,P+"run/Attackers","onUs");
        AbstractInsnNode store=next(onUs),test=next(next(store));
        require(store.getOpcode()==ASTORE && test.getOpcode()==IFNULL,"gather attacker branch mismatch");
        tick.instructions.insert(test,ins(a(0),op(ACONST_NULL),put(GATHER,"pendingGather",PD),a(0),op(ACONST_NULL),put(GATHER,"resourceTile",W)));
    }
    private static void patchCombat(ClassNode c) {
        body(method(c,"busy"), ins(stat(SUPPORT,"combatBusy","()Z"),op(IRETURN)));
        body(method(c,"freeTargets"), ins(new VarInsnNode(ILOAD,1),a(2),a(0),get(COMBAT,"spot","L"+P+"logic/Spot;"),
            a(0),get(COMBAT,"refused","Ljava/util/Set;"),stat(SUPPORT,"freeTargets","(ILjava/util/Set;L"+P+"logic/Spot;Ljava/util/Set;)Ljava/util/List;"),op(ARETURN)));
        c.methods.removeIf(m -> m.name.equals("notTaken") || m.name.equals("othersTargets") || m.name.startsWith("lambda$notTaken$")
                || m.name.startsWith("lambda$othersTargets$") || m.name.startsWith("lambda$freeTargets$"));
        c.fields.add(new FieldNode(ACC_PRIVATE,"emptyLootRevision","J",null,null));
        MethodNode f = method(c,"fighting"); int delay = 0;
        FieldInsnNode last = null;
        for (AbstractInsnNode n : f.instructions.toArray()) {
            if (n instanceof LdcInsnNode && Long.valueOf(3000).equals(((LdcInsnNode)n).cst)) {
                f.instructions.set(n, stat(SUPPORT,"idleFightDelay","()J")); delay++;
            }
            if (field(n,PUTFIELD,"target")) last = (FieldInsnNode)n;
            if (field(n,GETFIELD,"lootTiles") && call(next(n),"java/util/Set","clear"))
                f.instructions.insertBefore(prev(n),ins(a(0),get(COMBAT,"lootSeen","Ljava/util/Set;"),iface("java/util/Set","clear","()V"),
                    a(0),op(LCONST_0),put(COMBAT,"emptyLootRevision","J")));
        }
        require(delay == 1 && last != null && call(next(last), OUT,"cont"),"unexpected combat idle structure");
        AbstractInsnNode lookup=Arrays.stream(f.instructions.toArray()).filter(n -> call(n,M+"Microbot","getRs2NpcCache")).findFirst().orElseThrow();
        AbstractInsnNode lookupStart=prev(prev(prev(prev(lookup))));
        require(lookupStart.getOpcode()==ALOAD && field(next(lookupStart),GETFIELD,"target"),"NPC lookup start mismatch");
        AbstractInsnNode health=lookup;
        while(health!=null && !call(health,M+"api/npc/models/Rs2NpcModel","getHealthRatio")) health=next(health);
        require(health!=null && next(health).getOpcode()==IFNE,"NPC health branch mismatch");
        JumpInsnNode lookupEnd=(JumpInsnNode)next(health);
        f.instructions.insertBefore(lookupStart,ins(a(0),get(COMBAT,"target",NPC),stat(SUPPORT,"targetEnded","("+NPC+")Z"),jump(IFEQ,lookupEnd.label)));
        for(AbstractInsnNode n=lookupStart;;) { AbstractInsnNode following=n.getNext(); f.instructions.remove(n); if(n==lookupEnd) break; n=following; }
        f.instructions.insert(last,ins(op(ACONST_NULL),op(ARETURN)));
        MethodNode attack = method(c,"attack");
        int checks = 0;
        for (AbstractInsnNode n : attack.instructions.toArray()) {
            if (call(n,M+"util/Global","sleep")) {
                // Local slot 7 is the selected NPC in the exact hashed base JAR.
                LabelNode allowed = new LabelNode();
                attack.instructions.insert(n, ins(a(7),stat(SUPPORT,"canAttack","("+NPC+")Z"),jump(IFNE,allowed),stat(OUT,"cont","()L"+OUT+";"),op(ARETURN),allowed));
                checks++;
            }
        }
        require(checks == 1,"unexpected attack reaction delay structure");
        // If another player took the NPC during the interaction wait, do not blacklist it or count a failure.
        int failed = 0;
        for (AbstractInsnNode n : attack.instructions.toArray()) {
            if (!field(n,GETFIELD,"refused") || !call(next(next(n)),M+"api/npc/models/Rs2NpcModel","getIndex")) continue;
            LabelNode stillAvailable = new LabelNode();
            attack.instructions.insertBefore(prev(n),ins(a(7),stat(SUPPORT,"canAttack","("+NPC+")Z"),jump(IFNE,stillAvailable),stat(OUT,"cont","()L"+OUT+";"),op(ARETURN),stillAvailable));
            failed++;
        }
        require(failed == 1,"unexpected attack failure structure");
        body(method(c,"lambda$attack$5"),ins(a(0),stat(SUPPORT,"attackConfirmed","("+NPC+")Z"),op(IRETURN)));
        MethodNode loot = method(c,"loot"); int changed = 0, scan = loot.maxLocals;
        AbstractInsnNode ownArrows = Arrays.stream(loot.instructions.toArray()).filter(n -> call(n,COMBAT,"ownArrows")).findFirst().orElseThrow();
        LabelNode scanNow = new LabelNode();
        loot.instructions.insertBefore(prev(prev(ownArrows)),ins(new FieldInsnNode(GETSTATIC,CHANGES,"LOOT","L"+CHANGES+";"),
            virt(CHANGES,"revision","()J"),new VarInsnNode(LSTORE,scan),a(0),get(COMBAT,"emptyLootRevision","J"),
            new VarInsnNode(LLOAD,scan),op(LCMP),jump(IFNE,scanNow),op(ICONST_1),op(IRETURN),scanNow));
        for (AbstractInsnNode n : loot.instructions.toArray()) {
            if (!call(n,"java/util/List","isEmpty")) continue;
            AbstractInsnNode branch = next(n), yes = next(branch), ret = next(yes);
            require(branch.getOpcode()==IFEQ && yes.getOpcode()==ICONST_1 && ret.getOpcode()==IRETURN,"unexpected empty loot branch");
            LabelNode wait = new LabelNode();
            loot.instructions.insertBefore(yes,ins(a(0),get(COMBAT,"lootPicks","I"),jump(IFEQ,wait),a(0),op(LCONST_0),put(COMBAT,"lootUntil","J"),op(ICONST_0),op(IRETURN),wait,
                a(0),new VarInsnNode(LLOAD,scan),put(COMBAT,"emptyLootRevision","J")));
            changed++; break;
        }
        require(changed == 1,"loot empty branch missing");
        patchPendingCombat(c);
        // Dedicated recovery bypasses the previous per-kill cap and tile restrictions.
        String recovery=P+"run/RecoveryLoot", recoveryDesc="L"+recovery+";", snapshot="L"+P+"logic/AccountSnapshot;";
        c.fields.add(new FieldNode(ACC_PRIVATE|ACC_FINAL,"recoveryLoot",recoveryDesc,null,null));
        MethodNode ctor=method(c,"<init>");
        for(AbstractInsnNode n:ctor.instructions.toArray()) if(n.getOpcode()==RETURN)
            ctor.instructions.insertBefore(n,ins(a(0),new TypeInsnNode(NEW,recovery),op(DUP),new MethodInsnNode(INVOKESPECIAL,recovery,"<init>","()V",false),put(COMBAT,"recoveryLoot",recoveryDesc)));
        MethodNode run=method(c,"run");
        AbstractInsnNode gate=Arrays.stream(run.instructions.toArray()).filter(n->field(n,GETFIELD,"lootUntil")).findFirst().orElseThrow();
        LabelNode ordinary=new LabelNode(),ret=new LabelNode();
        run.instructions.insertBefore(prev(gate),ins(a(0),get(COMBAT,"recoveryLoot",recoveryDesc),a(1),a(0),get(COMBAT,"choices","L"+P+"logic/Choices;"),
            a(0),get(COMBAT,"pickUpArrows","Z"),a(0),get(COMBAT,"pace","L"+P+"logic/ApPace;"),a(0),get(COMBAT,"random","Ljava/util/Random;"),
            virt(recovery,"recover","("+snapshot+"L"+P+"logic/Choices;ZL"+P+"logic/ApPace;Ljava/util/Random;)Z"),jump(IFEQ,ordinary),
            a(0),get(COMBAT,"lootUntil","J"),op(LCONST_0),op(LCMP),jump(IFLE,ret),a(0),new VarInsnNode(LLOAD,3),new LdcInsnNode(4800L),op(LADD),put(COMBAT,"lootUntil","J"),
            ret,stat(OUT,"cont","()L"+OUT+";"),op(ARETURN),ordinary));
        ((MethodInsnNode)uniqueCall(loot,P+"logic/LootRules","take")).name="takeOrdinary";
        body(method(c,"ownArrows"),ins(stat("java/util/Collections","emptySet","()Ljava/util/Set;"),op(ARETURN)));
        patchRuneSupply(c);

    }
    private static void patchRuneSupply(ClassNode c) {
        String snapshot="L"+P+"logic/AccountSnapshot;", spell="L"+M+"util/magic/Rs2CombatSpells;", helper=P+"run/RuneSupply", kit=P+"run/Kit";
        c.fields.add(new FieldNode(ACC_PRIVATE,"activeSpell",spell,null,null));
        MethodNode supplies=method(c,"supplies");
        int threshold=0;
        for(AbstractInsnNode n:supplies.instructions.toArray()) if(n instanceof IntInsnNode && n.getOpcode()==BIPUSH && ((IntInsnNode)n).operand==10) {
            supplies.instructions.set(n,op(ICONST_1));threshold++;
        }
        require(threshold==1,"magic supply threshold mismatch");
        // Keep the spell that was selected for autocast, including the last usable cast.
        MethodNode planned=method(c,"spell");planned.name="plannedSpell";
        MethodNode chosen=new MethodNode(ACC_PRIVATE,"spell","("+snapshot+")"+spell,null,null);
        LabelNode choose=new LabelNode();
        chosen.instructions.add(ins(a(0),get(COMBAT,"styleSet","Z"),jump(IFEQ,choose),a(0),get(COMBAT,"activeSpell",spell),jump(IFNULL,choose),a(0),get(COMBAT,"activeSpell",spell),op(ARETURN),choose,
            a(0),a(1),a(0),get(COMBAT,"activeSpell",spell),a(0),a(1),virt(COMBAT,"plannedSpell","("+snapshot+")"+spell),
            stat(helper,"select","("+snapshot+spell+spell+")"+spell),op(DUP_X1),put(COMBAT,"activeSpell",spell),op(ARETURN)));
        c.methods.add(chosen);
        body(method(c,"casts"),ins(a(1),a(0),a(1),virt(COMBAT,"spell","("+snapshot+")"+spell),a(2),
            stat(helper,"usableCasts","("+snapshot+spell+"Ljava/util/Map;)I"),op(IRETURN)));

        // Bank restocking uses the same selected spell, retaining the current staff where possible.
        MethodNode bank=method(c,"bank");
        AbstractInsnNode assign=Arrays.stream(bank.instructions.toArray()).filter(n->field(n,PUTFIELD,"kit")).findFirst().orElseThrow();
        bank.instructions.insert(assign,ins(a(0),get(COMBAT,"kit","L"+kit+";"),a(0),get(COMBAT,"activeSpell",spell),virt(kit,"preferSpell","("+spell+")V")));
    }
    private static void patchNeeds(ClassNode c) {
        MethodNode m=method(c,"lambda$runes$3"); int changed=0;
        for(AbstractInsnNode n:m.instructions.toArray()) if(n instanceof IntInsnNode && n.getOpcode()==BIPUSH && ((IntInsnNode)n).operand==10) {
            m.instructions.set(n,op(ICONST_1));changed++;
        }
        require(changed==1,"minimum rune supply mismatch");
    }
    private static void patchGather(ClassNode c) {
        c.fields.add(new FieldNode(ACC_PRIVATE,"resourceTile",W,null,null));
        c.fields.add(new FieldNode(ACC_PRIVATE,"resourceId","I",null,null));
        MethodNode depleted = new MethodNode(ACC_PRIVATE,"resourceDepleted","()Z",null,null);
        depleted.instructions.add(ins(a(0),get(GATHER,"resourceTile",W),a(0),get(GATHER,"resourceId","I"),stat(SUPPORT,"resourceDepleted","("+W+"I)Z"),op(IRETURN)));
        c.methods.add(depleted);
        MethodNode started = new MethodNode(ACC_PRIVATE,"startedOrDepleted","()Z",null,null);
        LabelNode check = new LabelNode();
        started.instructions.add(ins(a(0),virt(GATHER,"busy","()Z"),jump(IFEQ,check),op(ICONST_1),op(IRETURN),check,a(0),virt(GATHER,"resourceDepleted","()Z"),op(IRETURN)));
        c.methods.add(started);
        MethodNode tick = method(c,"tick"); AbstractInsnNode busy=null, reset=null;
        for (AbstractInsnNode n : tick.instructions.toArray()) {
            if (call(n,GATHER,"busy")) busy=prev(n);
            if (field(n,PUTFIELD,"idleSince") && prev(n).getOpcode()==LCONST_0) reset=prev(prev(n));
        }
        require(busy!=null && reset!=null && busy!=reset,"gather idle gates missing");
        LabelNode ready=new LabelNode(),normal=new LabelNode();
        tick.instructions.insertBefore(reset,ready);
        tick.instructions.insertBefore(busy,ins(a(0),virt(GATHER,"resourceDepleted","()Z"),jump(IFEQ,normal),a(0),op(ACONST_NULL),put(GATHER,"resourceTile",W),jump(GOTO,ready),normal));
        MethodNode gather=method(c,"gather"); int recorded=0;
        for (AbstractInsnNode n : gather.instructions.toArray()) {
            if (!call(n,OBJECT,"click") || !((MethodInsnNode)n).desc.equals("(Ljava/lang/String;)Z")) continue;
            AbstractInsnNode obj=prev(prev(n)); require(obj instanceof VarInsnNode && obj.getOpcode()==ALOAD,"object local missing");
            int v=((VarInsnNode)obj).var; LabelNode failed=new LabelNode(),done=new LabelNode();
            AbstractInsnNode reaction=prev(prev(obj));
            require(call(reaction,M+"util/Global","sleep"),"gather reaction anchor mismatch");
            LabelNode present=new LabelNode();
            gather.instructions.insert(reaction,ins(a(v),stat(SUPPORT,"canGather","(L"+OBJECT+";)Z"),jump(IFNE,present),stat(OUT,"cont","()L"+OUT+";"),op(ARETURN),present));
            gather.instructions.insert(n,ins(op(DUP),jump(IFEQ,failed),a(0),a(v),virt(OBJECT,"getId","()I"),put(GATHER,"resourceId","I"),a(0),a(v),virt(OBJECT,"getWorldLocation","()"+W),put(GATHER,"resourceTile",W),jump(GOTO,done),failed,a(0),op(ACONST_NULL),put(GATHER,"resourceTile",W),done));
            recorded++;
        }
        require(recorded==1,"resource click mismatch");
        int worldFilters=0;
        for(AbstractInsnNode n:gather.instructions.toArray()) if(n instanceof MethodInsnNode && ((MethodInsnNode)n).name.equals("query")) {
            MethodInsnNode q=(MethodInsnNode)n;
            if(q.owner.equals(M+"api/npc/Rs2NpcCache") || q.owner.equals(M+"api/tileobject/Rs2TileObjectCache")) {
                String type=q.desc.substring(3,q.desc.length()-1);
                gather.instructions.insert(n,ins(virt(type,"fromWorldView","()L"+M+"api/IEntityQueryable;"),new TypeInsnNode(CHECKCAST,type)));
                worldFilters++;
            }
        }
        require(worldFilters==2,"gather world-view query mismatch");
        int predicates=0;
        for (AbstractInsnNode n : method(c,"started").instructions.toArray()) if (n instanceof InvokeDynamicInsnNode) {
            InvokeDynamicInsnNode d=(InvokeDynamicInsnNode)n;
            for(int i=0;i<d.bsmArgs.length;i++) if(d.bsmArgs[i] instanceof Handle) {
                Handle h=(Handle)d.bsmArgs[i]; if(h.getOwner().equals(GATHER)&&h.getName().equals("busy")) {
                    d.bsmArgs[i]=new Handle(h.getTag(),GATHER,"startedOrDepleted",h.getDesc(),h.isInterface()); predicates++;
                }
            }
        }
        require(predicates==1,"resource startup predicate missing");
        patchPendingGather(c);
    }
    private static void patchScript(ClassNode c) {
        c.fields.add(new FieldNode(ACC_PRIVATE,"lastFocusAttempted",TASK,null,null));
        MethodNode activity=method(c,"activityFor"); int focusFields=0, focusBusy=0;
        for(AbstractInsnNode n:activity.instructions.toArray()) {
            if(n instanceof FieldInsnNode && ((FieldInsnNode)n).name.equals("lastFocused")) { ((FieldInsnNode)n).name="lastFocusAttempted"; focusFields++; }
            if(call(n,PLAYER,"isInCombat")) { activity.instructions.set(n,stat(SUPPORT,"focusBusy","()Z")); focusBusy++; }
        }
        require(focusFields==2 && focusBusy==1,"focus tracking mismatch");
        for(String name:List.of("run","ensureAccount")) {
            MethodNode m=method(c,name); int resets=0;
            for(AbstractInsnNode n:m.instructions.toArray()) if(field(n,PUTFIELD,"lastFocused")) {
                m.instructions.insert(n,ins(a(0),op(ACONST_NULL),put(SCRIPT,"lastFocusAttempted",TASK))); resets++;
            }
            require(resets==1,"focus reset missing in "+name);
        }
        MethodNode settle=method(c,"settle"); LabelNode normal=new LabelNode(),fail=new LabelNode();
        settle.instructions.insert(ins(a(0),get(SCRIPT,"current",ACT),new TypeInsnNode(INSTANCEOF,P+"run/FocusActivity"),jump(IFEQ,normal),
            a(1),virt(OUT,"getKind","()L"+KIND+";"),new FieldInsnNode(GETSTATIC,KIND,"DONE","L"+KIND+";"),jump(IF_ACMPNE,fail),
            a(0),get(SCRIPT,"currentDecision",DEC),jump(IFNULL,normal),a(0),a(0),get(SCRIPT,"currentDecision",DEC),virt(P+"logic/Decision","getTask","()"+TASK),put(SCRIPT,"lastFocused",TASK),jump(GOTO,normal),
            fail,a(1),stat(SUPPORT,"focusFailed","(L"+OUT+";)Z"),jump(IFEQ,normal),
            new FieldInsnNode(GETSTATIC,SCRIPT,"log","Lorg/slf4j/Logger;"),new LdcInsnNode("Account Starter: {}; continuing training without verified focus"),a(1),virt(OUT,"getReason","()Ljava/lang/String;"),iface("org/slf4j/Logger","warn","(Ljava/lang/String;Ljava/lang/Object;)V"),
            a(0),virt(SCRIPT,"clearCurrent","()V"),op(RETURN),normal));
        // Remove the extra post-cycle 0–299 ms sleep; the fixed-delay scheduler remains at 300 ms.
        MethodNode step=method(c,"step"); int removed=0;
        // Snapshot and its tick now come from the same client-thread invocation.
        AbstractInsnNode tickStart = Arrays.stream(step.instructions.toArray()).filter(n -> call(n,M+"Microbot","getClientThread")).findFirst().orElseThrow();
        AbstractInsnNode tickEnd=tickStart;
        for(int i=0;i<5;i++) tickEnd=next(tickEnd);
        require(tickEnd.getOpcode()==ISTORE && ((VarInsnNode)tickEnd).var==2,"tick local mismatch");
        AbstractInsnNode read=Arrays.stream(step.instructions.toArray()).filter(n -> call(n,SCRIPT,"read")).findFirst().orElseThrow();
        AbstractInsnNode readStart=prev(read),readEnd=next(read);
        require(readStart.getOpcode()==ALOAD && readEnd.getOpcode()==ASTORE && ((VarInsnNode)readEnd).var==3,"snapshot local mismatch");
        step.instructions.insertBefore(tickStart,ins(a(0),virt(SCRIPT,"read","()L"+P+"logic/AccountSnapshot;"),new VarInsnNode(ASTORE,3),
            a(0),get(SCRIPT,"reader","L"+READER+";"),virt(READER,"getLastTick","()I"),new VarInsnNode(ISTORE,2)));
        for(AbstractInsnNode n=tickStart;;) { AbstractInsnNode following=next(n); step.instructions.remove(n); if(n==tickEnd) break; n=following; }
        step.instructions.remove(readStart);step.instructions.remove(read);step.instructions.remove(readEnd);
        body(method(c,"choices"),ins(a(0),get(SCRIPT,"config","L"+CONFIG+";"),stat(SUPPORT,"choices","(L"+CONFIG+";)L"+P+"logic/Choices;"),op(ARETURN)));
        for(AbstractInsnNode n:step.instructions.toArray()) if(call(n,M+"util/Global","sleep") && call(prev(n),"java/util/Random","nextInt")) {
            AbstractInsnNode p1=prev(n),p2=prev(p1),p3=prev(p2),p4=prev(p3);
            require(p2 instanceof IntInsnNode && ((IntInsnNode)p2).operand==300 && field(p3,GETFIELD,"random"),"post-cycle delay mismatch");
            step.instructions.remove(p4);step.instructions.remove(p3);step.instructions.remove(p2);step.instructions.remove(p1);step.instructions.remove(n);removed++;
        }
        require(removed==1,"post-cycle delay missing");
        int version=0; for(MethodNode m:c.methods) for(AbstractInsnNode n:m.instructions.toArray()) if(n instanceof LdcInsnNode && "1.0.2".equals(((LdcInsnNode)n).cst)) {((LdcInsnNode)n).cst="1.1.8";version++;}
        require(version==1,"version constant mismatch");
        MethodNode run=method(c,"run");
        AbstractInsnNode schedule=uniqueCall(run,"java/util/concurrent/ScheduledExecutorService","scheduleWithFixedDelay");
        AbstractInsnNode delay=prev(prev(schedule)), initial=prev(delay), runnable=prev(initial);
        require(delay instanceof LdcInsnNode && Long.valueOf(300).equals(((LdcInsnNode)delay).cst),"scheduler delay mismatch");
        run.instructions.insert(runnable,stat(P+"EventLoop","wrap","(Ljava/lang/Runnable;)Ljava/lang/Runnable;"));
        // Restore the upstream 300 ms cadence; retain the logging/profiling wrapper only.
        instrumentStartup(c,step);

    }
    private static InsnList stage(String value) {
        return ins(new LdcInsnNode(value),stat(P+"EventLoop","stage","(Ljava/lang/String;)V"));
    }
    private static void mark(MethodNode m,String owner,String name,String value) {
        AbstractInsnNode call=uniqueCall(m,owner,name);
        m.instructions.insertBefore(call,stage(value));
    }
    private static void instrumentStartup(ClassNode c,MethodNode step) {
        mark(step,M+"Script","run","waiting for Microbot readiness (pause, human input, blocking event or game state)");
        AbstractInsnNode readiness=uniqueCall(step,M+"Script","run");
        AbstractInsnNode readinessBranch=next(readiness);
        require(readinessBranch.getOpcode()==IFNE,"readiness branch");
        step.instructions.insert(readinessBranch,stat(P+"EventLoop","readinessBlocked","()V"));
        AbstractInsnNode firstRead=Arrays.stream(step.instructions.toArray()).filter(n->field(n,GETFIELD,"firstTick")).findFirst().orElseThrow();
        AbstractInsnNode firstBranch=next(firstRead);
        require(firstBranch.getOpcode()==IFGE,"first tick branch");
        AbstractInsnNode firstWrite=next(next(next(firstBranch)));
        require(field(firstWrite,PUTFIELD,"firstTick"),"first tick assignment");
        step.instructions.insertBefore(prev(firstRead),ins(a(0),new VarInsnNode(ILOAD,2),a(0),get(SCRIPT,"firstTick","I"),stat(P+"EventLoop","rebaseFirstTick","(II)I"),put(SCRIPT,"firstTick","I")));
        removeRange(step,prev(firstRead),firstWrite);
        mark(step,M+"Microbot","isLoggedIn","checking login");
        mark(step,P+"run/SessionSetup","whileLoggedOut","waiting for login");
        mark(step,P+"run/SessionSetup","breakActive","checking break handler");
        mark(step,SCRIPT,"ensureAccount","waiting for account identity");
        mark(step,P+"run/SessionSetup","busy","waiting for camera/welcome setup");
        mark(step,M+"breakhandler/BreakPreparation$Handle","isRequested","checking break preparation");
        mark(step,M+"breakhandler/BreakPreparation$Handle","ready","waiting for requested break");
        mark(step,SCRIPT,"read","reading account snapshot");
        AbstractInsnNode settled=uniqueCall(step,P+"logic/LoopRules","settled");
        // Original stack contains now, firstTick, snapshot. Leave it intact for the safety gate.
        step.instructions.insertBefore(settled,ins(new VarInsnNode(ILOAD,2),a(0),get(SCRIPT,"firstTick","I"),stat(P+"EventLoop","settling","(II)V")));
        mark(step,SCRIPT,"sampleXp","account settled; sampling XP");
        mark(step,SCRIPT,"choices","reading choices");
        mark(step,WATCHDOG,"arm","arming protected-skill watchdog");
        mark(step,WATCHDOG,"check","checking safety watchdogs");
        mark(step,P+"run/SessionSetup","hold","checking camera");
        mark(step,SCRIPT,"plan","planning next activity");
        mark(step,P+"run/Activity","tick","activity executing");
        // The last state must identify actual execution rather than a stale startup gate.
        MethodNode loop=method(c,"loop");
        AbstractInsnNode detail=uniqueCall(loop,"java/lang/Exception","toString");
        AbstractInsnNode start=detail;
        for(int i=0;i<6;i++)start=prev(start);
        require(start instanceof FieldInsnNode && ((FieldInsnNode)start).name.equals("log"),"loop error log anchor");
        AbstractInsnNode end=next(detail);
        loop.instructions.insertBefore(start,ins(new FieldInsnNode(GETSTATIC,SCRIPT,"log","Lorg/slf4j/Logger;"),new LdcInsnNode("Account Starter: loop error (full stack trace)"),a(1),iface("org/slf4j/Logger","warn","(Ljava/lang/String;Ljava/lang/Throwable;)V")));
        removeRange(loop,start,end);
    }
    private static void patchWatchdogs(ClassNode c) {
        MethodNode tick=method(c,"onGameTick"); int removed=0,replaced=0;
        for(AbstractInsnNode n:tick.instructions.toArray()) {
            if(call(n,WATCHDOG,"xpNow")) { tick.instructions.remove(n); removed++; }
            else if(call(n,P+"logic/XpGuard","protectedSkillGained")) {
                tick.instructions.set(n,stat(SUPPORT,"protectedXpLeak","(Ljava/util/Map;Lnet/runelite/api/Client;Ljava/util/Set;)Ljava/util/Optional;")); replaced++;
            }
        }
        require(removed==1 && replaced==1,"watchdog XP check mismatch");
        c.methods.removeIf(m -> m.name.equals("xpNow"));
        AbstractInsnNode route=uniqueCall(tick,P+"logic/WildernessGuard","routeSafe");
        tick.instructions.set(route,stat(P+"RouteSafety","routeSafe","(Ljava/util/List;Ljava/util/function/Predicate;)Z"));

    }
    private static void patchOverlay(ClassNode c) {
        MethodNode render=method(c,"render"); LabelNode no=new LabelNode(),yes=new LabelNode();
        body(render,ins(a(0),get(OVERLAY,"config","L"+CONFIG+";"),iface(CONFIG,"showPanel","()Z"),jump(IFEQ,no),stat(M+"Microbot","isLoggedIn","()Z"),jump(IFNE,yes),no,op(ACONST_NULL),op(ARETURN),yes,
            a(0),get(OVERLAY,"config","L"+CONFIG+";"),iface(CONFIG,"compactPanel","()Z"),new VarInsnNode(ISTORE,2),a(0),new VarInsnNode(ILOAD,2),virt(OVERLAY,"refreshMenu","(Z)V"),
            a(1),a(0),get(OVERLAY,"script","L"+SCRIPT+";"),stat(SUPPORT,"overlayView","(L"+SCRIPT+";)"+VIEW),new VarInsnNode(ILOAD,2),a(0),get(OVERLAY,"script","L"+SCRIPT+";"),virt(SCRIPT,"getHistoryLine","()Ljava/lang/String;"),stat(OVERLAY,"paint","(Ljava/awt/Graphics2D;"+VIEW+"ZLjava/lang/String;)Ljava/awt/Dimension;"),op(ARETURN)));
    }
    private static void patchQuestQueries(ClassNode c,int expected) {
        int count=0;
        for(MethodNode m:c.methods) for(AbstractInsnNode n:m.instructions.toArray()) {
            if(!(n instanceof MethodInsnNode))continue;
            MethodInsnNode call=(MethodInsnNode)n;
            if(!call.name.equals("query") || !call.owner.startsWith(M+"api/") || !call.owner.endsWith("Cache"))continue;
            String type=Type.getReturnType(call.desc).getInternalName();
            require(type.endsWith("Queryable"),"unexpected quest query type");
            m.instructions.insert(n,ins(virt(type,"fromWorldView","()L"+M+"api/IEntityQueryable;"),new TypeInsnNode(CHECKCAST,type)));count++;
        }
        require(count==expected,c.name+" query count mismatch: "+count);
    }
    private static void patchMudfoot(ClassNode c) {
        String q=c.name, step=q+"$Step", sd="L"+step+";", progress=P+"run/QuestProgress";
        String outcome="L"+OUT+";", talkDesc="(Ljava/lang/String;"+W+"Ljava/util/List;Ljava/lang/String;)"+outcome;
        MethodNode tick=method(c,"tick"); int state=tick.maxLocals++, route=tick.maxLocals++;
        c.fields.add(new FieldNode(ACC_PRIVATE,"serverStatePlusOne","I",null,null));
        AbstractInsnNode eat=uniqueCall(tick,q,"eatIfLow");
        // Remove the old START/MEET ordinal guesses. Keep the FINISHED branch intact.
        AbstractInsnNode oldStart=null;
        for(AbstractInsnNode n:tick.instructions.toArray()) if(field(n,GETSTATIC,"NOT_STARTED") && ((FieldInsnNode)n).owner.equals("net/runelite/api/QuestState")){oldStart=prev(n);break;}
        require(oldStart!=null,"quest state heuristic");
        removeRange(tick,oldStart,prev(prev(prev(eat))));
        LabelNode valid=new LabelNode(), synced=new LabelNode(), logged=new LabelNode();
        // Reconcile the saved ordinal with server progress before any activity or food/kit decisions.
        tick.instructions.insertBefore(prev(prev(eat)),ins(stat(progress,"read","()I"),new VarInsnNode(ISTORE,state),new VarInsnNode(ILOAD,state),jump(IFGE,valid),new LdcInsnNode("waiting for valid MBA_PRIMARY quest progress"),stat(P+"EventLoop","stage","(Ljava/lang/String;)V"),stat(OUT,"cont","()"+outcome),op(ARETURN),valid,
            a(0),get(q,"serverStatePlusOne","I"),new VarInsnNode(ILOAD,state),op(ICONST_1),op(IADD),jump(IF_ICMPEQ,logged),
            a(0),get(q,"serverStatePlusOne","I"),op(ICONST_1),op(ISUB),new VarInsnNode(ILOAD,state),stat(progress,"logTransition","(II)V"),a(0),new VarInsnNode(ILOAD,state),op(ICONST_1),op(IADD),put(q,"serverStatePlusOne","I"),logged,
            a(0),get(q,"step",sd),virt(step,"ordinal","()I"),new VarInsnNode(ILOAD,state),stat(progress,"stage","(I)I"),jump(IF_ICMPEQ,synced),
            a(0),op(ICONST_0),put(q,"fought","Z"),a(0),op(ICONST_0),put(q,"styleSet","Z"),a(0),op(ICONST_0),put(q,"triedHarlan","Z"),a(0),new LdcInsnNode(""),put(q,"lastRead","Ljava/lang/String;"),
            a(0),stat(step,"values","()["+sd),new VarInsnNode(ILOAD,state),stat(progress,"stage","(I)I"),op(AALOAD),virt(q,"save","("+sd+")V"),synced));
        AbstractInsnNode switchStart=null;
        for(AbstractInsnNode n:tick.instructions.toArray()) if(n instanceof FieldInsnNode && ((FieldInsnNode)n).name.startsWith("$SwitchMap$")){switchStart=n;break;}
        require(switchStart!=null,"quest switch");
        LabelNode noLoot=new LabelNode(), checkMage=new LabelNode(), checkWarrior=new LabelNode(), collect=new LabelNode(), noAction=new LabelNode(), notHarlan=new LabelNode(), notInitial=new LabelNode(), notRanger=new LabelNode(), notMage=new LabelNode();
        // Post-fight loot stays eligible even if the server already advanced to the next stage.
        InsnList pre=ins(stat(M+"util/dialogues/Rs2Dialogue","isInDialogue","()Z"),jump(IFNE,noLoot),new VarInsnNode(ILOAD,state),stat(progress,"lootStage","(I)I"),new VarInsnNode(ISTORE,route),
            new VarInsnNode(ILOAD,route),op(ICONST_3),jump(IF_ICMPNE,checkMage),a(0),new FieldInsnNode(GETSTATIC,q,"RANGER_DROP","Ljava/util/Set;"),jump(GOTO,collect),
            checkMage,new VarInsnNode(ILOAD,route),op(ICONST_4),jump(IF_ICMPNE,checkWarrior),a(0),new FieldInsnNode(GETSTATIC,q,"MAGE_DROP","Ljava/util/Set;"),jump(GOTO,collect),
            checkWarrior,new VarInsnNode(ILOAD,route),op(ICONST_5),jump(IF_ICMPNE,noLoot),a(0),new FieldInsnNode(GETSTATIC,q,"WARRIOR_DROP","Ljava/util/Set;"),collect,virt(q,"loot","(Ljava/util/Set;)Z"),jump(IFEQ,noLoot),stat(OUT,"cont","()"+outcome),op(ARETURN),noLoot,
            new VarInsnNode(ILOAD,state),stat(progress,"route","(I)I"),new VarInsnNode(ISTORE,route),new VarInsnNode(ILOAD,route),jump(IFEQ,noAction),
            new VarInsnNode(ILOAD,route),op(ICONST_1),jump(IF_ICMPNE,notHarlan),a(0),a(1),virt(q,"weapon","(L"+P+"logic/AccountSnapshot;)"+outcome),op(ARETURN),
            notHarlan,new VarInsnNode(ILOAD,route),op(ICONST_2),jump(IF_ICMPNE,notInitial),a(0),new LdcInsnNode("Mudfoot"),new FieldInsnNode(GETSTATIC,q,"MUDFOOT",W),new FieldInsnNode(GETSTATIC,q,"WHERE_TO","Ljava/util/List;"),op(ACONST_NULL),virt(q,"talk",talkDesc),op(ARETURN),
            notInitial,new VarInsnNode(ILOAD,route),op(ICONST_3),jump(IF_ICMPNE,notRanger),a(0),new LdcInsnNode("Mudfoot"),new FieldInsnNode(GETSTATIC,q,"RANGER_AT",W),new FieldInsnNode(GETSTATIC,q,"WHERE_TO","Ljava/util/List;"),op(ACONST_NULL),virt(q,"talk",talkDesc),op(ARETURN),
            notRanger,new VarInsnNode(ILOAD,route),op(ICONST_4),jump(IF_ICMPNE,notMage),a(0),new LdcInsnNode("Mudfoot"),new FieldInsnNode(GETSTATIC,q,"MAGE_AT",W),new FieldInsnNode(GETSTATIC,q,"WHERE_TO","Ljava/util/List;"),op(ACONST_NULL),virt(q,"talk",talkDesc),op(ARETURN),
            notMage,a(0),new LdcInsnNode("Mudfoot"),new FieldInsnNode(GETSTATIC,q,"WARRIOR_AT",W),new FieldInsnNode(GETSTATIC,q,"WHERE_TO","Ljava/util/List;"),op(ACONST_NULL),virt(q,"talk",talkDesc),op(ARETURN),noAction);
        LabelNode noEquip=new LabelNode();
        pre.add(ins(new VarInsnNode(ILOAD,state),stat(progress,"equipStabIfUnarmed","(I)Z"),jump(IFEQ,noEquip),stat(OUT,"cont","()"+outcome),op(ARETURN),noEquip));
        LabelNode warriorReady=new LabelNode(); int prepReason=tick.maxLocals++;
        pre.add(ins(new VarInsnNode(ILOAD,state),stat(P+"run/WarriorPreparation","required","(I)Z"),jump(IFEQ,warriorReady),stat(P+"run/WarriorPreparation","idle","()Z"),jump(IFEQ,warriorReady),stat(P+"run/WarriorPreparation","prepare","()Ljava/lang/String;"),new VarInsnNode(ASTORE,prepReason),new VarInsnNode(ALOAD,prepReason),jump(IFNULL,warriorReady),a(0),new VarInsnNode(ALOAD,prepReason),virt(q,"fail","(Ljava/lang/String;)"+outcome),op(ARETURN),warriorReady));
        tick.instructions.insertBefore(switchStart,pre);
        // Ranger must use the exact Stab option, not just an XP-compatible melee style.
        MethodNode fight=method(c,"fight");
        AbstractInsnNode styleFlag=null;
        for(AbstractInsnNode n:fight.instructions.toArray()) if(field(n,GETFIELD,"styleSet")){styleFlag=n;break;}
        require(styleFlag!=null && next(styleFlag) instanceof JumpInsnNode,"quest style guard");
        LabelNode ordinaryStyle=new LabelNode(), attackReady=((JumpInsnNode)next(styleFlag)).label, stabReady=new LabelNode();
        int reason=fight.maxLocals++;
        fight.instructions.insertBefore(prev(styleFlag),ins(a(0),get(q,"step",sd),new FieldInsnNode(GETSTATIC,step,"RANGER",sd),jump(IF_ACMPNE,ordinaryStyle),a(0),get(q,"choices","L"+P+"logic/Choices;"),virt(P+"logic/Choices","getProtectedSkills","()Ljava/util/Set;"),stat(P+"run/CombatStyle","ensureStab","(Ljava/util/Set;)Ljava/lang/String;"),new VarInsnNode(ASTORE,reason),new VarInsnNode(ALOAD,reason),jump(IFNULL,stabReady),a(0),new VarInsnNode(ALOAD,reason),virt(q,"fail","(Ljava/lang/String;)"+outcome),op(ARETURN),stabReady,jump(GOTO,attackReady),ordinaryStyle));
        // Skip magic kit reloading during Ranger so the stab weapon can remain equipped.
        AbstractInsnNode kitCall=uniqueCall(tick,q,"kitPending"); LabelNode ordinaryKit=new LabelNode(), kitDone=new LabelNode();
        tick.instructions.insertBefore(kitCall,ins(a(0),get(q,"step",sd),new FieldInsnNode(GETSTATIC,step,"RANGER",sd),jump(IF_ACMPNE,ordinaryKit),op(POP),op(POP),op(ICONST_0),jump(GOTO,kitDone),ordinaryKit));
        tick.instructions.insert(kitCall,kitDone);
        // No local ordinal guesses may advance the saved stage; only the server value does.
        body(method(c,"next"),ins(op(RETURN)));
        for(String name:List.of("fight","finish")) {
            MethodNode m=method(c,name); AbstractInsnNode save=uniqueCall(m,q,"save");
            m.instructions.set(save,op(POP2));
        }
        // The Harlan conversation is required even if the account already has equipment.
        body(method(c,"weapon"),ins(a(0),new LdcInsnNode("Captain Harlan"),new FieldInsnNode(GETSTATIC,q,"HARLAN",W),new LdcInsnNode("So, about those thieves..."),new LdcInsnNode("Could I have a weapon for stabbing?"),new LdcInsnNode("Thanks. I'd best get going."),new MethodInsnNode(INVOKESTATIC,"java/util/List","of","(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)Ljava/util/List;",true),op(ACONST_NULL),virt(q,"talk",talkDesc),op(ARETURN)));
        // When an expected quest conversation is already open, continue it instead of clicking again.
        MethodNode talk=method(c,"talk"); AbstractInsnNode read=uniqueCall(talk,q,"converse"); LabelNode continueDialogue=new LabelNode();
        talk.instructions.insertBefore(prev(prev(read)),continueDialogue);
        talk.instructions.insert(ins(stat(M+"util/dialogues/Rs2Dialogue","isInDialogue","()Z"),jump(IFNE,continueDialogue)));
    }
    private static void profileQuest(ClassNode c) {
        MethodNode m=method(c,"tick"); int slot=m.maxLocals; m.maxLocals+=2;
        String metric=P+"Performance";
        m.instructions.insert(ins(new FieldInsnNode(GETSTATIC,metric,"QUEST","L"+metric+";"),virt(metric,"begin","()J"),new VarInsnNode(LSTORE,slot)));
        for(AbstractInsnNode n:m.instructions.toArray()) if(n.getOpcode()==ARETURN)
            m.instructions.insertBefore(n,ins(new FieldInsnNode(GETSTATIC,metric,"QUEST","L"+metric+";"),new VarInsnNode(LLOAD,slot),virt(metric,"end","(J)V")));
    }
    public static void main(String[] args) throws Exception {
        try(JarFile jar=new JarFile(args[0])) {
            for(String name:List.of(COMBAT,GATHER,SCRIPT,OVERLAY,WATCHDOG,P+"logic/Needs",P+"run/FoodRunActivity",P+"run/MudfootActivity",P+"run/JonActivity",P+"run/VoucherActivity")) {
                ClassNode c=new ClassNode(); new ClassReader(jar.getInputStream(jar.getJarEntry(name+".class"))).accept(c,ClassReader.EXPAND_FRAMES);
                switch(name) { case COMBAT:patchCombat(c);break;case P+"logic/Needs":patchNeeds(c);break; case GATHER:patchGather(c);break;case SCRIPT:patchScript(c);break;case OVERLAY:patchOverlay(c);break;case WATCHDOG:patchWatchdogs(c);break;
                    case P+"run/FoodRunActivity":patchQuestQueries(c,6);profileQuest(c);break;
                    case P+"run/MudfootActivity":patchQuestQueries(c,5);patchMudfoot(c);profileQuest(c);break;
                    case P+"run/JonActivity":case P+"run/VoucherActivity":patchQuestQueries(c,1);profileQuest(c);break;
                    default:throw new AssertionError(name); }
                ClassWriter writer=new ClassWriter(ClassWriter.COMPUTE_FRAMES|ClassWriter.COMPUTE_MAXS) { @Override protected ClassLoader getClassLoader() { return PatchJar.class.getClassLoader(); } };c.accept(writer);
                Path file=Path.of(args[1],name+".class");Files.createDirectories(file.getParent());Files.write(file,writer.toByteArray());System.out.println("Integrated "+name);
            }
        }
    }
}
