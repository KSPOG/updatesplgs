package net.runelite.client.plugins.microbot.accountstarter.run;

import net.runelite.api.EquipmentInventorySlot;
import net.runelite.api.gameval.ItemID;
import net.runelite.api.gameval.VarPlayerID;
import net.runelite.api.gameval.VarbitID;
import net.runelite.client.plugins.microbot.util.dialogues.Rs2Dialogue;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import org.slf4j.LoggerFactory;
import net.runelite.api.gameval.NpcID;
import net.runelite.client.plugins.microbot.Microbot;

/** Server-side MBA progress, not the locally saved ordinal. */
public final class QuestProgress {
    private QuestProgress() {}
    public static int read() {
        return Microbot.getClientThread().runOnClientThreadOptional(() -> {
            int p = Microbot.getClient().getVarbitValue(VarbitID.MBA);
            int follower = Microbot.getClient().getVarpValue(VarPlayerID.FOLLOWER_NPC) >> 16;
            return encode(p, follower);
        }).orElse(-1);
    }
    public static int encode(int p, int follower) {
        if (p < 0 || p > 30 || (p & 1) != 0) return -1;
        return p * 4 + (follower == NpcID.MBA_MUDFOOT_FOLLOWER ? 1 : follower == NpcID.MBA_MUDFOOT_FOLLOWER_SPEAR ? 2 : 0);
    }
    public static int stage(int state) {
        if (state < 0) return -1;
        int p = state / 4;
        if (p <= 2) return 0;
        if (p == 4) return 1;
        if (p == 6) return 2;
        if (p == 8) return 3;
        if (p <= 14) return 4;
        if (p <= 20) return 5;
        if (p <= 26) return 6;
        return 7;
    }
    /** 0=normal activity, 1=Harlan, 2=initial Mudfoot, 3/4/5=outlaw post-fight or follower recovery. */
    public static int route(int state) {
        if (state < 0) return 0;
        int p = state / 4, follower = state % 4;
        if (p == 8) return 1;
        if (p == 6 && follower != 1) return 2;
        if (p == 14 || (p == 16 && follower != 2)) return 3;
        if (p == 20 || (p == 22 && follower != 2)) return 4;
        if (p == 26 || (p == 28 && follower != 2)) return 5;
        return 0;
    }
    public static void logTransition(int before, int after) {
        LoggerFactory.getLogger(QuestProgress.class).info("Account Starter: MBA progress {} -> {}; follower state {}", before < 0 ? -1 : before / 4, after / 4, after % 4);
    }
    private static final int[] STAB = {ItemID.BRONZE_SWORD, ItemID.IRON_SWORD, ItemID.BRONZE_DAGGER, ItemID.IRON_DAGGER};
    public static boolean equipStabIfUnarmed(int state) {
        if (state < 0 || state / 4 != 10 || Rs2Dialogue.isInDialogue() || Rs2Player.getInteracting() != null || Rs2Player.isMoving() || Rs2Equipment.isWearing(EquipmentInventorySlot.WEAPON)) return false;
        for (int id : STAB) if (Rs2Inventory.hasItem(id)) return Rs2Inventory.wield(id);
        return false;
    }
    /** Last defeated outlaw, while still in its post-fight phase. */
    public static int lootStage(int state) {
        if (state < 0) return 0;
        switch (state / 4) {
            case 14: case 16: return 3;
            case 20: case 22: return 4;
            case 26: case 28: return 5;
            default: return 0;
        }
    }
}
