package net.runelite.client.plugins.microbot.accountstarter.logic;

import java.util.Set;
import net.runelite.api.gameval.ItemID;

public final class LootRules {
    public static final Set<Integer> BONES = Set.of(ItemID.BONES, ItemID.BIG_BONES);
    // Standard, combination and newer elemental runes. The caller still enforces world/members restrictions.
    public static final Set<Integer> RUNES = Set.of(ItemID.AIRRUNE, ItemID.WATERRUNE, ItemID.EARTHRUNE, ItemID.FIRERUNE,
            ItemID.MINDRUNE, ItemID.BODYRUNE, ItemID.CHAOSRUNE, ItemID.DEATHRUNE, ItemID.NATURERUNE, ItemID.LAWRUNE,
            ItemID.COSMICRUNE, ItemID.BLOODRUNE, ItemID.SOULRUNE, ItemID.ASTRALRUNE, ItemID.WRATHRUNE,
            ItemID.STEAMRUNE, ItemID.MISTRUNE, ItemID.DUSTRUNE, ItemID.SMOKERUNE, ItemID.MUDRUNE, ItemID.LAVARUNE,
            ItemID.SUNFIRERUNE, ItemID.AETHERRUNE);
    private LootRules() {}
    /** RecoveryLoot owns arrow/bone recovery; keep ordinary loot rules unchanged. */
    public static boolean takeOrdinary(int itemId, int quantity, Choices c, boolean ownArrow) {
        return !BONES.contains(itemId) && take(itemId, quantity, c, false);
    }
    public static boolean take(int itemId, int quantity, Choices c, boolean ownArrow) {
        if (quantity <= 0) return false;
        if (ownArrow || itemId == ItemID.COINS || itemId == ItemID.FEATHER || itemId == ItemID._4DOSE1ENERGY || itemId == ItemID._3DOSE1ENERGY || RUNES.contains(itemId)) return true;
        return BONES.contains(itemId) && c.isBury() && XpGuard.allowed(Action.BURY, c.getProtectedSkills());
    }
}
