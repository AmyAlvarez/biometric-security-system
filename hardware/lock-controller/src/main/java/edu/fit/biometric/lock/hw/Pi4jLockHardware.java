package edu.fit.biometric.lock.hw;

import com.pi4j.Pi4J;
import com.pi4j.context.Context;
import com.pi4j.io.gpio.digital.DigitalInput;
import com.pi4j.io.gpio.digital.DigitalOutput;
import com.pi4j.io.gpio.digital.DigitalState;
import com.pi4j.io.gpio.digital.PullResistance;

import edu.fit.biometric.lock.LockHardware;
import edu.fit.biometric.lock.LockHardwareFactory;

/**
 * Lock pins through Pi4J. Written against the API shared by Pi4J 3.0.3 (Java 21, GpioD plugin)
 * and 4.0.2 (Java 25, FFM plugin); the plugin on the classpath picks the provider.
 * address() is deprecated in 4.x in favour of bcm(), but works in both.
 */
public final class Pi4jLockHardware implements LockHardware {

    private static Context shared;

    private final DigitalOutput coil;
    private final DigitalInput reed;

    private Pi4jLockHardware(Context pi4j, int coilPin, Integer reedPin) {
        this.coil = pi4j.create(DigitalOutput.newConfigBuilder(pi4j)
                .id("lock-coil-" + coilPin)
                .address(coilPin)
                .initial(DigitalState.LOW)    // locked when created
                .shutdown(DigitalState.LOW)); // locked when Pi4J shuts down
        this.reed = reedPin == null ? null : pi4j.create(DigitalInput.newConfigBuilder(pi4j)
                .id("lock-reed-" + reedPin)
                .address(reedPin)
                .pull(PullResistance.PULL_UP) // reed switch connects the pin to GND when closed
                .debounce(30_000L));          // microseconds
    }

    /** Factory for LockLogic. All locks share one Pi4J context. */
    public static LockHardwareFactory factory() {
        return (coilPin, reedPin) -> new Pi4jLockHardware(context(), coilPin, reedPin);
    }

    private static synchronized Context context() {
        if (shared == null) {
            shared = Pi4J.newAutoContext();
        }
        return shared;
    }

    /** Shut Pi4J down (sets every output to its LOW shutdown state). Call after LockLogic.close(). */
    public static synchronized void shutdown() {
        if (shared != null) {
            shared.shutdown();
            shared = null;
        }
    }

    @Override
    public void setCoil(boolean on) {
        if (on) {
            coil.high();
        } else {
            coil.low();
        }
    }

    @Override
    public boolean coilIsOn() {
        return coil.isHigh();
    }

    @Override
    public Boolean doorClosed() {
        return reed == null ? null : reed.isLow();
    }

    @Override
    public void close() {
        coil.low();
    }
}
