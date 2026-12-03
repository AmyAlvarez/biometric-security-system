package edu.fit.biometric.lock;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Manages every lock on this Pi. Follows the LockLogic class in the Milestone 4 UML diagram:
 *
 *   locks : Lock[]                     -> getLocks()
 *   lockStates : State[]               -> getLockStates()
 *   newLock(State) : Lock              -> newLock(id, coilPin, reedPin)   (always starts LOCKED)
 *   brokenLock(State, int) : void      -> brokenLock(index, reason) / checkAll()
 *   signalLocks(State[], Lock[])       -> signalLocks(LockState[] targets)
 *   updateDatabase(State[]) : void     -> addListener(new LockStatusReporter(...))
 *
 * Only one program may control the GPIO pins at a time. Don't run this while the Python demo
 * (lockbox-demo/app.py) or scripts/pi_component_test.py is running.
 */
public final class LockLogic implements AutoCloseable {

    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]{1,50}"); // same rule as the web app

    private final LockHardwareFactory hardware;
    private final Lock.Timing timing;
    private final List<Lock> locks = new CopyOnWriteArrayList<>();
    private final List<LockStatusListener> listeners = new CopyOnWriteArrayList<>();
    private final ScheduledExecutorService scheduler;
    private ScheduledFuture<?> monitor;

    public LockLogic(LockHardwareFactory hardware) {
        this(hardware, Lock.Timing.DEFAULT);
    }

    public LockLogic(LockHardwareFactory hardware, Lock.Timing timing) {
        this.hardware = hardware;
        this.timing = timing;
        this.scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "lock-logic");
            t.setDaemon(true);
            return t;
        });
    }

    // ------------------------------------------------------------------ creating locks

    /**
     * Create and register a lock. It starts LOCKED with the coil off.
     * @param id       name used in logs and the web app's device_id (letters, digits, - and _)
     * @param coilPin  BCM GPIO driving the MOSFET signal; must be in {@link SafePins#COIL_PINS}
     * @param reedPin  BCM GPIO of the door's reed switch, or null if the door has none
     * @throws IllegalArgumentException for a bad id, an unsafe pin, or a pin already in use
     */
    public synchronized Lock newLock(String id, int coilPin, Integer reedPin) {
        if (id == null || !ID.matcher(id).matches()) {
            throw new IllegalArgumentException("Lock id must be 1-50 letters, digits, '-' or '_'");
        }
        for (Lock l : locks) {
            if (l.id().equals(id)) {
                throw new IllegalArgumentException("A lock named '" + id + "' already exists");
            }
        }
        if (!SafePins.COIL_PINS.contains(coilPin)) {
            throw new IllegalArgumentException("GPIO " + coilPin + " can't drive a lock. Use one of "
                    + new java.util.TreeSet<>(SafePins.COIL_PINS));
        }
        if (reedPin != null && !SafePins.REED_PINS.contains(reedPin)) {
            throw new IllegalArgumentException("GPIO " + reedPin + " can't be a door sensor. Use one of "
                    + new java.util.TreeSet<>(SafePins.REED_PINS));
        }
        if (reedPin != null && reedPin == coilPin) {
            throw new IllegalArgumentException("The coil and door sensor need different pins");
        }
        Set<Integer> used = usedPins();
        if (used.contains(coilPin)) {
            throw new IllegalArgumentException("GPIO " + coilPin + " is already used by another lock");
        }
        if (reedPin != null && used.contains(reedPin)) {
            throw new IllegalArgumentException("GPIO " + reedPin + " is already used by another lock");
        }

        LockHardware hw = hardware.create(coilPin, reedPin);
        Lock lock = new Lock(id, coilPin, reedPin, hw, scheduler, timing);
        lock.addListener((l, s, why) -> listeners.forEach(x -> x.onStatus(l, s, why)));
        locks.add(lock);
        for (LockStatusListener x : listeners) {
            x.onStatus(lock, lock.state(), "Lock created");
        }
        return lock;
    }

    /** Create a lock named "lock-N" (N = its position, starting at 1). */
    public Lock newLock(int coilPin, Integer reedPin) {
        return newLock("lock-" + (locks.size() + 1), coilPin, reedPin);
    }

    // ------------------------------------------------------------------ access

    public List<Lock> getLocks() { return List.copyOf(locks); }

    /** Index is 0-based (Lock1 in the diagram is index 0). */
    public Lock getLock(int index) { return locks.get(index); }

    public Lock getLock(String id) {
        for (Lock l : locks) {
            if (l.id().equals(id)) {
                return l;
            }
        }
        throw new IllegalArgumentException("No lock named '" + id + "'");
    }

    public LockState[] getLockStates() {
        LockState[] out = new LockState[locks.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = locks.get(i).state();
        }
        return out;
    }

    // ------------------------------------------------------------------ open / close / broken

    public boolean unlock(int index, long millis) { return getLock(index).unlock(millis); }

    public void lock(int index) { getLock(index).lock(); }

    public void lockAll() { locks.forEach(Lock::lock); }

    /**
     * Drive each lock toward a target state: UNLOCKED = timed unlock pulse, LOCKED = lock now,
     * BROKEN = take it out of service. targets[i] applies to lock i; null means leave it alone.
     * @return the resulting states (an unlock can be refused, e.g. during cooldown).
     */
    public LockState[] signalLocks(LockState[] targets) {
        for (int i = 0; i < targets.length && i < locks.size(); i++) {
            if (targets[i] == null) {
                continue;
            }
            switch (targets[i]) {
                case UNLOCKED -> locks.get(i).unlock();
                case LOCKED -> locks.get(i).lock();
                case BROKEN -> locks.get(i).markBroken("Taken out of service");
            }
        }
        return getLockStates();
    }

    /** Mark a lock as broken (e.g. reported by staff). It stays locked and refuses unlocks until cleared. */
    public void brokenLock(int index, String reason) {
        getLock(index).markBroken(reason == null || reason.isBlank() ? "Reported broken" : reason);
    }

    /** Run every lock's fault check once. @return descriptions of locks that are broken. */
    public List<String> checkAll() {
        List<String> problems = new ArrayList<>();
        for (Lock l : locks) {
            String why = l.checkBroken();
            if (why != null) {
                problems.add(l.id() + ": " + why);
            }
        }
        return problems;
    }

    /** Check every lock in the background every periodMs milliseconds (200 ms is a good value). */
    public synchronized void startMonitoring(long periodMs) {
        if (monitor == null) {
            monitor = scheduler.scheduleAtFixedRate(this::checkAll, periodMs, periodMs, TimeUnit.MILLISECONDS);
        }
    }

    /** Called on every state change of every lock (use for logging or LockStatusReporter). */
    public void addListener(LockStatusListener listener) { listeners.add(listener); }

    /** Lock everything, release the pins, stop the background thread. Safe to call more than once. */
    @Override
    public synchronized void close() {
        if (monitor != null) {
            monitor.cancel(false);
        }
        for (Lock l : locks) {
            try {
                l.close();
            } catch (RuntimeException ignored) {
                // keep closing the others
            }
        }
        locks.clear();
        scheduler.shutdownNow();
    }

    private Set<Integer> usedPins() {
        Set<Integer> used = new HashSet<>();
        for (Lock l : locks) {
            used.add(l.coilPin());
            if (l.reedPin() != null) {
                used.add(l.reedPin());
            }
        }
        return used;
    }
}
