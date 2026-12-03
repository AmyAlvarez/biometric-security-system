package edu.fit.biometric.lock;

/** State of one physical lock. Matches the "State" type in the LockLogic class diagram. */
public enum LockState {
    /** Solenoid off, bolt extended. The safe default. */
    LOCKED,
    /** Solenoid energized for a timed pulse (never longer than {@link Lock#MAX_UNLOCK_MS}). */
    UNLOCKED,
    /** A fault was detected. The solenoid is held off and unlock requests are refused until cleared. */
    BROKEN;

    /**
     * Value for the web app's PUT /api/device/lock-status, which accepts LOCKED, UNLOCKED or UNKNOWN.
     * BROKEN is reported as UNKNOWN until the endpoint accepts BROKEN.
     */
    public String reported() {
        return this == BROKEN ? "UNKNOWN" : name();
    }
}
