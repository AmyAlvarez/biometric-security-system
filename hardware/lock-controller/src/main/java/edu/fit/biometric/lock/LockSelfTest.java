package edu.fit.biometric.lock;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import edu.fit.biometric.lock.hw.FakeLockHardware;

/**
 * Checks the lock logic with fake pins (no Pi needed). Run:
 *   java -cp target/lock-controller.jar edu.fit.biometric.lock.LockSelfTest
 * Uses short timings so it finishes in a few seconds.
 */
public final class LockSelfTest {

    private static int passed;
    private static final List<String> failed = new ArrayList<>();

    public static void main(String[] args) throws Exception {
        Map<Integer, FakeLockHardware[]> fakes = new HashMap<>();
        Lock.Timing fast = new Lock.Timing(800, 400, 300);
        LockLogic logic = new LockLogic(FakeLockHardware.factory(pin -> fakes.computeIfAbsent(pin, k -> new FakeLockHardware[1])), fast);
        List<String> events = new ArrayList<>();
        logic.addListener((l, s, why) -> events.add(l.id() + ":" + s));

        // --- creating locks
        Lock a = logic.newLock("controller-01", 17, 24);
        FakeLockHardware ha = fakes.get(17)[0];
        check("new lock starts LOCKED", a.state() == LockState.LOCKED);
        check("new lock coil off", !ha.coil);
        check("listener told about new lock", events.contains("controller-01:LOCKED"));
        Lock b = logic.newLock(26, null);
        check("auto id is lock-2", b.id().equals("lock-2"));
        check("lock without sensor reports null door", b.doorClosed() == null);
        expectThrows("boot-high pin 4 rejected for coil", () -> logic.newLock("x", 4, null));
        expectThrows("LED pin 22 rejected", () -> logic.newLock("x", 22, null));
        expectThrows("pin already in use rejected", () -> logic.newLock("x", 25, 24));
        expectThrows("duplicate id rejected", () -> logic.newLock("controller-01", 25, null));
        expectThrows("bad id rejected", () -> logic.newLock("bad id!", 25, null));
        check("states array", logic.getLockStates().length == 2);

        // --- open / close
        check("unlock accepted", a.unlock(10_000));
        check("coil on while unlocked", ha.coil);
        check("pulse capped to max", a.lastUnlockMs() == 800);
        check("second unlock refused while open", !a.unlock(500));
        ha.door = false; // person opens the door during the unlock: not a fault
        check("door opened during unlock is not a fault", a.checkBroken() == null);
        Thread.sleep(950);
        check("relocked by itself", a.state() == LockState.LOCKED && !ha.coil);
        check("unlock refused during cooldown", !a.unlock(500));
        ha.door = true; // door shut again
        check("closing the door is fine", a.checkBroken() == null);
        Thread.sleep(450);
        check("unlock allowed after cooldown", a.unlock(500));
        a.lock();
        check("manual lock turns coil off", !ha.coil && a.state() == LockState.LOCKED);
        check("door left closed after relock: no fault", a.checkBroken() == null);

        // --- forced open while locked
        Thread.sleep(350); // past the grace period
        ha.door = false;
        check("door forced open while locked -> BROKEN", a.checkBroken() != null && a.isBroken());
        check("broken lock keeps coil off", !ha.coil);
        Thread.sleep(450);
        check("broken lock refuses unlock", !a.unlock(500));
        ha.door = true;
        check("clear fault", a.clearBroken() && a.state() == LockState.LOCKED);

        // --- stuck / dead coil pin
        Thread.sleep(450);
        ha.ignoreWrites = true;
        check("dead coil pin -> unlock fails", !a.unlock(500));
        check("dead coil pin -> BROKEN", a.isBroken());
        ha.ignoreWrites = false;
        a.clearBroken();
        ha.stuckOn = true;
        check("coil stuck on is detected", a.checkBroken() != null);
        check("can't clear while coil still reads on", !a.clearBroken());
        ha.stuckOn = false;
        check("clear after pin recovers", a.clearBroken());
        Thread.sleep(450);
        ha.failWrites = true;
        check("GPIO exception -> unlock refused + BROKEN", !a.unlock(500) && a.isBroken());
        ha.failWrites = false;
        a.clearBroken();

        // --- LockLogic operations from the class diagram
        Thread.sleep(450);
        LockState[] after = logic.signalLocks(new LockState[]{LockState.UNLOCKED, null});
        check("signalLocks unlocks lock 1 only", after[0] == LockState.UNLOCKED && after[1] == LockState.LOCKED);
        logic.brokenLock(1, "Bolt jammed");
        check("brokenLock marks lock 2", b.isBroken() && "Bolt jammed".equals(b.brokenReason()));
        check("checkAll lists broken lock", logic.checkAll().stream().anyMatch(s -> s.startsWith("lock-2")));
        Thread.sleep(950);

        // --- background monitor
        logic.startMonitoring(50);
        Thread.sleep(500);
        ha.door = false;
        Thread.sleep(200);
        check("monitor catches forced door", a.isBroken());

        // --- close
        a.clearBroken();
        Thread.sleep(450);
        a.unlock(800);
        logic.close();
        check("close() relocks and releases pins", !ha.coil && ha.closed);

        System.out.println();
        System.out.println(passed + " passed, " + failed.size() + " failed");
        failed.forEach(f -> System.out.println("FAILED: " + f));
        System.exit(failed.isEmpty() ? 0 : 1);
    }

    private static void check(String name, boolean ok) {
        if (ok) {
            passed++;
            System.out.println("ok    " + name);
        } else {
            failed.add(name);
            System.out.println("FAIL  " + name);
        }
    }

    private static void expectThrows(String name, Runnable r) {
        try {
            r.run();
            check(name, false);
        } catch (IllegalArgumentException e) {
            check(name, true);
        }
    }
}
