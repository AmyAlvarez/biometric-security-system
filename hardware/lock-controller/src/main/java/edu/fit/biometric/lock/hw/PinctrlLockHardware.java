package edu.fit.biometric.lock.hw;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import edu.fit.biometric.lock.LockHardware;
import edu.fit.biometric.lock.LockHardwareFactory;

/**
 * Fallback with no native libraries: drives the pins with Raspberry Pi OS's `pinctrl` command
 * (the same tool used during wiring tests). Use it if Pi4J won't start on your OS/Java version.
 * Slower than Pi4J (a few ms per call), which is fine for a lock.
 */
public final class PinctrlLockHardware implements LockHardware {

    private static final Pattern LEVEL = Pattern.compile("\\|\\s*(hi|lo)\\b");

    private final int coilPin;
    private final Integer reedPin;

    private PinctrlLockHardware(int coilPin, Integer reedPin) {
        this.coilPin = coilPin;
        this.reedPin = reedPin;
        run("set", String.valueOf(coilPin), "op", "dl");          // output, driven low (locked)
        if (reedPin != null) {
            run("set", String.valueOf(reedPin), "ip", "pu");      // input with pull-up
        }
    }

    public static LockHardwareFactory factory() {
        return PinctrlLockHardware::new;
    }

    @Override
    public void setCoil(boolean on) {
        run("set", String.valueOf(coilPin), "op", on ? "dh" : "dl");
    }

    @Override
    public boolean coilIsOn() {
        return isHigh(coilPin);
    }

    @Override
    public Boolean doorClosed() {
        return reedPin == null ? null : !isHigh(reedPin);
    }

    @Override
    public void close() {
        setCoil(false);
    }

    private boolean isHigh(int pin) {
        String out = run("get", String.valueOf(pin));
        Matcher m = LEVEL.matcher(out);
        if (!m.find()) {
            throw new IllegalStateException("Unexpected pinctrl output: " + out.strip());
        }
        return m.group(1).equals("hi");
    }

    private static String run(String... args) {
        String[] cmd = new String[args.length + 1];
        cmd[0] = "pinctrl";
        System.arraycopy(args, 0, cmd, 1, args.length);
        try {
            Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            if (!p.waitFor(2, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                throw new IllegalStateException("pinctrl timed out");
            }
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (p.exitValue() != 0) {
                throw new IllegalStateException("pinctrl " + String.join(" ", args) + " failed: " + out.strip());
            }
            return out;
        } catch (IOException e) {
            throw new IllegalStateException("Can't run pinctrl: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while running pinctrl", e);
        }
    }
}
