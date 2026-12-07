package net.runelite.client.plugins.microbot.accountstarter.run;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import net.runelite.api.*;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.gameval.ItemID;
import net.runelite.api.gameval.VarPlayerID;
import net.runelite.api.gameval.VarbitID;
import net.runelite.api.widgets.Widget;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.globval.enums.InterfaceTab;
import net.runelite.client.plugins.microbot.accountstarter.StateChanges;
import net.runelite.client.plugins.microbot.accountstarter.Performance;
import net.runelite.client.plugins.microbot.accountstarter.logic.Action;
import net.runelite.client.plugins.microbot.accountstarter.logic.StyleResolver;
import net.runelite.client.plugins.microbot.accountstarter.logic.XpGuard;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.combat.Rs2Combat;
import net.runelite.client.plugins.microbot.util.magic.Rs2CombatSpells;
import net.runelite.client.plugins.microbot.util.magic.Rs2Magic;
import net.runelite.client.plugins.microbot.util.tabs.Rs2Tab;
import net.runelite.client.plugins.microbot.util.widget.Rs2Widget;

public final class CombatStyle {
    private static final int RAPID_BUTTON = 1;
    private static final int[] BUTTONS = {InterfaceID.CombatInterface._0, InterfaceID.CombatInterface._1, InterfaceID.CombatInterface._2, InterfaceID.CombatInterface._3};
    private static final int[] LABELS = {InterfaceID.CombatInterface._0_TEXT, InterfaceID.CombatInterface._1_TEXT, InterfaceID.CombatInterface._2_TEXT, InterfaceID.CombatInterface._3_TEXT};
    private static final String[] NONE = {};
    private static final Map<Integer,String[]> definitions = new HashMap<>(); // client thread only
    private static Client definitionClient;
    private static long definitionSession;
    private CombatStyle() {}

    /** Null when confirmed; never permit attacking with an unverified style. */
    public static String ensure(Action a, Set<Skill> protectedSkills, Rs2CombatSpells spell) {
        if (!XpGuard.allowed(a, protectedSkills)) return a + " would train a protected skill";
        if (a == Action.MAGIC_CAST) {
            if (!Rs2Combat.setAutoCastSpell(spell, false) || Rs2Magic.getCurrentAutoCastSpell() != spell)
                return "could not autocast " + spell + " (needs a staff and the runes)";
        } else if (!safe(a, protectedSkills, a == Action.RANGED_RAPID)) {
            // Native switchTo already confirms the selected tab. No duplicate external wait.
            if (!Rs2Tab.switchTo(InterfaceTab.COMBAT)) return "the combat tab did not open";
            int i = Microbot.getClientThread().runOnClientThreadOptional(() -> {
                Client c = Microbot.getClient();
                String[] labels = new String[LABELS.length];
                for (int j=0;j<labels.length;j++) {
                    Widget w=c.getWidget(LABELS[j]);
                    labels[j]=w==null || w.isHidden() || w.getText()==null ? "" : w.getText();
                }
                return StyleResolver.indexFor(a, labels, types(c), protectedSkills);
            }).orElse(-1);
            if (i < 0 || i >= BUTTONS.length) return "the wielded weapon has no style for " + a;
            if (Microbot.getVarbitPlayerValue(VarPlayerID.COM_MODE) != i) {
                Rs2Widget.clickWidget(BUTTONS[i]);
                Global.sleepUntil(() -> Microbot.getVarbitPlayerValue(VarPlayerID.COM_MODE) == i, 2400);
            }
        }
        return safe(a, protectedSkills, a == Action.RANGED_RAPID) ? null : "the combat style did not change to " + a;
    }

    /** Exact Stab label, not merely the XP category. */
    public static String ensureStab(Set<Skill> protectedSkills) {
        if (!Rs2Tab.switchTo(InterfaceTab.COMBAT)) return "could not open combat tab for Stab";
        int index = Microbot.getClientThread().runOnClientThreadOptional(() -> stabIndex(Microbot.getClient(), protectedSkills)).orElse(-1);
        if (index < 0) {
            for (int id : new int[]{ItemID.BRONZE_SWORD, ItemID.IRON_SWORD, ItemID.BRONZE_DAGGER, ItemID.IRON_DAGGER}) {
                if (!net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment.isWearing(id) && net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory.hasItem(id)) {
                    if (!net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory.wield(id) || !Global.sleepUntil(() -> net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment.isWearing(id), 2400)) return "could not equip stab weapon";
                    if (!Rs2Tab.switchTo(InterfaceTab.COMBAT)) return "could not reopen combat tab for Stab";
                    index = Microbot.getClientThread().runOnClientThreadOptional(() -> stabIndex(Microbot.getClient(), protectedSkills)).orElse(-1);
                    break;
                }
            }
            if (index < 0) return "no safe Stab option on equipped weapon";
        }
        final int selected = index;
        if (Microbot.getVarbitPlayerValue(VarPlayerID.COM_MODE) != selected) {
            Rs2Widget.clickWidget(BUTTONS[selected]);
            Global.sleepUntil(() -> Microbot.getVarbitPlayerValue(VarPlayerID.COM_MODE) == selected, 2400);
        }
        return Microbot.getClientThread().runOnClientThreadOptional(() -> {
            Client c = Microbot.getClient();
            return c.getVarpValue(VarPlayerID.COM_MODE) == selected && stabIndex(c, protectedSkills) == selected;
        }).orElse(false) ? null : "Stab not confirmed";
    }
    private static int stabIndex(Client c, Set<Skill> protectedSkills) {
        String[] labels = new String[LABELS.length];
        for (int i=0;i<labels.length;i++) {
            Widget w=c.getWidget(LABELS[i]);
            labels[i]=w==null || w.isHidden() ? null : w.getText();
        }
        return stabIndex(labels, types(c), protectedSkills);
    }
    public static int stabIndex(String[] labels, String[] types, Set<Skill> protectedSkills) {
        for (int i=0;i<Math.min(labels.length,types.length);i++) {
            if (!"Stab".equalsIgnoreCase(labels[i])) continue;
            for (Action a : new Action[]{Action.MELEE_ACCURATE, Action.MELEE_AGGRESSIVE, Action.MELEE_DEFENSIVE})
                if (StyleResolver.safe(i, 0, types, a, protectedSkills)) return i;
        }
        return -1;
    }
    public static boolean activeSafe(Action a, Set<Skill> protectedSkills) { return safe(a, protectedSkills, false); }
    private static boolean safe(Action a, Set<Skill> protectedSkills, boolean rapid) {
        long t=Performance.STYLE.begin();
        try{return Microbot.getClientThread().runOnClientThreadOptional(() -> {
            Client c = Microbot.getClient();
            int mode = c.getVarpValue(VarPlayerID.COM_MODE), def = c.getVarbitValue(VarbitID.AUTOCAST_DEFMODE);
            return (!rapid || mode == RAPID_BUTTON) && StyleResolver.safe(mode, def, types(c), a, protectedSkills);
        }).orElse(false);}finally{Performance.STYLE.end(t);}
    }
    static String[] xpTypes() {
        return Microbot.getClientThread().runOnClientThreadOptional(() -> types(Microbot.getClient()).clone()).orElse(NONE);
    }
    private static String[] types(Client c) {
        long session=StateChanges.SESSION.revision();
        if (definitionClient!=c || definitionSession!=session) { definitions.clear(); definitionClient=c; definitionSession=session; }
        int category=c.getVarbitValue(VarbitID.COMBAT_WEAPON_CATEGORY);
        String[] cached=definitions.get(category);
        if(cached!=null) return cached;
        EnumComposition all=c.getEnum(EnumID.WEAPON_STYLES);
        int styles=all==null ? -1 : all.getIntValue(category);
        EnumComposition values=styles==-1 ? null : c.getEnum(styles);
        int[] structs=values==null ? null : values.getIntVals();
        if(structs==null || structs.length==0) return NONE;
        String[] out=new String[structs.length];
        boolean complete=true;
        for(int i=0;i<structs.length;i++) {
            StructComposition s=c.getStructComposition(structs[i]);
            out[i]=s==null ? null : s.getStringValue(ParamID.ATTACK_STYLE_NAME);
            complete &= s!=null;
        }
        if(complete) definitions.put(category,out);
        return out;
    }
}
