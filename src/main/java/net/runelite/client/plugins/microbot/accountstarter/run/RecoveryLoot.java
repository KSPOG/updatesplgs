package net.runelite.client.plugins.microbot.accountstarter.run;

import java.util.*;
import net.runelite.api.TileItem;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.ItemID;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.accountstarter.*;
import net.runelite.client.plugins.microbot.accountstarter.logic.*;
import net.runelite.client.plugins.microbot.api.tileitem.models.Rs2TileItemModel;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.dialogues.Rs2Dialogue;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Recover owned ammunition and bones independently of the ordinary kill loot window. */
public final class RecoveryLoot {
    private static final Logger log = LoggerFactory.getLogger(RecoveryLoot.class);
    public static final int RADIUS = 15, MAX_ATTEMPTS = 2;
    private static final Set<Integer> ARROWS = Set.of(ItemID.BRONZE_ARROW, ItemID.IRON_ARROW,
            ItemID.STEEL_ARROW, ItemID.MITHRIL_ARROW, ItemID.ADAMANT_ARROW, ItemID.RUNE_ARROW, ItemID.AIDE_ARROW);
    private final Map<TileItem, int[]> failed = new IdentityHashMap<>();
    private PendingAction<Rs2TileItemModel> pending;
    private int before;
    private long session = -1, emptyRevision = -1;
    private WorldPoint emptyAt;
    private int emptyMode;
    private AccountStarterConfig config;

    public static boolean wanted(int id, boolean arrows, boolean bones) {
        return arrows && ARROWS.contains(id) || bones && LootRules.BONES.contains(id);
    }
    public static boolean eligible(int id, int quantity, boolean owned, boolean member,
                                   boolean reachable, boolean fits, boolean arrows, boolean bones) {
        return quantity > 0 && owned && !member && reachable && fits && wanted(id, arrows, bones);
    }
    public static boolean mayRetry(int attempts, int previousQuantity, int quantity) {
        return previousQuantity != quantity || attempts < MAX_ATTEMPTS;
    }
    private boolean retry(Rs2TileItemModel item) {
        int[] f = failed.get(item.getTileItem());
        return f == null || mayRetry(f[0], f[1], item.getQuantity());
    }
    private void failure(Rs2TileItemModel item) {
        int q = item.getQuantity();
        int[] f = failed.get(item.getTileItem());
        int attempts = f != null && f[1] == q ? f[0] + 1 : 1;
        failed.put(item.getTileItem(), new int[]{attempts, q});
        log.debug("Account Starter: recovery pickup unconfirmed: item={} tile={} attempt={}/{}", item.getId(), item.getWorldLocation(), attempts, MAX_ATTEMPTS);
        emptyRevision = -1;
    }
    private void reset(long newSession) {
        session = newSession;
        pending = null;
        failed.clear();
        emptyRevision = -1;
    }
    private boolean safe() {
        return !Rs2Dialogue.isInDialogue() && Rs2Player.getInteracting() == null && Attackers.onUs(-1) == null;
    }
    private static boolean fits(Rs2TileItemModel i, AccountSnapshot s) {
        return s.getFreeSlots() > 0 || i.isStackable() && s.carried(i.getId()) > 0;
    }
    private boolean live(Rs2TileItemModel i, boolean arrows, boolean bones) {
        return Microbot.getClientThread().runOnClientThreadOptional(() -> {
            var player = Microbot.getClient().getLocalPlayer();
            if (player == null || player.getWorldView() != i.getWorldView() || i.getTile() == null
                    || i.getTile().getGroundItems() == null || i.getTile().getGroundItems().stream().noneMatch(t -> t == i.getTileItem())) return false;
            WorldPoint at = i.getWorldLocation(), me = player.getWorldLocation();
            return me != null && at != null && at.distanceTo(me) <= RADIUS && eligible(i.getId(), i.getQuantity(), i.isOwned(),
                    i.isMembers(), Reach.tiles().contains(at), Rs2Inventory.emptySlotCount() > 0 || i.isStackable() && Rs2Inventory.itemQuantity(i.getId()) > 0,
                    arrows, bones);
        }).orElse(false);
    }
    public boolean recover(AccountSnapshot s, Choices choices, boolean configuredArrows, ApPace pace, Random random) {
        long currentSession = StateChanges.SESSION.revision();
        if (session != currentSession) reset(currentSession);
        if (config == null && Microbot.getConfigManager() != null) config = Microbot.getConfigManager().getConfig(AccountStarterConfig.class);
        boolean arrows = config == null ? configuredArrows : config.pickUpArrows();
        boolean bones = choices.isBury() && XpGuard.allowed(Action.BURY, choices.getProtectedSkills())
                && (config == null || config.buryBones() && XpGuard.allowed(Action.BURY, PatchSupport.choices(config).getProtectedSkills()));
        if (!arrows && !bones) { pending = null; return false; }
        if (pending != null) {
            Rs2TileItemModel item = pending.target;
            if (!pending.valid() || !wanted(item.getId(), arrows, bones)) pending = null;
            else if (Rs2Inventory.itemQuantity(item.getId()) > before) {
                failed.remove(item.getTileItem()); pending = null; emptyRevision = -1;
            } else if (pending.expired()) { failure(item); pending = null; }
            else if (safe()) return true;
            else { pending = null; return false; }
        }
        WorldPoint me = s.getLocation();
        if (me == null || PatchSupport.combatBusy()) return false;
        long revision = StateChanges.LOOT.revision();
        int mode = (arrows ? 1 : 0) | (bones ? 2 : 0);
        if (revision == emptyRevision && mode == emptyMode && me.equals(emptyAt)) return false;
        if (!safe()) return false;
        Rs2TileItemModel best = Microbot.getClientThread().runOnClientThreadOptional(() -> select(s, me, arrows, bones)).orElse(null);
        if (best == null) { emptyRevision = revision; emptyAt = me; emptyMode = mode; return false; }
        Global.sleep((int) pace.reactionMs(random));
        if (currentSession != StateChanges.SESSION.revision() || !safe() || PatchSupport.combatBusy()) return false;
        boolean arrowsNow = arrows && (config == null || config.pickUpArrows());
        boolean bonesNow = bones && (config == null || config.buryBones() && XpGuard.allowed(Action.BURY, PatchSupport.choices(config).getProtectedSkills()));
        if (!wanted(best.getId(), arrowsNow, bonesNow)) return false;
        if (!live(best, arrowsNow, bonesNow)) { failure(best); return true; }
        before = Rs2Inventory.itemQuantity(best.getId());
        PendingAction<Rs2TileItemModel> next = PendingAction.forDistance(best, best.getWorldLocation().distanceTo(me));
        if (best.pickup()) pending = next;
        else failure(best);
        return true;
    }
    public static int priority(int id, int distance) {
        return distance + (ARROWS.contains(id) ? 0 : RADIUS + 1);
    }
    private Rs2TileItemModel select(AccountSnapshot s, WorldPoint me, boolean arrows, boolean bones) {
        Set<WorldPoint> reach = Reach.tiles();
        List<Rs2TileItemModel> nearby = Microbot.getRs2TileItemCache().query().fromWorldView().within(me, RADIUS)
                .where(i -> wanted(i.getId(), arrows, bones) && i.isOwned()).toList();
        Set<TileItem> present = Collections.newSetFromMap(new IdentityHashMap<>());
        Rs2TileItemModel best = null;
        int bestScore = Integer.MAX_VALUE;
        for (Rs2TileItemModel i : nearby) {
            present.add(i.getTileItem());
            WorldPoint at = i.getWorldLocation();
            if (at == null || !retry(i) || !eligible(i.getId(), i.getQuantity(), i.isOwned(), i.isMembers(), reach.contains(at), fits(i,s), arrows,bones)) continue;
            int score = priority(i.getId(), at.distanceTo(me));
            if (score < bestScore) { best = i; bestScore = score; }
        }
        failed.keySet().retainAll(present);
        return best;
    }
}
