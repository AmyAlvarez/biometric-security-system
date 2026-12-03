package edu.fit.biometric.lock;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * One physical lock: a fail-secure solenoid on a GPIO pin (through the MOSFET module), plus an
 * optional reed switch that tells whether the door is closed.
 *
 * Safety rules (same as hardware/wiring/README.md):
 *  1. Starts LOCKED with the coil off, and every error path turns the coil off.
 *  2. An unlock is a timed pulse, capped at MAX_UNLOCK_MS, then it relocks by itself.
 *  3. Pulses are at least COOLDOWN_MS apart so the coil can cool.
 *  4. A BROKEN lock refuses to unlock until someone clears it.
 *
 * Create locks with {@link LockLogic#newLock}, not directly.
 */
public final class Lock {

    public static final long DEFAULT_UNLOCK_MS = 3000;
    public static final long MAX_UNLOCK_MS = 5000;
    public static final long MIN_UNLOCK_MS = 500;
    public static final long COOLDOWN_MS = 5000;
    /** After a relock the door may still be swinging shut/open; don't call that "forced" for this long. */
    public static final long FORCED_OPEN_GRACE_MS = 2000;

    /** Timing values; tests use shorter ones. */
    public record Timing(long maxUnlockMs, long cooldownMs, long forcedOpenGraceMs) {
        public static final Timing DEFAULT = new Timing(MAX_UNLOCK_MS, COOLDOWN_MS, FORCED_OPEN_GRACE_MS);
    }

    private final String id;
    private final int coilPin;
    private final Integer reedPin;
    private final LockHardware hw;
    private final ScheduledExecutorService scheduler;
    private final Timing timing;
    private final List<LockStatusListener> listeners = new CopyOnWriteArrayList<>();

    private LockState state = LockState.LOCKED;
    private String brokenReason;
    private ScheduledFuture<?> relockTask;
    private long lastRelockAt = Long.MIN_VALUE / 2;
    private long lastUnlockMs;
    private Boolean lastDoorClosed;

    Lock(String id, int coilPin, Integer reedPin, LockHardware hw,
         ScheduledExecutorService scheduler, Timing timing) {
        this.id = id;
        this.coilPin = coilPin;
        this.reedPin = reedPin;
        this.hw = hw;
        this.scheduler = scheduler;
        this.timing = timing;
        hw.setCoil(false);                 // rule 1: start locked
        this.lastDoorClosed = hw.doorClosed();
    }

    // ------------------------------------------------------------------ open / close

    /**
     * Energize the solenoid for a timed pulse, then relock automatically.
     * @return true if the lock opened; false if refused (broken, already open, cooling down, or a fault).
     */
    public synchronized boolean unlock(long millis) {
        if (state == LockState.BROKEN) {
            return false;
        }
        if (state == LockState.UNLOCKED) {
            return false;
        }
        if (now() - lastRelockAt < timing.cooldownMs()) {
            return false;
        }
        long pulse = Math.max(MIN_UNLOCK_MS, Math.min(millis, timing.maxUnlockMs()));
        try {
            hw.setCoil(true);
            if (!hw.coilIsOn()) {
                markBroken("Coil pin GPIO " + coilPin + " did not switch on");
                return false;
            }
        } catch (RuntimeException e) {
            markBroken("Hardware error while unlocking: " + e.getMessage());
            return false;
        }
        state = LockState.UNLOCKED;
        lastUnlockMs = pulse;
        relockTask = scheduler.schedule(this::lock, pulse, TimeUnit.MILLISECONDS);
        notifyListeners("Unlocked for " + pulse + " ms");
        return true;
    }

    public boolean unlock() {
        return unlock(DEFAULT_UNLOCK_MS);
    }

    /** Turn the solenoid off. Safe to call at any time, any number of times, in any state. */
    public synchronized void lock() {
        if (relockTask != null) {
            relockTask.cancel(false);
            relockTask = null;
        }
        try {
            hw.setCoil(false);
        } catch (RuntimeException e) {
            markBroken("Hardware error while locking: " + e.getMessage());
            return;
        }
        if (state == LockState.UNLOCKED) {
            state = LockState.LOCKED;
            lastRelockAt = now();
            notifyListeners("Relocked");
        }
        if (hw.coilIsOn()) {
            markBroken("Coil pin GPIO " + coilPin + " is still on after locking");
        }
    }

    // ------------------------------------------------------------------ broken detection

    /**
     * Look for faults. LockLogic calls this every few hundred milliseconds.
     *  - The coil pin doesn't match what it should be (stuck pin or another program using it).
     *  - The door sensor went from closed to open while LOCKED (forced open or the latch failed).
     * A door that is simply left open after a normal unlock is NOT a fault.
     * @return the fault description if the lock is broken, otherwise null.
     */
    public synchronized String checkBroken() {
        if (state == LockState.BROKEN) {
            return brokenReason;
        }
        try {
            boolean shouldBeOn = state == LockState.UNLOCKED;
            if (hw.coilIsOn() != shouldBeOn) {
                markBroken("Coil pin GPIO " + coilPin + " reads " + (shouldBeOn ? "off" : "on")
                        + " but should be " + (shouldBeOn ? "on" : "off"));
                return brokenReason;
            }
            Boolean closed = hw.doorClosed();
            if (closed != null) {
                boolean justOpened = Boolean.TRUE.equals(lastDoorClosed) && !closed;
                boolean inGrace = now() - lastRelockAt < timing.forcedOpenGraceMs();
                if (justOpened && state == LockState.LOCKED && !inGrace) {
                    lastDoorClosed = closed;
                    markBroken("Door opened while locked (forced open or the latch failed)");
                    return brokenReason;
                }
                lastDoorClosed = closed;
            }
        } catch (RuntimeException e) {
            markBroken("Hardware error while checking: " + e.getMessage());
        }
        return brokenReason;
    }

    public synchronized boolean isBroken() {
        return state == LockState.BROKEN;
    }

    /** Put the lock into BROKEN: coil off, unlocks refused. Also used by LockLogic.brokenLock(). */
    public synchronized void markBroken(String reason) {
        if (relockTask != null) {
            relockTask.cancel(false);
            relockTask = null;
        }
        try {
            hw.setCoil(false);
        } catch (RuntimeException ignored) {
            // nothing more we can do in software; state still goes to BROKEN so unlocks are refused
        }
        boolean changed = state != LockState.BROKEN;
        state = LockState.BROKEN;
        brokenReason = reason;
        if (changed) {
            notifyListeners(reason);
        }
    }

    /**
     * Return a BROKEN lock to LOCKED after someone has checked it. Refused (returns false) if the coil
     * pin still reads on.
     */
    public synchronized boolean clearBroken() {
        if (state != LockState.BROKEN) {
            return true;
        }
        try {
            hw.setCoil(false);
            if (hw.coilIsOn()) {
                return false;
            }
            lastDoorClosed = hw.doorClosed();
        } catch (RuntimeException e) {
            return false;
        }
        state = LockState.LOCKED;
        brokenReason = null;
        lastRelockAt = now();
        notifyListeners("Fault cleared");
        return true;
    }

    // ------------------------------------------------------------------ info

    public String id() { return id; }
    public int coilPin() { return coilPin; }
    public Integer reedPin() { return reedPin; }
    public synchronized LockState state() { return state; }
    public synchronized String brokenReason() { return brokenReason; }
    /** Length of the most recent unlock pulse after capping, in ms. */
    public synchronized long lastUnlockMs() { return lastUnlockMs; }

    /** TRUE closed, FALSE open, null if this lock has no door sensor. */
    public Boolean doorClosed() {
        try {
            return hw.doorClosed();
        } catch (RuntimeException e) {
            return null;
        }
    }

    public void addListener(LockStatusListener l) { listeners.add(l); }

    @Override
    public synchronized String toString() {
        Boolean door = doorClosed();
        return id + " [coil GPIO " + coilPin + (reedPin != null ? ", reed GPIO " + reedPin : "") + "]: "
                + state + (brokenReason != null ? " (" + brokenReason + ")" : "")
                + ", door " + (door == null ? "no sensor" : door ? "closed" : "open");
    }

    /** Relock and release the pins. */
    synchronized void close() {
        try {
            lock();
        } finally {
            hw.close();
        }
    }

    private void notifyListeners(String reason) {
        for (LockStatusListener l : listeners) {
            try {
                l.onStatus(this, state, reason);
            } catch (RuntimeException ignored) {
                // a bad listener must never affect the lock
            }
        }
    }

    private static long now() {
        return System.nanoTime() / 1_000_000L;
    }
}
