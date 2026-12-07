package net.runelite.client.plugins.microbot.accountstarter.run;

import java.util.ArrayList;
import java.util.List;
import net.runelite.api.EquipmentInventorySlot;
import net.runelite.client.game.ItemStats;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.dialogues.Rs2Dialogue;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.spellbook.SpellbookPlugin;
import org.slf4j.LoggerFactory;

/** Prepare before travelling to the warrior; never remove a weapon or ammunition as armour. */
public final class WarriorPreparation {
    private WarriorPreparation() {}
    public static boolean required(int state) { return state >= 0 && (state / 4 == 22 || state / 4 == 24); }
    public static boolean negativeArmour(int slot, int magicAttack) {
        return slot != EquipmentInventorySlot.WEAPON.getSlotIdx() && slot != EquipmentInventorySlot.AMMO.getSlotIdx() && magicAttack < 0;
    }
    public static boolean idle() { return !Rs2Dialogue.isInDialogue() && Rs2Player.getInteracting() == null && !Rs2Player.isMoving() && !Rs2Player.isAnimating(); }
    private static boolean reordered(SpellbookPlugin plugin) {
        return Microbot.getPluginManager().isPluginEnabled(plugin) || Microbot.getPluginManager().isActive(plugin);
    }
    /** Null means ready. Native plugin toggles are dispatched asynchronously to Swing. */
    public static String prepare() {
        SpellbookPlugin plugin = Microbot.getPlugin(SpellbookPlugin.class);
        if (plugin != null && reordered(plugin)) {
            Microbot.stopPlugin(plugin);
            if (!Global.sleepUntil(() -> !reordered(plugin), 3000)) return "could not disable Spellbook plugin";
            LoggerFactory.getLogger(WarriorPreparation.class).info("Account Starter: warrior: Spellbook plugin disabled");
        }
        // ItemManager resolves item definitions: inspect the equipment snapshot on the client thread.
        List<Integer> remove = Microbot.getClientThread().runOnClientThreadOptional(() -> {
            List<Rs2ItemModel> equipped = Rs2Equipment.items();
            if (equipped == null) return null;
            List<Integer> ids = new ArrayList<>();
            for (Rs2ItemModel item : equipped) {
                if (item == null || item.getId() <= 0 || !negativeArmour(item.getSlot(), -1)) continue;
                ItemStats stats = Microbot.getItemManager().getItemStats(item.getId());
                if (stats == null || stats.getEquipment() == null) {
                    LoggerFactory.getLogger(WarriorPreparation.class).warn("Account Starter: warrior: magic bonus unavailable for equipped item {}", item.getId());
                    return null;
                }
                if (negativeArmour(item.getSlot(), stats.getEquipment().getAmagic())) ids.add(item.getId());
            }
            return ids;
        }).orElse(null);
        if (remove == null) return "could not read equipped item magic bonuses";
        if (Rs2Inventory.emptySlotCount() < remove.size()) return "not enough inventory space to remove magic-penalty armour";
        for (int id : remove) {
            if (!Rs2Equipment.isWearing(id)) continue;
            if (!Rs2Equipment.unEquip(id) || !Global.sleepUntil(() -> !Rs2Equipment.isWearing(id), 2400)) return "could not remove magic-penalty item " + id;
            LoggerFactory.getLogger(WarriorPreparation.class).info("Account Starter: warrior: removed magic-penalty item {}", id);
        }
        return null;
    }
}
