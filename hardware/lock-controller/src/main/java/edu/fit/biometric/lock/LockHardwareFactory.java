package edu.fit.biometric.lock;

/** Creates the hardware for a new lock; LockLogic calls it from newLock(). */
@FunctionalInterface
public interface LockHardwareFactory {
    LockHardware create(int coilPin, Integer reedPin);
}
