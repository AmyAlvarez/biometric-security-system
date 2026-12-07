package com.biometric.logic;

import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.List;
import java.util.Vector;
import java.util.Base64;

import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;

// A class to handle the logic for each camera
// (Each camera should have its own unique instance of this class)
public class CameraLogic 
{
    // Stores the access level of the current user (is zero if no user is in view of camera)
    private int userAccessLevel;

    // Tracks wether the user has been locked out of updating locks for to many invalid attempts
    private final LockoutTracker lockout = LockoutTracker.fromEnvironment();

    // Stores the associated lock contols logic (each camera has exactly one LockLogic associated with it)
    // LockLogic stores all of the locks associated with the camera and controls them
    private LockLogic lockControls;

    // Stores the camera's identifier number
    private int connectedInterface;

    // Stores the security key associated with the camera.
    // This validation key makes it so only the associated camera can make calls to this system.
    // Which in turn protects the system from being accessed by bad faith actors
    // (Essentiallly each camera & its logic stores identical security keys to validate eachother) 
    private String cameraCode = null;
    private long lastClockMillis;
    private final ArrayDeque<Attempt> recentAttempts = new ArrayDeque<>();

    // These records are served to the live dashboard from this camera's current Java session.
    public record Attempt(int userId, String result, String reason, String attemptedAt) {}
    public record Snapshot(int id, boolean online, long lockoutSeconds, int failedAttempts,
            int maxFailedAttempts, List<LockLogic.Snapshot> locks, List<Attempt> recentAttempts) {}

    // A CameraLogic object should be generated and stored by each new camera upon startup
    public CameraLogic() 
    {
        // Creates a lock control logic instance for the associated camera
        lockControls = new LockLogic();

        // Makes it so only one camera object can modify the GlobalFlags at once to protect the system
        synchronized (GlobalFlags.class) 
        {
            // Sets the camera's identifier number 
            connectedInterface = GlobalFlags.interfaces.size();

            // Stores this camera on the system so that the Request objects can retrieve data from it
            GlobalFlags.interfaces.add(this);

            // Checks if the available pins have be setup 
            if (GlobalFlags.availableInterfacePins == null) 
            {
                // Pins have to be setup so we store the Pi's pins in a temporary array for easy convertion to a vector
                Integer RaspberryPiPins[] = {12, 13, 16, 17, 18, 19, 20, 21, 25, 26}; // GPIO 17 = pin 11, the lock's MOSFET signal. 0-8 go HIGH at boot; see SecurityLock.SAFE_PINS

                // Converts the pins to a vector and stores the pins globally
                GlobalFlags.availableInterfacePins = new Vector<>(Arrays.asList(RaspberryPiPins));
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

    // Bridge command ADDLOCK: 
    // A unique re-add lock command for using if Java requires restarts.
    // Authorized by camera's key instead of admin credentials 
    public synchronized String restoreLock(int pin, int level, String key) 
    {
        // Checks if the connected camera is actually making the request
        if (!validKey(key)) 
        {
            // A bad faith actor has attempted access
            return "Error invalid key!";
        }

        // Checks if we can add the pin and adds it if possible
        if (addLock(pin, level, new NewLockRequest(null, null, pin, connectedInterface, level)))
        {
            // Adding the lock was successful
            return "Lock added to pin: " + pin;
        }

        // Adding the lock failed
        return "Invalid pin number!";
    }

    // Bridge command ACCESS: one face decision from the camera (Use Cases 3 and 4).
    //  1. During a lockout every attempt is denied.
    //  2. The attempt is logged BEFORE any lock changes. If it can't be logged, access is
    //     denied (fail-secure).
    //  3. Granted only for a known user (userId > 0) whose level opens at least one lock.
    //  4. Denials count toward the lockout; a grant resets the count.
    // Replies: GRANTED | DENIED <n>/<max> | DENIED log-failed | LOCKED_OUT <seconds>
    public synchronized String access(String key, int userId, int level) 
    {
        // Checks if the connected camera is actually making the request
        if (!validKey(key)) 
        {
            // A bad faith actor has attempted access
            return "Error invalid key!";
        }

        // Grab current system time
        long now = System.currentTimeMillis();

        // Verify if the system is already locked
        if (lockout.isLockedOut(now)) 
        {
            // System lock is still required, locking all locks
            applyLevel(0);
            boolean logged = writeLog(userId, false);
            recordAttempt(userId, logged ? "DENIED" : "ERROR",
                    logged ? "Camera locked out" : "Could not write to the global access log");
            StatusSignals.get().stillLockedOut(lockout.getLockedUntil());
            // Return that user has been locked out of system & current time left in lockout
            return "LOCKED_OUT " + lockout.secondsLeft(now);
        }

        // Checks for valid access information
        boolean granted = userId > 0 && level > 0 && lockControls.allowsAny(level);

        // Checks if possible to add log
        if (!writeLog(userId, granted)) 
        {
            // Rests locks after failed database connection
            applyLevel(0);
            // Sets status as DENIED
            StatusSignals.get().denied();
            // Report a log failure in the live feed even when MySQL could not store an attempt.
            recordAttempt(userId, "ERROR", "Could not write to the global access log");
            return "DENIED log-failed";
        }

        // Checks if able to grant access
        if (granted) 
        {
            // Resets the lockout counter
            lockout.recordSuccess();
            // Updates level to new approved access level
            applyLevel(level);
            // Sets access to granted
            StatusSignals.get().granted();
            recordAttempt(userId, "GRANTED", "Access granted");
            return "GRANTED";
        }

        // Error, invalid access info
        applyLevel(0);

        // Record the attempt as failed and see if we need to louckout the system
        if (lockout.recordFailure(now)) 
        {
            // System lock require, too many failed attempts, update current status to reflect new lockout
            StatusSignals.get().lockoutStarted(lockout.getLockedUntil());
            recordAttempt(userId, "DENIED", "Lockout started");
            return "LOCKED_OUT " + lockout.secondsLeft(now);
        }

        // Failed attempts did not meet required lockout thresehold simply deny access
        StatusSignals.get().denied();

        recordAttempt(userId, "DENIED", userId == 0 ? "Unknown face" : "No eligible lock at this access level");
        return "DENIED " + lockout.getFailures() + "/" + lockout.getMaxFailed();
    }

    // Checks if the camera's key matches the stored security key (protects against bad faith actors)
    private boolean validKey(String key) 
    {
        // Returns if key exists and is a match to stored secuirty key
        return key != null && cameraCode != null && key.equals(cameraCode);
    }

    // Applies the new security level to locks (if not already at said level)
    private void applyLevel(int level) 
    {
        // Checks that we are not already at given access level
        if (level != userAccessLevel) 
        {
            // We were not at that access level store it as the new current user level
            userAccessLevel = level;
            // Update locks to reflect new security level.
            lockControls.updateLocks(level);
        }
    }

    // Where access attempts are recorded:
    //  - BACKEND_API_URL (+ PI_API_KEY) set: the remote Spring Boot API (RemoteAccessLogService).
    //    If that call fails, the attempt is denied; there is no fallback.
    //  - Not set: the Spring service in this same Java process (ControlMain starts it).
    //  - Neither available: denied, unless ALLOW_UNLOGGED=1 (bench testing only).
    // Returns false if the attempt could not be recorded.
    private boolean writeLog(int userId, boolean granted) 
    {
        // Retrieves current system time
        String timeStamp = LocalDateTime.now().withNano(0).toString();

        // Converts access granted or denied to an access level 
        String result = granted ? "1" : "0";

        // Retrieves the local API URL for the backend database
        String backendUrl = System.getenv("BACKEND_API_URL");

        // Attempts to update database
        try 
        {
            // Validates local backend database API URL
            if (backendUrl != null && !backendUrl.isBlank()) 
            {
                // Stored database API URL is valid add the log
                new RemoteAccessLogService().addLog(userId, timeStamp, result);
                // return success
                return true;
            }

            // Attempts to direct upload to Alexis's database (if currently exists)
            if (GlobalFlags.accessLogs != null) 
            {
                // Exists so upload to database
                GlobalFlags.accessLogs.addLog(userId, timeStamp, result);
                // return success
                return true;
            }

            // Early testing code that for some reason breaks the code if I remove it
            if ("1".equals(System.getenv("ALLOW_UNLOGGED"))) 
            {
                // Prints that the granted access level doesn't exist
                System.err.println("WARNING: ALLOW_UNLOGGED=1, attempt not recorded (user " + userId + ", " + (granted ? "GRANTED" : "DENIED") + ")");
                // Returns that the update "should" have been successful
                return true;
            }

            // Error both databses failed
            System.err.println("No access log available (set BACKEND_API_URL and PI_API_KEY): denying");
            // Return unsucessful database update
            return false;

        } catch (Exception e) 
        {
            // Runtime error caught that prevent log from being written
            System.err.println("Access log FAILED, denying: " + e);
            // Return unsucessful database update
            return false;
        }
    }

    // Used to update locks (has mostlu been replaced by access)
    public synchronized String updateLocks(int level, String key) 
    {
        // Checks if the connected camera is actually making the request
        if (!validKey(key)) 
        {
            // A bad faith actor has attempted access
            return "Error invalid key!";
        }

        // Checks if we are already in given state
        if (level == userAccessLevel) 
        {
            // We are already in the given state so we don't need to change the loks' statuses
            return "Error already at this access level!";
        }

        // Only lowering is allowed here (e.g. the person walked away). Opening must go through
        // ACCESS so the attempt is logged first and the lockout is enforced.
        if (level > userAccessLevel) 
        {
            return "Error use ACCESS to raise the access level";
        }

        // Applies the new level to all of the locks
        applyLevel(level);

        // Returns we were able to update the locks
        return "Success";
    }

    // Generates a security key for the connected camera to help us validate the origin of any method calls being made
    public synchronized String generateKey() throws Exception 
    {
        // Checks that we have not already generated a security key locally 
        // A camera should only ever have one key so this method can only be called once 
        // By only allowing this code to run once we prevent any other systems from overwritting the key and locking out the camera
        if (cameraCode == null) 
        {
            // Key has not been generated
            // Create a new key generator to make us a unique key using Advanced Encryption Standard
            KeyGenerator generator = KeyGenerator.getInstance("AES");

            // Sets generator to generate AES-256 (256-bit Advanced Encryption Standard) key
            generator.init(256);

            // Creates the key
            SecretKey Code = generator.generateKey();

            // Creates an encoder and converts the key's bits into a easy to store/transfer String object
            cameraCode = Base64.getEncoder().encodeToString(Code.getEncoded());

            // Returns the key to the camera
            return cameraCode;
        }

        // Key already exists failed attempt
        return "Error key already generated!";
    }

    // Very early validation code used to debug CameraLogic.java in case of extreme issue:

    // public static void main(String[] args) 
    // {

    //     CameraLogic testCamera = new CameraLogic();

    //     String s;

    //     try 
    //     {
    //         s = testCamera.generateKey();
    //     } 
    //     catch (Exception e) 
    //     {
    //         s = "error";
    //     }

    //     System.out.println(s + testCamera.updateLocks(1, s));

    //     try 
    //     {
    //         s = testCamera.generateKey();
    //     } 
    //     catch (Exception e) 
    //     {
    //         s = "error";
    //     }

    //     System.out.println(s + testCamera.updateLocks(1, s));

    //     NewLockRequest test = new NewLockRequest("", "", 1, 0, 0);

    //     System.out.println(test.Execute());

    //     NewLockRequest test2 = new NewLockRequest("", "", 1, 0, 0);

    //     System.out.println(test2.Execute());
    // }

    // A periodic clock method for the system to call to help update variables driven externally 
    // This currently only includes any methods directly driven by the system clock or the lock sensors
    public synchronized void clock() 
    {
        // Checks all of the locks to see if they are broken
        lockControls.clock();

        // Retrieves the current system time
        long now = System.currentTimeMillis();
        // The dashboard uses this bridge heartbeat to decide whether the camera is online.
        lastClockMillis = now;
        boolean lockedOut = lockout.isLockedOut(now);

        // Changes the lockout status to better reflect the current status
        StatusSignals.get().update(lockControls.anyOpen(), lockedOut ? lockout.getLockedUntil() : 0);
    }

    // This is used by out Test.py script to help us reactivate the system after a crash
    public synchronized int getLockCount() 
    {
        // Returns the current number of locks connected to the camera
        return lockControls.getLockCount();
    }

    // This is used by out Test.py script to help us reactivate the system after a crash
    public synchronized String getLocks() 
    {
        // Returns the information necissary to reactivate all of the cameras
        return lockControls.getLockList();
    }
}
