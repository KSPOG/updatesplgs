package net.runelite.client.plugins.microbot.accountstarter.run;

import java.awt.Rectangle;
import java.awt.event.KeyEvent;
import java.util.Arrays;
import java.util.Random;
import java.util.function.Predicate;
import net.runelite.api.Point;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.gameval.VarbitID;
import net.runelite.api.widgets.Widget;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.ScriptPauseController;
import net.runelite.client.plugins.microbot.accountstarter.PendingAction;
import net.runelite.client.plugins.microbot.accountstarter.StateChanges;
import net.runelite.client.plugins.microbot.breakhandler.BreakHandlerScript;
import net.runelite.client.plugins.microbot.globval.enums.InterfaceTab;
import net.runelite.client.plugins.microbot.accountstarter.logic.AccountSnapshot;
import net.runelite.client.plugins.microbot.accountstarter.logic.ApPace;
import net.runelite.client.plugins.microbot.accountstarter.logic.FocusPlan;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.keyboard.Rs2Keyboard;
import net.runelite.client.plugins.microbot.util.tabs.Rs2Tab;
import net.runelite.client.plugins.microbot.util.widget.Rs2Widget;
import net.runelite.client.util.Text;

public final class FocusActivity implements Activity {
    private static final String SHOW_TASK = "Show task: ";
    private final ApTask task;
    private final ApPace pace;
    private final Random random;
    private final double glanceChance;
    private enum Step { OPEN, TAB, SIDE, WINDOW, BACK, PATH, ROW, TASK, FOCUS, CLOSE, CLOSED, ESCAPE, INVENTORY, FINISH }
    private Step step = Step.OPEN;
    private PendingAction<Step> pending;
    private long session, deadline;
    private int failures, scrolls;
    private String expectedTask, failure;
    private boolean started, locked;

    public FocusActivity(ApTask task, double glanceChance, ApPace pace, Random random) {
        this.task = task;
        this.glanceChance = glanceChance;
        this.pace = pace;
        this.random = random;
    }
    @Override public String describe() { return "Setting " + task + " as the Adventure Paths focus"; }
    @Override public Outcome tick(AccountSnapshot s) {
        if (!started) {
            started = true;
            session = StateChanges.SESSION.revision();
            deadline = ScriptPauseController.activeTimeNanos() + 20_000_000_000L;
            if (!needed() && random.nextDouble() >= glanceChance) return Outcome.done("focus already on " + task);
            Dialogs.close();
            BreakHandlerScript.setLockState(true);
            locked = true;
        }
        if (session != StateChanges.SESSION.revision()) {
            abort();
            return Outcome.failed("focus not set: session changed");
        }
        try {
            if (step.ordinal() < Step.CLOSE.ordinal() && ScriptPauseController.activeTimeNanos() >= deadline)
                finish("out of time");
            if (pending != null) {
                int result = pending.status(confirmed(pending.target), true);
                if (result == PendingAction.WAIT) return Outcome.cont();
                Step awaited = pending.target;
                pending = null;
                if (result != PendingAction.CONFIRMED) {
                    if (awaited == Step.CLOSED) step = Step.ESCAPE;
                    else if (awaited == Step.ESCAPE || awaited == Step.INVENTORY) step = Step.FINISH;
                    else retry("timed out waiting for " + awaited);
                    return Outcome.cont();
                }
                switch (awaited) {
                    case TAB: case SIDE: case BACK: step = Step.OPEN; break;
                    case WINDOW: step = Step.OPEN; break;
                    case PATH: step = Step.ROW; break;
                    case TASK: step = Step.FOCUS; break;
                    case FOCUS: finish(null); break;
                    case CLOSED: case ESCAPE: step = Step.INVENTORY; break;
                    case INVENTORY: step = Step.FINISH; break;
                    default: throw new IllegalStateException("unexpected pending step " + awaited);
                }
            }
            switch (step) {
                case OPEN:
                    if (visible(InterfaceID.Adventurepath.UNIVERSE)) {
                        if (pathReady()) step = Step.ROW;
                        else if (rowCount() > 0) issue(click(InterfaceID.Adventurepath.BACK, "Back"), Step.BACK, 2000);
                        else issue(click(InterfaceID.Adventurepath.PATHS, FocusPlan.selectAction(task.path())), Step.PATH, 3000);
                    } else if (visible(InterfaceID.AdventurepathSide.OPEN_INTERFACE)) {
                        issue(click(InterfaceID.AdventurepathSide.OPEN_INTERFACE, "Show Paths"), Step.WINDOW, 3000);
                    } else if (Rs2Tab.getCurrentTab() != InterfaceTab.QUESTS) {
                        Rs2Tab.switchTo(InterfaceTab.QUESTS);
                        issue(true, Step.TAB, 2000);
                    } else issue(click(InterfaceID.SideJournal.ADVENTUREPATH_LIST, "Adventure Paths"), Step.SIDE, 2000);
                    break;
                case ROW:
                    int row = FocusPlan.rowIndex(task);
                    if (!pathReady()) { retry("path changed before task selection"); break; }
                    String action = rowAction(row);
                    Rectangle list = bounds(InterfaceID.Adventurepath.TASKS), r = rowBounds(row);
                    if (action.isEmpty() || list == null || r == null) { retry("task row unavailable"); break; }
                    if (!list.contains(r)) {
                        if (++scrolls > 6) { retry("task row out of view"); break; }
                        Point at = new Point((int) list.getCenterX(), (int) list.getCenterY());
                        if (r.y < list.y) Microbot.getMouse().scrollUp(at); else Microbot.getMouse().scrollDown(at);
                        break;
                    }
                    expectedTask = Text.removeTags(action).replace(SHOW_TASK, "");
                    Global.sleep((int) pace.reactionMs(random));
                    issue(action.equals(rowAction(row)) && clickRect(rowBounds(row)), Step.TASK, 2000);
                    break;
                case FOCUS:
                    if (!expectedTask.equals(taskName())) { retry("task changed before focus"); break; }
                    if (!needed()) { finish(null); break; }
                    issue(click(InterfaceID.Adventurepath.TASK_FOCUS, "Set Focus"), Step.FOCUS, 3600);
                    break;
                case CLOSE:
                    if (!visible(InterfaceID.Adventurepath.UNIVERSE)) step = Step.INVENTORY;
                    else if (click(InterfaceID.Adventurepath.FRAME, "Close")) issue(true, Step.CLOSED, 2000);
                    else step = Step.ESCAPE;
                    break;
                case ESCAPE:
                    Rs2Keyboard.keyPress(KeyEvent.VK_ESCAPE);
                    issue(true, Step.ESCAPE, 1200);
                    break;
                case INVENTORY:
                    if (Rs2Tab.getCurrentTab() == InterfaceTab.INVENTORY) step = Step.FINISH;
                    else { Rs2Tab.switchTo(InterfaceTab.INVENTORY); issue(true, Step.INVENTORY, 2000); }
                    break;
                case FINISH:
                    abort();
                    if (!needed()) return Outcome.done("focus verified on " + task);
                    return Outcome.failed("focus not set: " + failure + "; expected " + task + "; actual path/combat/gatherer=" + Arrays.toString(focusState()));
                default: throw new IllegalStateException("unexpected step " + step);
            }
            return Outcome.cont();
        } catch (RuntimeException e) {
            abort();
            return Outcome.failed("focus not set: " + e);
        }
    }
    private void issue(boolean clicked, Step awaited, int timeout) {
        if (clicked) pending = new PendingAction<>(awaited, timeout);
        else retry("could not issue " + awaited);
    }
    private boolean confirmed(Step awaited) {
        switch (awaited) {
            case TAB: return Rs2Tab.getCurrentTab() == InterfaceTab.QUESTS;
            case SIDE: return visible(InterfaceID.AdventurepathSide.OPEN_INTERFACE);
            case WINDOW: return visible(InterfaceID.Adventurepath.UNIVERSE);
            case BACK: return rowCount() == 0;
            case PATH: return pathReady();
            case TASK: return expectedTask.equals(taskName());
            case FOCUS: return !needed();
            case CLOSED: case ESCAPE: return !visible(InterfaceID.Adventurepath.UNIVERSE);
            case INVENTORY: return Rs2Tab.getCurrentTab() == InterfaceTab.INVENTORY;
            default: return false;
        }
    }
    private void retry(String why) {
        scrolls = 0;
        if (++failures >= 3) finish(why); else step = Step.OPEN;
    }
    private void finish(String why) { failure = why; pending = null; step = Step.CLOSE; }
    @Override public void abort() {
        pending = null;
        if (locked) { BreakHandlerScript.setLockState(false); locked = false; }
    }
    private static boolean visible(int id) { return Rs2Widget.isWidgetVisible(id); }
    private boolean pathReady() {
        int index = FocusPlan.rowIndex(task), rows = ApTask.of(task.path()).size();
        return Microbot.getClientThread().runOnClientThreadOptional(() -> rowCountNow() == rows && !rowActionNow(index).isEmpty()).orElse(false);
    }
    private int[] focusState() {
        return Microbot.getClientThread().invoke(() -> new int[] {
                Microbot.getClient().getVarbitValue(VarbitID.ADVENTUREPATH_PATH_IN_FOCUS),
                Microbot.getClient().getVarbitValue(VarbitID.ADVENTUREPATH_COMBAT_TASK_FOCUS),
                Microbot.getClient().getVarbitValue(VarbitID.ADVENTUREPATH_GATHERER_TASK_FOCUS)});
    }
    private boolean needed() {
        int[] v = focusState();
        return FocusPlan.needed(task, v[0], v[1], v[2]);
    }
    private boolean click(int component, String action) {
        Rectangle r = find(component, action::equals);
        if (r == null) return false;
        Global.sleep((int) pace.reactionMs(random));
        if (component == InterfaceID.Adventurepath.TASK_FOCUS && !expectedTask.equals(taskName())) return false;
        return clickRect(find(component, action::equals));
    }
    private boolean clickRect(Rectangle r) {
        if (session != StateChanges.SESSION.revision() || r == null || r.width <= 0 || r.height <= 0) return false;
        Microbot.getMouse().click(r);
        return true;
    }
    private static Rectangle find(int component, Predicate<String> action) {
        return Microbot.getClientThread().runOnClientThreadOptional(() -> {
            Widget w = Microbot.getClient().getWidget(component);
            if (w == null || w.isHidden()) return null;
            if (hasAction(w, action)) return w.getBounds();
            Widget[] kids = w.getDynamicChildren();
            if (kids != null) for (Widget k : kids) if (k != null && !k.isHidden() && hasAction(k, action)) return k.getBounds();
            return null;
        }).orElse(null);
    }
    private static boolean hasAction(Widget w, Predicate<String> action) {
        String[] ops = w.getActions();
        if (ops != null) for (String op : ops) if (op != null && action.test(Text.removeTags(op))) return true;
        return false;
    }
    private static int rowCount() {
        return Microbot.getClientThread().runOnClientThreadOptional(FocusActivity::rowCountNow).orElse(0);
    }
    private static int rowCountNow() {
        Widget w = Microbot.getClient().getWidget(InterfaceID.Adventurepath.TASKS);
        Widget[] kids = w == null || w.isHidden() ? null : w.getDynamicChildren();
        int n = 0;
        if (kids != null) for (Widget k : kids) if (k != null && !k.isHidden() && hasAction(k, op -> op.startsWith(SHOW_TASK))) n++;
        return n;
    }
    private static Widget row(int index) {
        Widget w = Microbot.getClient().getWidget(InterfaceID.Adventurepath.TASKS);
        Widget k = w == null || w.isHidden() ? null : w.getChild(index);
        return k == null || k.isHidden() ? null : k;
    }
    private static String rowAction(int index) {
        return Microbot.getClientThread().runOnClientThreadOptional(() -> rowActionNow(index)).orElse("");
    }
    private static String rowActionNow(int index) {
        Widget k = row(index);
        String[] ops = k == null ? null : k.getActions();
        if (ops != null) for (String op : ops) if (op != null && Text.removeTags(op).startsWith(SHOW_TASK)) return op;
        return "";
    }
    private static Rectangle rowBounds(int index) {
        return Microbot.getClientThread().runOnClientThreadOptional(() -> {
            Widget k = row(index); return k == null ? null : k.getBounds();
        }).orElse(null);
    }
    private static Rectangle bounds(int component) {
        return Microbot.getClientThread().runOnClientThreadOptional(() -> {
            Widget w = Microbot.getClient().getWidget(component); return w == null || w.isHidden() ? null : w.getBounds();
        }).orElse(null);
    }
    private static String taskName() {
        return Microbot.getClientThread().runOnClientThreadOptional(() -> {
            Widget w = Microbot.getClient().getWidget(InterfaceID.Adventurepath.TASK_NAME); return w == null ? "" : Text.removeTags(w.getText());
        }).orElse("");
    }
}
