package net.runelite.client.plugins.microbot.accountstarter.run;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.function.Function;
import net.runelite.api.Skill;
import net.runelite.client.plugins.microbot.ScriptPauseController;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.client.plugins.microbot.accountstarter.logic.AccountSnapshot;
import net.runelite.client.plugins.microbot.accountstarter.logic.ApPace;
import net.runelite.client.plugins.microbot.accountstarter.logic.Choices;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.dialogues.Rs2Dialogue;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.widget.Rs2Widget;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class LampActivity implements Activity {
    private static final Logger log = LoggerFactory.getLogger(LampActivity.class);
    private final Choices choices;
    private final int lampId;
    private final String lampName;
    private final Function<Map<Skill, Integer>, Optional<Skill>> pick;
    private final ApPace pace;
    private final Random random;
    private Skill selected;
    private int carried = -1;
    private long deadline, nextClick;
    private boolean cleared;

    public LampActivity(Choices choices, int lampId, String lampName,
                        Function<Map<Skill, Integer>, Optional<Skill>> pick, ApPace pace, Random random) {
        this.choices = choices;
        this.lampId = lampId;
        this.lampName = lampName;
        this.pick = pick;
        this.pace = pace;
        this.random = random;
    }

    @Override public String describe() { return "Rubbing the " + lampName; }

    @Override public Outcome tick(AccountSnapshot s) {
        int count = Rs2Inventory.count(lampId);
        if (count == 0) return Outcome.done(lampName + " used");
        long now = activeMillis();
        if (carried != count) {
            if (carried > count) log.info("Account Starter: {} rubbed on {}", lampName, selected);
            carried = count;
            selected = pick.apply(s.getLevels()).orElse(null);
            deadline = now + 30_000;
            nextClick = 0;
        }
        if (selected == null || choices.getProtectedSkills().contains(selected))
            return Outcome.failed("the " + lampName + " has no chosen skill to go to");
        if (now < nextClick && now < deadline) return Outcome.cont();
        String name = selected.getName();
        String question = String.valueOf(Rs2Dialogue.getQuestion()).toLowerCase(Locale.ROOT);
        boolean confirmation = question.contains("are you sure") && question.contains("lamp");
        boolean selection = Rs2Dialogue.hasDialogueOption(name + ".", true) || Rs2Dialogue.hasDialogueOption(name, true);
        boolean more = Rs2Dialogue.hasDialogueOption("More options...", true);
        if (now >= deadline) return Outcome.failed("could not use " + lampName + " on " + name + "; last question: " + question);
        nextClick = now + Math.max(650, pace.reactionMs(random));
        if (confirmation) {
            boolean matches = question.contains(name.toLowerCase(Locale.ROOT));
            // Confirmation may already be open when a new activity starts. Never accept a different skill.
            if (Rs2Dialogue.hasDialogueOption(matches ? "Yes" : "No", false)) {
                Rs2Dialogue.clickOption(matches ? "Yes" : "No", false);
                nextClick = now + 1500;
            }
        } else if (xpWindowOpen()) {
            int component = component(selected);
            boolean clicked = Rs2Widget.clickWidget(name, Optional.of(InterfaceID.XPREWARD), 0, true)
                    || (component != -1 && Rs2Widget.clickWidget(component));
            if (clicked) {
                Global.sleep((int) Math.min(500, pace.reactionMs(random)));
                if (!Rs2Widget.clickWidget("Confirm", Optional.of(InterfaceID.XPREWARD), 0, false))
                    Rs2Widget.clickWidget(InterfaceID.Xpreward.CONFIRM);
                nextClick = activeMillis() + 1500;
            }
        } else if (selection) {
            Rs2Dialogue.clickOption(Rs2Dialogue.hasDialogueOption(name + ".", true) ? name + "." : name, true);
        } else if (more) {
            Rs2Dialogue.clickOption("More options...", true);
        } else if (!Rs2Dialogue.hasSelectAnOption()) {
            if (!cleared && Rs2Dialogue.isInDialogue()) Dialogs.close();
            cleared = true;
            Rs2Inventory.interact(lampId, "Rub");
        } else if (!cleared) {
            Dialogs.close();
            cleared = true;
        }
        return Outcome.cont();
    }

    private static long activeMillis() { return ScriptPauseController.activeTimeNanos() / 1_000_000L; }

    private static boolean xpWindowOpen() { return Rs2Widget.isWidgetVisible(InterfaceID.Xpreward.UNIVERSE); }

    private static int component(Skill s) {
        switch (s) {
            case FISHING: return InterfaceID.Xpreward.FISHING;
            case WOODCUTTING: return InterfaceID.Xpreward.WOODCUTTING;
            case MINING: return InterfaceID.Xpreward.MINING;
            case ATTACK: return InterfaceID.Xpreward.ATTACK;
            case STRENGTH: return InterfaceID.Xpreward.STRENGTH;
            case DEFENCE: return InterfaceID.Xpreward.DEFENCE;
            case RANGED: return InterfaceID.Xpreward.RANGED;
            case MAGIC: return InterfaceID.Xpreward.MAGIC;
            case PRAYER: return InterfaceID.Xpreward.PRAYER;
            case HITPOINTS: return InterfaceID.Xpreward.HITPOINTS;
            default: return -1;
        }
    }
}
