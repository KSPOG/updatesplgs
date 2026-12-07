package net.runelite.client.plugins.microbot.accountstarter.run;

import java.util.*;
import net.runelite.api.*;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.InventoryID;
import net.runelite.api.gameval.ItemID;
import net.runelite.api.gameval.VarPlayerID;
import net.runelite.api.gameval.VarbitID;
import org.slf4j.LoggerFactory;
import net.runelite.client.game.ItemManager;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.accountstarter.StateChanges;
import net.runelite.client.plugins.microbot.accountstarter.Performance;
import net.runelite.client.plugins.microbot.accountstarter.logic.*;
import net.runelite.client.plugins.microbot.accountstarter.model.*;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;

public final class SnapshotReader {
    private static final Set<Integer> KIT_ONLY = Set.of(ItemID.IRON_MED_HELM, ItemID.IRON_CHAINBODY, ItemID.IRON_PLATELEGS,
            ItemID.IRON_LONGSWORD, ItemID.BLACK_ROBE, ItemID.BLACK_SKIRT);
    private static final List<ApTask> COMBAT_TASKS = ApTask.of(ApPath.COMBAT);
    private static final Skill[] SKILLS = Skill.values();
    private static final WorldPoint NOWHERE = new WorldPoint(0, 0, 0);
    private final ItemManager itemManager;
    private final ResumeState state;
    private final StateChanges.Cache<Stats> stats = new StateChanges.Cache<>();
    private final StateChanges.Cache<Inventory> inventory = new StateChanges.Cache<>();
    private final StateChanges.Cache<Map<Integer, Integer>> equipment = new StateChanges.Cache<>();
    private final StateChanges.Cache<Progress> progress = new StateChanges.Cache<>();
    private final StateChanges.Cache<Boolean> quest = new StateChanges.Cache<>();
    private int bankEpoch = -1, world = -1;
    private volatile int lastTick;
    private int initialQuestProgress;
    private boolean reportInitialQuest;
    private long bankRevision, session;
    private Map<Integer, Integer> bank = Map.of();

    public SnapshotReader(ItemManager itemManager, ResumeState state) {
        this.itemManager = itemManager;
        this.state = state;
    }

    public AccountSnapshot read(boolean bankKnown) {
        long t=Performance.SNAPSHOT.begin();
        try{
            AccountSnapshot snapshot=Microbot.getClientThread().invoke(() -> readNow(Microbot.getClient(), bankKnown));
            if(reportInitialQuest){reportInitialQuest=false;LoggerFactory.getLogger(SnapshotReader.class).info("Account Starter: initial MBA progress={} (quest state from account snapshot: {})",initialQuestProgress,snapshot.isMudfootToDo()?"unfinished":"finished");}
            return snapshot;
        }
        finally{Performance.SNAPSHOT.end(t);}
    }

    public int getLastTick() { return lastTick; }

    private AccountSnapshot readNow(Client client, boolean bankKnown) {
        Player me = client.getLocalPlayer();
        boolean loggedIn = client.getGameState() == GameState.LOGGED_IN && me != null;
        long currentSession = StateChanges.SESSION.revision();
        if (!loggedIn || session != currentSession || world != client.getWorld()) {
            stats.clear(); inventory.clear(); equipment.clear(); progress.clear(); quest.clear();
            bank = Map.of(); bankEpoch = -1;
            session = currentSession; world = client.getWorld();
            if(loggedIn){initialQuestProgress=client.getVarbitValue(VarbitID.MBA);reportInitialQuest=true;}
        }
        int tick = lastTick = client.getTickCount();
        Stats st = stats.get(tick, StateChanges.STATS, () -> new Stats(client));
        Inventory items = inventory.get(tick, StateChanges.INVENTORY, () -> new Inventory(client.getItemContainer(InventoryID.INV)));
        Map<Integer, Integer> inv = items.items, worn = equipment.get(tick, StateChanges.EQUIPMENT,
                () -> container(client.getItemContainer(InventoryID.WORN)));
        int epoch = Rs2Bank.getBankLiveEpoch();
        long revision = StateChanges.BANK.revision();
        if (!bankKnown || !loggedIn) { bank = Map.of(); bankEpoch = -1; }
        else if (epoch != bankEpoch || revision != bankRevision) {
            Map<Integer, Integer> updated = new HashMap<>();
            for (Rs2ItemModel m : Rs2Bank.bankItems()) if (m.getQuantity() > 0)
                updated.merge(itemManager.canonicalize(m.getId()), m.getQuantity(), Integer::sum);
            bank = Collections.unmodifiableMap(updated);
            bankEpoch = epoch; bankRevision = revision;
        }
        Progress p = progress.get(tick, StateChanges.VARBITS, () -> ProgressReader.read(client::getVarbitValue));
        // Mudfoot is not represented in this client's QuestHelperQuest cache. Keep the authoritative check.
        boolean mudfootDone = quest.get(tick, StateChanges.SESSION,
                () -> Quest.MUDFOOTS_BIG_ADVENTURE.getState(client) == QuestState.FINISHED);
        boolean kit = state.isStarterKitClaimed() || owned(ApTask.STARTER_KIT_ID, inv, worn, bank);
        if (!kit) for (int id : KIT_ONLY) if (owned(id, inv, worn, bank)) { kit = true; break; }
        if (!kit) for (ApTask task : COMBAT_TASKS) if (p.of(task) != TaskState.NOT_DONE) { kit = true; break; }
        return AccountSnapshot.builder().loggedIn(loggedIn).levels(st.levels).xp(st.xp).inventory(inv)
                .notedInventory(items.noted).equipment(worn).bank(bank).bankKnown(bankKnown).freeSlots(28 - items.used)
                .coins(inv.getOrDefault(ItemID.COINS, 0) + bank.getOrDefault(ItemID.COINS, 0))
                .progress(p).location(me == null ? NOWHERE : me.getWorldLocation()).starterKitClaimed(kit)
                .mudfootToDo(!mudfootDone).harlanReady(mudfootDone && HarlanClaim.ready(System.currentTimeMillis())).build();
    }

    private static final class Stats {
        final Map<Skill, Integer> levels, xp;
        Stats(Client client) {
            Map<Skill, Integer> l = new EnumMap<>(Skill.class), x = new EnumMap<>(Skill.class);
            for (Skill s : SKILLS) { l.put(s, client.getRealSkillLevel(s)); x.put(s, client.getSkillExperience(s)); }
            levels = Collections.unmodifiableMap(l); xp = Collections.unmodifiableMap(x);
        }
    }
    private final class Inventory {
        final Map<Integer, Integer> items, noted;
        final int used;
        Inventory(ItemContainer c) {
            Map<Integer, Integer> inv = new HashMap<>(), notes = new HashMap<>();
            int slots = 0;
            if (c != null) for (Item i : c.getItems()) {
                if (i.getId() <= 0) continue;
                slots++;
                if (i.getQuantity() <= 0) continue;
                int canon = itemManager.canonicalize(i.getId());
                inv.merge(canon, i.getQuantity(), Integer::sum);
                if (canon != i.getId()) notes.merge(canon, i.getQuantity(), Integer::sum);
            }
            items = Collections.unmodifiableMap(inv); noted = Collections.unmodifiableMap(notes); used = slots;
        }
    }
    private Map<Integer, Integer> container(ItemContainer c) {
        Map<Integer, Integer> m = new HashMap<>();
        if (c != null) for (Item i : c.getItems()) if (i.getId() > 0 && i.getQuantity() > 0)
            m.merge(itemManager.canonicalize(i.getId()), i.getQuantity(), Integer::sum);
        return Collections.unmodifiableMap(m);
    }
    private static boolean owned(int id, Map<Integer, Integer> inv, Map<Integer, Integer> worn, Map<Integer, Integer> bank) {
        return inv.containsKey(id) || worn.containsKey(id) || bank.containsKey(id);
    }
}
