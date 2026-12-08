package net.runelite.client.plugins.microbot.accountstarter.run;

import java.util.*;
import net.runelite.api.Skill;
import net.runelite.client.plugins.microbot.accountstarter.logic.AccountSnapshot;
import net.runelite.client.plugins.microbot.accountstarter.logic.GearPlan;
import net.runelite.client.plugins.microbot.accountstarter.logic.Need;
import net.runelite.client.plugins.microbot.util.magic.Rs2CombatSpells;

/** Rune requirements for the F2P strike spells used by Account Starter. */
public final class RuneSupply {
    private RuneSupply() {}
    private static final Rs2CombatSpells[] SPELLS = {Rs2CombatSpells.FIRE_STRIKE,
        Rs2CombatSpells.EARTH_STRIKE, Rs2CombatSpells.WATER_STRIKE, Rs2CombatSpells.WIND_STRIKE};
    private static final int[] LEVELS = {13, 9, 5, 1};

    public static Map<Integer,Integer> required(Rs2CombatSpells spell, Map<Integer,Integer> equipment) {
        Map<Integer,Integer> cost = new TreeMap<>(GearPlan.cost(spell));
        cost.keySet().removeIf(id -> GearPlan.staffFor(id) != 0 && equipment.containsKey(GearPlan.staffFor(id)));
        return cost;
    }
    public static int casts(Rs2CombatSpells spell, Map<Integer,Integer> equipment, Map<Integer,Integer> runes) {
        int count = Integer.MAX_VALUE;
        for (Map.Entry<Integer,Integer> e : required(spell, equipment).entrySet())
            count = Math.min(count, runes.getOrDefault(e.getKey(), 0) / e.getValue());
        return count;
    }
    /** Both the inventory and owned-map snapshots contain canonical noted quantities. */
    public static int usableCasts(AccountSnapshot s, Rs2CombatSpells spell, Map<Integer,Integer> runes) {
        int count = Integer.MAX_VALUE;
        for (Map.Entry<Integer,Integer> e : required(spell,s.getEquipment()).entrySet()) {
            int id=e.getKey();
            count=Math.min(count,Math.max(0,runes.getOrDefault(id,0)-s.getNotedInventory().getOrDefault(id,0))/e.getValue());
        }
        return count;
    }
    public static boolean canRestock(AccountSnapshot s, Rs2CombatSpells spell) {
        if (spell == null) return false;
        Map<Integer,Integer> available = new HashMap<>(s.getInventory());
        s.getBank().forEach((id,qty) -> available.merge(id,qty,(a,b) -> (int)Math.min(Integer.MAX_VALUE,(long)a+b)));
        return !s.isBankKnown() || casts(spell,s.getEquipment(),available) > 0;
    }
    public static Rs2CombatSpells select(AccountSnapshot s, Rs2CombatSpells previous, Rs2CombatSpells planned) {
        if (previous != null && usableCasts(s,previous,s.getInventory()) > 0) return previous;
        if (planned != null && usableCasts(s,planned,s.getInventory()) > 0) return planned;
        int level = s.getLevels().getOrDefault(Skill.MAGIC,1);
        for (int i=0;i<SPELLS.length;i++) if (level>=LEVELS[i] && usableCasts(s,SPELLS[i],s.getInventory())>0) return SPELLS[i];
        return planned;
    }
    public static boolean isRuneNeed(Need n) { return "runes".equals(n.getLabel()); }
    public static List<Need> activeNeeds(List<Need> original, AccountSnapshot s, Rs2CombatSpells spell) {
        List<Need> needs = new ArrayList<>();
        for (Need n : original) if (!isRuneNeed(n)) needs.add(n);
        required(spell,s.getEquipment()).forEach((id,per) -> needs.add(new Need("runes",Set.of(id),per,null,id,"rune "+id,per,per)));
        return needs;
    }
    public static Set<Integer> stackIds(List<Need> needs) {
        Set<Integer> ids = new TreeSet<>();
        for (Need n : needs) if (isRuneNeed(n)) ids.addAll(n.getAnyOf());
        return ids;
    }
    public static boolean bankHasStack(AccountSnapshot s, Set<Integer> ids) {
        return !ids.isEmpty() && (!s.isBankKnown() || ids.stream().anyMatch(id -> s.getBank().getOrDefault(id,0)>0));
    }
}
