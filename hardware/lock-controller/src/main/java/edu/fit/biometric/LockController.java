package edu.fit.biometric;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.List;

import edu.fit.biometric.lock.Lock;
import edu.fit.biometric.lock.LockHardwareFactory;
import edu.fit.biometric.lock.LockLogic;
import edu.fit.biometric.lock.LockStatusReporter;
import edu.fit.biometric.lock.hw.FakeLockHardware;
import edu.fit.biometric.lock.hw.Pi4jLockHardware;
import edu.fit.biometric.lock.hw.PinctrlLockHardware;

/**
 * Controls the physical lock through the Raspberry Pi GPIO pins. (Issue: Control the Lock Using Java)
 * The lock stays closed by default and on any error.
 *
 * Run on the Pi (stop the Python demo first; only one program may own the pins):
 *   java -jar target/lock-controller.jar                 Pi4J (default)
 *   java -jar target/lock-controller.jar --hw=pinctrl    fallback if Pi4J won't start
 *   java -jar target/lock-controller.jar --hw=fake       no hardware, for testing on a laptop
 *   add --report=http://127.0.0.1:8080 (with PI_API_KEY set) to push lock status to the web app
 *
 * Commands: u [seconds] unlock | l lock | s status | c check for faults | b broken | r clear fault | q quit
 */
public class LockController {

    public static void main(String[] args) throws Exception {
        String hwName = "pi4j";
        String reportUrl = null;
        for (String a : args) {
            if (a.startsWith("--hw=")) {
                hwName = a.substring(5);
            } else if (a.startsWith("--report=")) {
                reportUrl = a.substring(9);
            }
        }

        LockHardwareFactory factory = switch (hwName) {
            case "pi4j" -> Pi4jLockHardware.factory();
            case "pinctrl" -> PinctrlLockHardware.factory();
            case "fake" -> FakeLockHardware.factory(pin -> null);
            default -> throw new IllegalArgumentException("--hw must be pi4j, pinctrl or fake");
        };

        LockLogic logic = new LockLogic(factory);
        LockStatusReporter reporter = null;
        final boolean usingPi4j = hwName.equals("pi4j");
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            logic.close();                       // relock everything, even on Ctrl+C
            if (usingPi4j) {
                Pi4jLockHardware.shutdown();
            }
        }, "relock-on-exit"));

        logic.addListener((lock, state, why) -> System.out.println("  [" + lock.id() + "] " + state + ": " + why));
        if (reportUrl != null) {
            String key = System.getenv("PI_API_KEY");
            if (key == null || key.isBlank()) {
                System.err.println("--report needs the PI_API_KEY environment variable; not reporting.");
            } else {
                reporter = new LockStatusReporter(reportUrl, key);
                logic.addListener(reporter);
            }
        }

        // Lock 1 = the lockbox: solenoid via MOSFET on GPIO 17 (pin 11), reed switch on GPIO 24 (pin 18).
        // device_id "controller-01" matches the web app's default.
        Lock box = logic.newLock("controller-01", 17, 24);
        logic.startMonitoring(200);

        System.out.println("Lock controller running with " + hwName + ". Lock is CLOSED by default.");
        System.out.println("Commands: u [seconds] | l | s | c | b | r | q");
        System.out.println(box);

        BufferedReader in = new BufferedReader(new InputStreamReader(System.in));
        String line;
        System.out.print("> ");
        while ((line = in.readLine()) != null) {
            String[] p = line.trim().split("\\s+");
            String cmd = p[0].toLowerCase();
            try {
                switch (cmd) {
                    case "u" -> {
                        long ms = p.length > 1 ? Math.round(Double.parseDouble(p[1]) * 1000) : Lock.DEFAULT_UNLOCK_MS;
                        boolean ok = box.unlock(ms);
                        System.out.println(ok ? "Unlocked for " + box.lastUnlockMs() + " ms (max " + Lock.MAX_UNLOCK_MS + ")"
                                : "Refused: " + (box.isBroken() ? "lock is broken (" + box.brokenReason() + ")"
                                : "already open or cooling down (" + Lock.COOLDOWN_MS / 1000 + " s between pulses)"));
                    }
                    case "l" -> { box.lock(); System.out.println("Locked."); }
                    case "s" -> System.out.println(box);
                    case "c" -> {
                        List<String> problems = logic.checkAll();
                        System.out.println(problems.isEmpty() ? "No faults." : String.join("\n", problems));
                    }
                    case "b" -> { logic.brokenLock(0, "Marked broken from the console"); System.out.println(box); }
                    case "r" -> System.out.println(box.clearBroken() ? "Fault cleared." : "Can't clear: coil still reads on.");
                    case "q" -> { System.out.println("Relocking and exiting."); return; }
                    case "" -> { }
                    default -> System.out.println("Unknown command. Use u [seconds] | l | s | c | b | r | q");
                }
            } catch (RuntimeException e) {
                System.out.println("Error: " + e.getMessage());
            }
            System.out.print("> ");
        }
        if (reporter != null) {
            reporter.close();
        }
    }
}
