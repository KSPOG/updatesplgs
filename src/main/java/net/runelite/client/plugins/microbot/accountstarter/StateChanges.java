package net.runelite.client.plugins.microbot.accountstarter;

import java.util.concurrent.atomic.AtomicLong;
import java.util.HashSet;
import java.util.Set;
import net.runelite.api.gameval.VarbitID;
import net.runelite.client.plugins.microbot.accountstarter.model.*;
import java.util.function.Supplier;
import net.runelite.api.gameval.InventoryID;

/** Event revisions only: no game reads, waits or actions in event callbacks. */
public enum StateChanges {
    SESSION, STATS, INVENTORY, EQUIPMENT, BANK, VARBITS, OBJECTS, LOOT, CONFIG;

    private final AtomicLong revision = new AtomicLong(1);
    public long revision() { return revision.get(); }
    public void changed() { revision.incrementAndGet(); }

    private static final Set<Integer> PROGRESS_IDS = new HashSet<>();
    static {
        PROGRESS_IDS.add(VarbitID.IRONMAN);
        PROGRESS_IDS.add(ApTask.PARTICIPATING);
        for (int id : ApTask.ALT_PATH_SELECTORS) PROGRESS_IDS.add(id);
        for (ApTask task : ApTask.values()) { PROGRESS_IDS.add(task.doneVarbit()); PROGRESS_IDS.add(task.f2pVarbit()); }
        for (ApPath path : ApPath.values()) { PROGRESS_IDS.add(path.doneVarbit()); PROGRESS_IDS.add(path.f2pVarbit()); }
        for (VoucherReward reward : VoucherReward.values()) PROGRESS_IDS.add(reward.varbit());
    }
    public static void varbitChanged(int id) {
        if (id < 0 || PROGRESS_IDS.contains(id)) VARBITS.changed();
    }
    public static void containerChanged(int id) {
        if (id == InventoryID.INV) INVENTORY.changed();
        else if (id == InventoryID.WORN) EQUIPMENT.changed();
        else if (id == InventoryID.BANK) BANK.changed();
    }

    /** Immutable cached value, owned by a single client thread; tick fallback bounds staleness. */
    public static final class Cache<T> {
        private T value;
        private int tick;
        private long revision, session;
        public T get(int now, StateChanges group, Supplier<T> read) {
            long rev = group.revision(), currentSession = SESSION.revision();
            if (value == null || tick != now || revision != rev || session != currentSession) {
                T next = read.get();
                value = next;
                tick = now;
                revision = rev;
                session = currentSession;
            }
            return value;
        }
        public void clear() { value = null; }
    }
}
