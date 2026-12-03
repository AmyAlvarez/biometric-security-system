package edu.fit.biometric.lock.hw;

import java.util.function.IntFunction;

import edu.fit.biometric.lock.LockHardware;
import edu.fit.biometric.lock.LockHardwareFactory;

/** In-memory pins for testing on a laptop. Tests can open the door or make the coil pin misbehave. */
public final class FakeLockHardware implements LockHardware {

    public volatile boolean coil;
    public volatile Boolean door;          // TRUE closed, FALSE open, null = no sensor
    public volatile boolean stuckOn;       // coil reads on whatever we set
    public volatile boolean ignoreWrites;  // coil never changes (dead pin)
    public volatile boolean failWrites;    // setCoil throws
    public volatile boolean closed;

    public FakeLockHardware(Integer reedPin) {
        this.door = reedPin == null ? null : Boolean.TRUE;
    }

    /** Factory that also hands each created fake to the test (by coil pin). */
    public static LockHardwareFactory factory(IntFunction<FakeLockHardware[]> sink) {
        return (coilPin, reedPin) -> {
            FakeLockHardware f = new FakeLockHardware(reedPin);
            FakeLockHardware[] slot = sink.apply(coilPin);
            if (slot != null) {
                slot[0] = f;
            }
            return f;
        };
    }

    @Override
    public void setCoil(boolean on) {
        if (failWrites) {
            throw new IllegalStateException("simulated GPIO failure");
        }
        if (!ignoreWrites) {
            coil = on;
        }
    }

    @Override
    public boolean coilIsOn() {
        return stuckOn || coil;
    }

    @Override
    public Boolean doorClosed() {
        return door;
    }

    @Override
    public void close() {
        coil = false;
        closed = true;
    }
}
