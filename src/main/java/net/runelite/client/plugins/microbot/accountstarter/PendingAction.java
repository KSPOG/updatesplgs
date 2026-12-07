package net.runelite.client.plugins.microbot.accountstarter;

import net.runelite.client.plugins.microbot.ScriptPauseController;

/** A bounded interaction transaction, invalidated on a session change. No sleeping or client reads. */
public final class PendingAction<T> {
    public static final int WAIT = 0, CONFIRMED = 1, CANCELLED = -1, TIMED_OUT = -2;
    public final T target;
    private final long began, deadline, session;

    public PendingAction(T target, int timeoutMs) {
        this.target = target;
        began = ScriptPauseController.activeTimeNanos();
        deadline = began + timeoutMs * 1_000_000L;
        session = StateChanges.SESSION.revision();
    }

    public static <T> PendingAction<T> forDistance(T target, int distance) {
        return new PendingAction<>(target, timeoutMs(distance));
    }

    public static int timeoutMs(int distance) {
        return (int) Math.min(8000L, 1800L + 600L * Math.max(0, distance));
    }

    public boolean valid() { return session == StateChanges.SESSION.revision(); }
    public boolean expired() { return ScriptPauseController.activeTimeNanos() - deadline >= 0; }
    boolean observes(long at) { return at - began >= 0; }
    public int status(boolean confirmed, boolean available) {
        return resolve(valid(), confirmed, available, expired());
    }

    static int resolve(boolean valid, boolean confirmed, boolean available, boolean expired) {
        if (!valid) return CANCELLED;
        if (confirmed) return CONFIRMED;
        if (!available) return CANCELLED;
        return expired ? TIMED_OUT : WAIT;
    }
}
