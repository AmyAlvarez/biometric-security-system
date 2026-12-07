
package com.biometric.logic;

import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.List;
import java.util.Vector;
import java.util.Base64;

import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;

public class CameraLogic {

    private int userAccessLevel;
    private final LockoutTracker lockout = LockoutTracker.fromEnvironment();
    private LockLogic lockControls;
    private int connectedInterface;
    private String cameraCode = null;
    private long lastClockMillis;
    private final ArrayDeque<Attempt> recentAttempts = new ArrayDeque<>();

    // These records are served to the live dashboard from this camera's current Java session.
    public record Attempt(int userId, String result, String reason, String attemptedAt) {}
    public record Snapshot(int id, boolean online, long lockoutSeconds, int failedAttempts,
            int maxFailedAttempts, List<LockLogic.Snapshot> locks, List<Attempt> recentAttempts) {}

    public CameraLogic() {

        lockControls = new LockLogic();

        synchronized (GlobalFlags.class) {

            connectedInterface = GlobalFlags.interfaces.size();
            GlobalFlags.interfaces.add(this);

            if (GlobalFlags.availableInterfacePins == null) {

                Integer RaspberryPiPins[] = {17}; // GPIO 17 = pin 11, the lock's MOSFET signal. 0-8 go HIGH at boot; see SecurityLock.SAFE_PINS

                GlobalFlags.availableInterfacePins =
                    new Vector<>(Arrays.asList(RaspberryPiPins));
            }
        }
    }

    // Keep the existing entry point used by Swing and bridge restores. Both paths share registration.
    public synchronized boolean addLock(int pin, int level, Object request) {
        return request instanceof NewLockRequest && registerLock(pin, level);
    }

    public synchronized boolean registerLock(int pin, int level) {
        if (level < 1 || level > 4 || !SecurityLock.SAFE_PINS.contains(pin)) {
            throw new IllegalArgumentException("Choose a supported GPIO pin and an access level from 1 to 4");
        }
        // Claim each GPIO pin once across all cameras, after the lock has been registered.
        synchronized (GlobalFlags.class) {
            if (!GlobalFlags.availableInterfacePins.contains(pin)) {
                return false;
            }
            // A new lock starts closed and waits for the next authorized access attempt.
            lockControls.add(pin, level);
            GlobalFlags.availableInterfacePins.remove(Integer.valueOf(pin));
            return true;
        }
    }

    // Use the camera monitor so a level edit and an access attempt cannot update locks at the same time.
    public synchronized boolean changeLockLevel(int pin, int level) {
        return lockControls.changeRequiredLevel(pin, level);
    }

    // During an active lockout, reset the applied access level before clearing the tracker.
    public synchronized void clearLockout() {
        long now = System.currentTimeMillis();
        if (lockout.isLockedOut(now)) {
            applyLevel(0);
            lockout.clear();
        }
    }

    // The Python bridge sends CLOCK messages. A recent one means the camera is online.
    public synchronized boolean online(long now) {
        return lastClockMillis != 0 && now - lastClockMillis < 5000;
    }

    // Refresh an expired lockout and copy the status for the dashboard in one synchronized read.
    public synchronized Snapshot snapshot() {
        long now = System.currentTimeMillis();
        lockout.isLockedOut(now);
        return new Snapshot(connectedInterface, online(now), lockout.secondsLeft(now), lockout.getFailures(),
                lockout.getMaxFailed(), lockControls.snapshot(), List.copyOf(recentAttempts));
    }

    // Keep the newest 50 attempts in memory for this camera's live history.
    private void recordAttempt(int userId, String result, String reason) {
        recentAttempts.addFirst(new Attempt(userId, result, reason, LocalDateTime.now().toString()));
        if (recentAttempts.size() > 50) {
            recentAttempts.removeLast();
        }
    }

    // Bridge command ADDLOCK: Python re-adds the locks it knows about after Java restarts.
    // Authorized by this camera's key instead of admin credentials (the key is only ever
    // handed to the Python process that created the camera).
    public synchronized String restoreLock(int pin, int level, String key) {

        if (!validKey(key)) {
            return "Error invalid key!";
        }

        boolean ok = addLock(pin, level, new NewLockRequest(null, null, pin, connectedInterface, level));

        return ok ? "Lock added to pin: " + pin : "Invalid pin number!";
    }

    // Bridge command ACCESS: one face decision from the camera (Use Cases 3 and 4).
    //  1. During a lockout every attempt is denied.
    //  2. The attempt is logged BEFORE any lock changes. If it can't be logged, access is
    //     denied (fail-secure).
    //  3. Granted only for a known user (userId > 0) whose level opens at least one lock.
    //  4. Denials count toward the lockout; a grant resets the count.
    // Replies: GRANTED | DENIED <n>/<max> | DENIED log-failed | LOCKED_OUT <seconds>
    public synchronized String access(String key, int userId, int level) {

        if (!validKey(key)) {
            return "Error invalid key!";
        }

        long now = System.currentTimeMillis();

        if (lockout.isLockedOut(now)) {
            applyLevel(0);
            boolean logged = writeLog(userId, false);
            recordAttempt(userId, logged ? "DENIED" : "ERROR",
                    logged ? "Camera locked out" : "Could not write to the global access log");
            StatusSignals.get().stillLockedOut(lockout.getLockedUntil());
            return "LOCKED_OUT " + lockout.secondsLeft(now);
        }

        boolean granted = userId > 0 && level > 0 && lockControls.allowsAny(level);

        if (!writeLog(userId, granted)) {
            applyLevel(0);
            StatusSignals.get().denied();
            // Report a log failure in the live feed even when MySQL could not store an attempt.
            recordAttempt(userId, "ERROR", "Could not write to the global access log");
            return "DENIED log-failed";
        }

        if (granted) {
            lockout.recordSuccess();
            applyLevel(level);
            StatusSignals.get().granted();
            recordAttempt(userId, "GRANTED", "Access granted");
            return "GRANTED";
        }

        applyLevel(0);

        if (lockout.recordFailure(now)) {
            StatusSignals.get().lockoutStarted(lockout.getLockedUntil());
            recordAttempt(userId, "DENIED", "Lockout started");
            return "LOCKED_OUT " + lockout.secondsLeft(now);
        }

        StatusSignals.get().denied();

        recordAttempt(userId, "DENIED", userId == 0 ? "Unknown face" : "No eligible lock at this access level");
        return "DENIED " + lockout.getFailures() + "/" + lockout.getMaxFailed();
    }

    private boolean validKey(String key) {
        return key != null && cameraCode != null && key.equals(cameraCode);
    }

    private void applyLevel(int level) {
        if (level != userAccessLevel) {
            userAccessLevel = level;
            lockControls.updateLocks(level);
        }
    }

    // Where access attempts are recorded:
    //  - BACKEND_API_URL (+ PI_API_KEY) set: the remote Spring Boot API (RemoteAccessLogService).
    //    If that call fails, the attempt is denied; there is no fallback.
    //  - Not set: the Spring service in this same Java process (ControlMain starts it).
    //  - Neither available: denied, unless ALLOW_UNLOGGED=1 (bench testing only).
    // Returns false if the attempt could not be recorded.
    private boolean writeLog(int userId, boolean granted) {

        String timeStamp = LocalDateTime.now().withNano(0).toString();
        String result = granted ? "1" : "0";
        String backendUrl = System.getenv("BACKEND_API_URL");

        try {

            if (backendUrl != null && !backendUrl.isBlank()) {
                new RemoteAccessLogService().addLog(userId, timeStamp, result);
                return true;
            }

            if (GlobalFlags.accessLogs != null) {
                GlobalFlags.accessLogs.addLog(userId, timeStamp, result);
                return true;
            }

            if ("1".equals(System.getenv("ALLOW_UNLOGGED"))) {
                System.err.println("WARNING: ALLOW_UNLOGGED=1, attempt not recorded (user " + userId + ", " + (granted ? "GRANTED" : "DENIED") + ")");
                return true;
            }

            System.err.println("No access log available (set BACKEND_API_URL and PI_API_KEY): denying");
            return false;

        } catch (Exception e) {

            System.err.println("Access log FAILED, denying: " + e);
            return false;
        }
    }

    public synchronized String updateLocks(
            int level,
            String key) {

        if (key == null || !key.equals(cameraCode) ||
            cameraCode == null) {

            return "Error invalid key!";
        }

        if (level == userAccessLevel) {
            return "Error already at this access level!";
        }

        // Only lowering is allowed here (e.g. the person walked away). Opening must go through
        // ACCESS so the attempt is logged first and the lockout is enforced.
        if (level > userAccessLevel) {
            return "Error use ACCESS to raise the access level";
        }

        applyLevel(level);

        return "Success";
    }

    public synchronized String generateKey() throws Exception {

        if (cameraCode == null) {

            KeyGenerator generator =
                KeyGenerator.getInstance("AES");

            generator.init(256);

            SecretKey Code = generator.generateKey();

            cameraCode = Base64.getEncoder()
                .encodeToString(Code.getEncoded());

            return cameraCode;
        }

        return "Error key already generated!";
    }

    public static void main(String[] args) {

        CameraLogic testCamera = new CameraLogic();

        String s;

        try {
            s = testCamera.generateKey();
        } catch (Exception e) {
            s = "error";
        }

        System.out.println(
            s + testCamera.updateLocks(1, s)
        );

        try {
            s = testCamera.generateKey();
        } catch (Exception e) {
            s = "error";
        }

        System.out.println(
            s + testCamera.updateLocks(1, s)
        );

        NewLockRequest test =
            new NewLockRequest("", "", 1, 0, 0);

        System.out.println(test.Execute());

        NewLockRequest test2 =
            new NewLockRequest("", "", 1, 0, 0);

        System.out.println(test2.Execute());
    }

    public synchronized void clock() {
        lockControls.clock();
        long now = System.currentTimeMillis();
        // The dashboard uses this bridge heartbeat to decide whether the camera is online.
        lastClockMillis = now;
        boolean lockedOut = lockout.isLockedOut(now);
        StatusSignals.get().update(lockControls.anyOpen(), lockedOut ? lockout.getLockedUntil() : 0);
    }

    public synchronized int getLockCount() {
        return lockControls.getLockCount();
    }

    public synchronized String getLocks() {
        return lockControls.getLockList();
    }

    public void end() {

    }
}
