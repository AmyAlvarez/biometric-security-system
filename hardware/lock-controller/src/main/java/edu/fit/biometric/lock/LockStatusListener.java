package edu.fit.biometric.lock;

/**
 * Notified whenever a lock changes state. This is the "updateDatabase" hook from the class diagram:
 * LockStatusReporter implements it to push the state to the web app.
 */
@FunctionalInterface
public interface LockStatusListener {
    void onStatus(Lock lock, LockState state, String reason);
}
