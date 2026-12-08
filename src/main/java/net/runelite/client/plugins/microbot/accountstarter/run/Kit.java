package net.runelite.client.plugins.microbot.accountstarter.run;

import java.util.*;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import net.runelite.api.Skill;
import net.runelite.api.gameval.ItemID;
import net.runelite.api.gameval.NpcID;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.breakhandler.BreakHandlerScript;
import net.runelite.client.plugins.microbot.accountstarter.PendingAction;
import net.runelite.client.plugins.microbot.accountstarter.Performance;
import net.runelite.client.plugins.microbot.accountstarter.StateChanges;
import net.runelite.client.plugins.microbot.accountstarter.logic.*;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.magic.Rs2CombatSpells;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.shop.Rs2Shop;
import net.runelite.client.plugins.microbot.util.dialogues.Rs2Dialogue;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;

public final class Kit {
    private static final Logger log=LoggerFactory.getLogger(Kit.class);
    private static final int MAX_FAILURES=3, MAX_BANK_TRIPS=4, MAX_DIALOGUE_STEPS=15, MAX_STEPS=40, MAX_SHOP_CLICKS=30;
    static final int BANK_OPEN_MS=8000;
    private static final Set<Integer> WHOLE_STACK=Set.of(ItemID.FISHING_BAIT,ItemID.FEATHER);
    private static final Set<Integer> NEVER_DEPOSIT=Set.of(ApTask.LAMP_ID,ApTask.QUEST_LAMP_ID,ApTask.VOUCHER_ID,ApTask.STARTER_KIT_ID);
    private final ApTask task;
    private final Choices choices;
    private final Supplier<AccountSnapshot> snapshots;
    private final ApPace pace;
    private final Random random;
    private final Function<AccountSnapshot,List<Integer>> carryAlso;
    private int failures,bankTrips,steps;
    private PendingAction<Predicate<AccountSnapshot>> pending;
    private String pendingReason;
    private BankPlan bank;
    private Rs2CombatSpells preferredSpell;
    public void preferSpell(Rs2CombatSpells spell) { preferredSpell=spell; }
    private static final class BankPlan {
        final long session=StateChanges.SESSION.revision();
        final Set<Integer> wanted, runeStacks;
        final List<Need> needs;
        final List<Integer> picks,extras;
        int operations;
        BankPlan(Set<Integer> wanted,List<Need> needs,List<Integer> picks,List<Integer> extras,Set<Integer> runeStacks) {
            this.wanted=Set.copyOf(wanted);this.needs=List.copyOf(needs);this.picks=List.copyOf(picks);this.extras=List.copyOf(extras);this.runeStacks=Set.copyOf(runeStacks);
        }
    }
    public Kit(ApTask task,Choices choices,Supplier<AccountSnapshot> snapshots,ApPace pace,Random random) {
        this(task,choices,snapshots,pace,random,s->List.of());
    }
    public Kit(ApTask task,Choices choices,Supplier<AccountSnapshot> snapshots,ApPace pace,Random random,Function<AccountSnapshot,List<Integer>> carryAlso) {
        this.task=task;this.choices=choices;this.snapshots=snapshots;this.pace=pace;this.random=random;this.carryAlso=carryAlso;
    }

    public Outcome prepare(List<Need> needs,Set<Integer> keep) {
        long t=Performance.KIT.begin();
        try{return prepareNow(needs,keep);}finally{Performance.KIT.end(t);}
    }
    private Outcome prepareNow(List<Need> needs,Set<Integer> keep) {
        AccountSnapshot s=snapshots.get();
        if (pending!=null) {
            int status=pending.status(pending.valid() && pending.target.test(s),true);
            if(status==PendingAction.WAIT) return Outcome.cont();
            pending=null;
            if(status==PendingAction.CANCELLED) { bank=null; return Outcome.cont(); }
            if(status!=PendingAction.CONFIRMED) return bankFailure(pendingReason);
        }
        if(bank!=null) return continueBank(s);
        if(++steps>MAX_STEPS) return Outcome.parked("the kit did not finish in "+MAX_STEPS+" steps");
        boolean active=task.skill()==Skill.MAGIC && RuneSupply.canRestock(s,preferredSpell);
        final List<Need> effectiveNeeds=active?RuneSupply.activeNeeds(needs,s,preferredSpell):needs;
        if(!active) preferredSpell=null;
        Set<Integer> runeStacks=task.skill()==Skill.MAGIC?RuneSupply.stackIds(effectiveNeeds):Set.of();
        List<Need> fromBank=new ArrayList<>();
        for(Need n:effectiveNeeds) {
            // Bank every required stack, even if the estimated training quantity is already carried.
            if(task.skill()==Skill.MAGIC && RuneSupply.isRuneNeed(n)) {
                int least=n.getLeast();
                int owned=n.getAnyOf().stream().mapToInt(s::owned).sum();
                if(!s.isBankKnown() || owned>=least) continue;
            }
            if(carried(n,s)>=n.getQuantity()) continue;
            Resolution r=NeedResolver.resolve(n,s,false,0,id->0,1);
            switch(r.getKind()) {
                case PARK: return Outcome.parked(r.getReason());
                case CLAIM_REWARD: return Outcome.natural(r.getReason());
                case FREE:
                    if(n.getFree()==FreeSource.CATCH_AND_COOK) return Outcome.replan(r.getReason());
                    if(n.getFree()==FreeSource.HARLAN) return harlan(n);
                    if(n.getFree()==FreeSource.LOWE || n.getFree()==FreeSource.AUBURY)
                        return shop(n,s,(int)effectiveNeeds.stream().filter(x->x.getFree()==n.getFree()).count());
                    return tutor(n,s);
                default:
                    int owned=n.getAnyOf().stream().mapToInt(s::owned).sum();
                    if(!s.isBankKnown() || carried(n,s)<Math.min(n.getQuantity(),owned)) fromBank.add(n);
            }
        }
        List<Integer> picks=LoopRules.gearPicks(task,s,choices),extras=new ArrayList<>(carryAlso.apply(s));
        // Do not change the staff during restocking of a still-supported active spell.
        if(active) GearPlan.bestWeapon(task.skill(),s).ifPresent(id->picks.remove(Integer.valueOf(id)));
        Set<Integer> wanted=new HashSet<>(keep);
        wanted.addAll(extras);wanted.addAll(NEVER_DEPOSIT);wanted.addAll(picks);
        if(burying()) wanted.addAll(LootRules.BONES);
        effectiveNeeds.forEach(n->wanted.addAll(n.getAnyOf()));
        boolean deposit=needsDeposit(s,wanted,burying());
        boolean pickInBank=picks.stream().anyMatch(id->!s.getInventory().containsKey(id)&&!s.getEquipment().containsKey(id));
        boolean extraInBank=extrasMissing(extras,s.getInventory()).keySet().stream().anyMatch(s.getBank()::containsKey);
        if(deposit || pickInBank || extraInBank || !fromBank.isEmpty() || RuneSupply.bankHasStack(s,runeStacks)) {
            if(++bankTrips>MAX_BANK_TRIPS) return Outcome.parked("could not sort the kit at the bank");
            bank=new BankPlan(wanted,fromBank,picks,extras,runeStacks);
            if(Rs2Bank.isOpen()) return continueBank(s);
            if(!Rs2Bank.walkToBankAndUseBank() && !Rs2Bank.isOpen()) return bankFailure("could not open a bank");
            return await(x->Rs2Bank.isOpen(),BANK_OPEN_MS,"could not open a bank");
        }
        if(Rs2Bank.isOpen()) {
            Rs2Bank.closeBank();
            return await(x->!Rs2Bank.isOpen(),2000,"could not close the bank");
        }
        for(int id:GearPlan.takeOff(task.skill())) if(s.getEquipment().containsKey(id)) {
            react();
            if(!Rs2Equipment.unEquip(id)) return fail("could not take off item "+id);
            return await(x->!x.getEquipment().containsKey(id),2000,"could not take off item "+id);
        }
        for(int id:picks) if(s.getInventory().containsKey(id)&&!s.getEquipment().containsKey(id)) {
            react();
            if(!Rs2Inventory.wield(id)) return fail("could not wear item "+id);
            return await(x->x.getEquipment().containsKey(id),2000,"could not wear item "+id);
        }
        return Outcome.done("kit ready for "+task.name());
    }

    private Outcome await(Predicate<AccountSnapshot> confirmed,int ms,String reason) {
        pending=new PendingAction<>(confirmed,ms);pendingReason=reason;return Outcome.cont();
    }
    private static boolean needsDeposit(AccountSnapshot s,Set<Integer> keep,boolean burying) {
        return s.getInventory().keySet().stream().anyMatch(id->deposits(id,false,keep,burying))
                || s.getNotedInventory().keySet().stream().anyMatch(id->deposits(id,true,keep,burying));
    }
    private Outcome continueBank(AccountSnapshot s) {
        BankPlan plan=bank;
        if(plan.session!=StateChanges.SESSION.revision()) { bank=null; return Outcome.cont(); }
        if(!Rs2Bank.isOpen()) return bankFailure("bank closed before the kit was ready");
        if(preferredSpell!=null && s.isBankKnown() && !RuneSupply.canRestock(s,preferredSpell)) {
            preferredSpell=null;bank=null;return Outcome.cont();
        }
        if(++plan.operations>MAX_STEPS) return bankFailure("bank transaction exceeded its operation limit");
        if(needsDeposit(s,plan.wanted,burying())) {
            react();
            Rs2Bank.depositAll(depositable(plan.wanted,burying()));
            return await(x->!needsDeposit(x,plan.wanted,burying()),3000,"could not deposit unwanted items");
        }
        // Recompute quantities from the latest inventory/equipment rather than the pre-walk snapshot.
        for(int id:plan.runeStacks) if(Rs2Bank.hasItem(id)) return withdraw(id,1,true);
        for(Need n:plan.needs) {
            int missing=n.getQuantity()-carried(n,s);
            if(missing>0) for(int id:n.getAnyOf()) if(Rs2Bank.hasItem(id)) return withdraw(id,missing,false);
        }
        for(int id:plan.picks) if(!s.getInventory().containsKey(id)&&!s.getEquipment().containsKey(id)&&Rs2Bank.hasItem(id))
            return withdraw(id,1,false);
        for(Map.Entry<Integer,Integer> e:extrasMissing(plan.extras,s.getInventory()).entrySet()) if(Rs2Bank.hasItem(e.getKey()))
            return withdraw(e.getKey(),e.getValue(),WHOLE_STACK.contains(e.getKey()));
        bank=null;
        Rs2Bank.closeBank();
        return await(x->!Rs2Bank.isOpen(),2000,"could not close the bank");
    }
    private Outcome withdraw(int id,int quantity,boolean all) {
        if(!withdrawReady(Rs2Bank.isOpen(),Rs2Bank.hasWithdrawAsNote())) {
            Rs2Bank.setWithdrawAsItem();
            return await(x->withdrawReady(Rs2Bank.isOpen(),Rs2Bank.hasWithdrawAsNote()),2000,"could not switch bank to item mode");
        }
        react();
        // Revalidate after the reaction delay; never withdraw notes because the mode changed.
        if(!withdrawReady(Rs2Bank.isOpen(),Rs2Bank.hasWithdrawAsNote())) return Outcome.cont();
        int before=Rs2Inventory.itemQuantity(id);
        if(all) Rs2Bank.withdrawAll(id);
        else if(quantity<=1) Rs2Bank.withdrawOne(id);
        else Rs2Bank.withdrawX(id,quantity);
        return await(x->x.getInventory().getOrDefault(id,0)>before && !x.getNotedInventory().containsKey(id),2000,"could not withdraw item "+id);
    }
    private Outcome bankFailure(String reason) {
        bank=null;pending=null;
        if(Rs2Bank.isOpen()) Rs2Bank.closeBank();
        return fail(reason);
    }
    public static Map<Integer,Integer> extrasMissing(List<Integer> extras,Map<Integer,Integer> inventory) {
        Map<Integer,Integer> out=new LinkedHashMap<>();
        extras.forEach(id->out.merge(id,1,Integer::sum));
        out.replaceAll((id,n)->WHOLE_STACK.contains(id)?(inventory.containsKey(id)?0:1):n-inventory.getOrDefault(id,0));
        out.values().removeIf(n->n<=0);return out;
    }
    static Predicate<Rs2ItemModel> depositable(Set<Integer> keep) { return depositable(keep,false); }
    static Predicate<Rs2ItemModel> depositable(Set<Integer> keep,boolean burying) {
        return item->deposits(item.isNoted()?item.getUnNotedId():item.getId(),item.isNoted(),keep,burying);
    }
    public static boolean deposits(int id,boolean noted,Set<Integer> keep,boolean burying) {
        return !NEVER_DEPOSIT.contains(id) && !(burying&&LootRules.BONES.contains(id)) && (noted || !keep.contains(id));
    }
    public static boolean withdrawReady(boolean bankOpen,boolean noteMode) { return bankOpen&&!noteMode; }
    private boolean burying() { return choices.isBury()&&XpGuard.allowed(Action.BURY,choices.getProtectedSkills()); }
    private void react() { Global.sleep((int)pace.reactionMs(random)); }
    static int stockUp(int missing,int canPay,int stack,boolean extra) {
        if(missing<=0)return 0;
        int rounded=(missing+stack-1)/stack*stack+(extra?stack:0);
        return Math.max(0,Math.min(rounded,canPay));
    }
    static int shopClick(int left) { return left>=50?50:left>=10?10:left>=5?5:1; }
    private Outcome shop(Need n,AccountSnapshot s,int sharers) {
        String npc=n.getFree().tutorName();int item=n.getBuyItemId(),have=n.getAnyOf().stream().mapToInt(s::owned).sum();
        int canPay=s.getCoins()/(Needs.shopPrice(item)*Math.max(1,sharers));
        int want=stockUp(n.getQuantity()-have,canPay,item==ItemID.BRONZE_ARROW?50:10,random.nextInt(3)==0);
        if(want==0)return Outcome.parked("no coins for "+n.getLabel()+" at "+npc);
        if(Rs2Inventory.itemQuantity(ItemID.COINS)<want*Needs.shopPrice(item)) {
            if(!Rs2Bank.isOpen()&&(!Rs2Bank.walkToBankAndUseBank()||!Global.sleepUntil(Rs2Bank::isOpen,BANK_OPEN_MS)))return fail("could not open a bank");
            Rs2Bank.withdrawAll(ItemID.COINS);
            Global.sleepUntil(()->Rs2Inventory.hasItem(ItemID.COINS),2000);
            Rs2Bank.closeBank();
        }
        if(!Detour.walkTo(Spots.VARROCK.get(npc),4))return fail("could not reach "+npc);
        if(!Rs2Shop.openShop(npc,true)||!Global.sleepUntil(Rs2Shop::isOpen,5000))return fail(npc+"'s shop did not open");
        int before=Rs2Inventory.itemQuantity(item),last=before;
        for(int i=0;i<MAX_SHOP_CLICKS && last-before<want;i++) {
            int size=shopClick(want-(last-before)),previous=last;
            react();
            if(!Rs2Shop.buyItem(item,String.valueOf(size))||!Global.sleepUntil(()->Rs2Inventory.itemQuantity(item)>previous,2400))break;
            last=Rs2Inventory.itemQuantity(item);
        }
        Rs2Shop.closeShop();return last>before?Outcome.cont():fail(npc+" sold no "+n.getLabel());
    }
    private Outcome harlan(Need n) {
        if(!Rs2Walker.walkTo(MudfootActivity.HARLAN,3))return fail("could not reach Captain Harlan");
        Rs2NpcModel harlan=Microbot.getRs2NpcCache().query().fromWorldView().withNames("Captain Harlan").nearestOnClientThread();
        if(harlan==null)return fail("Captain Harlan is not here");
        react();if(!harlan.click("Talk-to")||!Global.sleepUntil(Rs2Dialogue::isInDialogue,5000))return fail("Captain Harlan did not answer");
        String set=n.getAnyOf().contains(GearPlan.AIR)||n.getAnyOf().contains(GearPlan.MIND)?"Could I have a staff and some runes?":"Could I have a shortbow and some arrows?";
        BreakHandlerScript.setLockState(true);
        try{converse(List.of("Do you have any weapons I could have?",set));Dialogs.close();}finally{BreakHandlerScript.setLockState(false);}
        HarlanClaim.claimed(System.currentTimeMillis());return Outcome.cont();
    }
    private Outcome tutor(Need n,AccountSnapshot s) {
        Skill skill=task.skill();WorldPoint tile=Spots.TUTORS.get(skill);int npcId=tutorId(skill);
        if(tile==null||npcId==0)return Outcome.parked(n.getLabel()+": no tutor for "+skill);
        if(!Rs2Walker.walkTo(tile,4))return fail("could not reach the "+skill+" tutor");
        Rs2NpcModel npc=Microbot.getRs2NpcCache().query().fromWorldView().withId(npcId).nearestOnClientThread();
        if(npc==null)return fail("the "+skill+" tutor is not here");
        react();if(!npc.click("Talk-to")||!Global.sleepUntil(Rs2Dialogue::isInDialogue,5000))return fail("the "+skill+" tutor did not answer");
        BreakHandlerScript.setLockState(true);
        try{converse(toolOptions(skill));}finally{BreakHandlerScript.setLockState(false);}
        return await(x->n.getAnyOf().stream().anyMatch(id->x.getInventory().containsKey(id)),3000,"the "+skill+" tutor gave no "+n.getLabel());
    }
    private void converse(List<String> options) {
        for(int step=0;step<MAX_DIALOGUE_STEPS;step++) {
            if(!Global.sleepUntil(Rs2Dialogue::isInDialogue,2000))break;
            if(Rs2Dialogue.hasSelectAnOption()) {
                String pick=options.stream().filter(Rs2Dialogue::hasDialogueOption).findFirst().orElse(null);
                if(pick==null)break;react();if(!Rs2Dialogue.clickOption(pick))break;
                Global.sleepUntil(()->!Rs2Dialogue.hasSelectAnOption(),3000);continue;
            }
            String text=Rs2Dialogue.getDialogueText();if(text==null)break;
            Global.sleep((int)pace.readMs(text,random));Rs2Dialogue.clickContinue();
            Global.sleepUntil(()->!Rs2Dialogue.isInDialogue()||!text.equals(Rs2Dialogue.getDialogueText()),3000);
        }
    }
    private Outcome fail(String reason) {log.info("Account Starter: kit: {}",reason);return ++failures>=MAX_FAILURES?Outcome.parked(reason):Outcome.cont();}
    private static int carried(Need n,AccountSnapshot s) {return n.getAnyOf().stream().mapToInt(s::carried).sum();}
    private static int tutorId(Skill skill) {
        switch(skill){case FISHING:return NpcID.FINLAY;case WOODCUTTING:return NpcID.WILFRED;case MINING:return NpcID.MONLUM;default:return 0;}
    }
    static List<String> toolOptions(Skill skill) {
        switch(skill){case FISHING:return List.of("fishing tools");case WOODCUTTING:return List.of("any tools","Both please","An axe please","A tinderbox please");default:return List.of("have a pickaxe");}
    }
}
