package edu.fit.biometric.lock;

/**
 * The GPIO pins behind one lock. Implementations: Pi4J (normal use), pinctrl (fallback),
 * and a fake one for testing without a Pi. Lock/LockLogic never touch GPIO directly.
 */
public interface LockHardware extends AutoCloseable {

    /** Drive the solenoid's MOSFET signal pin: true = energized (unlocked), false = off (locked). */
    void setCoil(boolean on);

    /** What the GPIO layer reports the coil pin is currently set to. Used to detect a stuck or failed pin. */
    boolean coilIsOn();

    /** Door sensor: TRUE = closed (magnet at the reed switch), FALSE = open, null = this lock has no sensor. */
    Boolean doorClosed();

    /** Release the pins. Implementations must leave the coil OFF. */
    @Override
    void close();
}
