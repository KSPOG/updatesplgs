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
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;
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
    private boolean widgetSelected;
    private int rubAttempts, xpBefore;
    private boolean awaitingConsumption;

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
        long now = activeMillis();
        if (carried >= 0 && count < carried) {
            int xp = liveXp(selected);
            if (!awardVerified(lampId, xpBefore, xp, carried, count)) {
                if (now < deadline) return Outcome.cont();
                return Outcome.parked(lampName + " consumed but XP allocation to " + selected + " could not be verified");
            }
            log.info("Account Starter: {} consumed on {} (+{} XP)", lampName, selected, xp - xpBefore);
        }
        if (count == 0) return Outcome.done(lampName + " used");
        if (carried != count) {
            carried = count;
            selected = pick.apply(s.getLevels()).orElse(null);
            if (selected == null || choices.getProtectedSkills().contains(selected))
                return Outcome.parked("the " + lampName + " has no chosen skill to go to");
            xpBefore = liveXp(selected);
            if (xpBefore < 0) { carried = -1; return Outcome.cont(); }
            deadline = now + 30_000;
            nextClick = 0;
            rubAttempts = 0;
            widgetSelected = awaitingConsumption = false;
            log.info("Account Starter: lamp {}: selected skill {}, remaining {}", lampName, selected, count);
        }
        if (selected == null || choices.getProtectedSkills().contains(selected))
            return Outcome.parked("the " + lampName + " has no chosen skill to go to");
        if (now >= deadline) return Outcome.parked("could not use " + lampName + " on " + selected.getName() + "; rub attempts=" + rubAttempts);
        if (now < nextClick) return Outcome.cont();
        String name = selected.getName();
        int component = component(selected);
        String question = String.valueOf(Rs2Dialogue.getQuestion()).toLowerCase(Locale.ROOT);
        boolean confirmation = question.contains("are you sure") && question.contains("lamp");
        boolean selection = Rs2Dialogue.hasDialogueOption(name + ".", true) || Rs2Dialogue.hasDialogueOption(name, true);
        boolean more = Rs2Dialogue.hasDialogueOption("More options...", true);
        nextClick = now + Math.max(650, pace.reactionMs(random));
        if (confirmation) {
            boolean matches = question.contains(name.toLowerCase(Locale.ROOT));
            if (Rs2Dialogue.hasDialogueOption(matches ? "Yes" : "No", false)) {
                if (Rs2Dialogue.clickOption(matches ? "Yes" : "No", false)) {
                    awaitingConsumption = matches;
                    widgetSelected = false;
                    nextClick = now + 1500;
                }
            }
        } else if (xpWindowOpen(component)) {
            // Skill icons are graphical widgets; text search is not reliable. Select by packed component ID.
            if (awaitingConsumption) return Outcome.cont();
            if (!widgetSelected) {
                if (component != -1 && Rs2Widget.isWidgetVisible(component) && Rs2Widget.clickWidget(component)) {
                    widgetSelected = true;
                    nextClick = now + 1000;
                    log.info("Account Starter: lamp {}: clicked {} component {}", lampName, name, component);
                }
            } else if (Rs2Widget.isWidgetVisible(InterfaceID.Xpreward.CONFIRM)
                    && Rs2Widget.clickWidget(InterfaceID.Xpreward.CONFIRM)) {
                awaitingConsumption = true;
                nextClick = now + 1500;
                log.info("Account Starter: lamp {}: clicked confirmation for {}", lampName, name);
            }
        } else if (awaitingConsumption) {
            // No second Rub after confirmation; wait for both inventory and XP evidence.
            return Outcome.cont();
        } else if (selection) {
            Rs2Dialogue.clickOption(Rs2Dialogue.hasDialogueOption(name + ".", true) ? name + "." : name, true);
        } else if (more) {
            Rs2Dialogue.clickOption("More options...", true);
        } else if (Rs2Dialogue.hasSelectAnOption() || Rs2Dialogue.isInDialogue()) {
            // Do not close an unfamiliar skill menu or repeatedly rub into an open dialogue.
            if (Rs2Dialogue.hasContinue()) Rs2Dialogue.clickContinue();
        } else if (canRub(false, false, awaitingConsumption, rubAttempts)) {
            widgetSelected = false;
            rubAttempts++;
            Rs2Inventory.interact(lampId, "Rub");
            nextClick = now + 3500;
            log.info("Account Starter: lamp {}: rub attempt {}", lampName, rubAttempts);
        }
        return Outcome.cont();
    }

    public static boolean canRub(boolean rewardWindow, boolean dialogue, boolean awaitingConsumption, int attempts) {
        return !rewardWindow && !dialogue && !awaitingConsumption && attempts < 2;
    }

    public static boolean awardVerified(int item, int before, int after, int oldCount, int count) {
        int expected = item == ApTask.QUEST_LAMP_ID ? 500 : item == ApTask.LAMP_ID ? 150 : 1;
        return before >= 0 && count < oldCount && (long)after - before >= (long)expected * (oldCount - count);
    }

    private static int liveXp(Skill skill) {
        if (skill == null) return -1;
        return Microbot.getClientThread().runOnClientThreadOptional(() -> Microbot.getClient().getSkillExperience(skill)).orElse(-1);
    }

    private static long activeMillis() { return ScriptPauseController.activeTimeNanos() / 1_000_000L; }

    private static boolean xpWindowOpen(int component) {
        return Rs2Widget.isWidgetVisible(InterfaceID.Xpreward.UNIVERSE)
                || Rs2Widget.isWidgetVisible(InterfaceID.Xpreward.CONFIRM)
                || (component != -1 && Rs2Widget.isWidgetVisible(component));
    }

    public static int component(Skill s) {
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
