
package com.biometric.logic;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Vector;
import java.util.Base64;

import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;

public class CameraLogic {

    private static final int TEST_USER = 1;

    private int userAccessLevel;
    private LockLogic lockControls;
    private int connectedInterface;
    private String cameraCode = null;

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

    public synchronized boolean addLock(
            int pin,
            int level,
            Object o) {

        if (o instanceof NewLockRequest) {

            boolean pinClaimed = false;

            synchronized (GlobalFlags.class) {

                for (int i = 0;
                     i < GlobalFlags.availableInterfacePins.size();
                     i++) {

                    if (GlobalFlags.availableInterfacePins.get(i) == pin) {

                        System.out.println(
                            GlobalFlags.availableInterfacePins.toString()
                        );

                        GlobalFlags.availableInterfacePins.remove(i);

                        System.out.println(
                            GlobalFlags.availableInterfacePins.toString()
                        );

                        pinClaimed = true;
                        break;
                    }
                }
            }

            if (pinClaimed) {

                lockControls.add(pin, level);
                lockControls.updateLocks(userAccessLevel);

                return true;
            }
        }

        return false;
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

        // Preserve the existing integration behavior.
        userAccessLevel = level;
        lockControls.updateLocks(level);

        // Send the reported event to the remote Spring Boot API.
        // Do not fall back to a local database on failure.
        String backendUrl = System.getenv("BACKEND_API_URL");

        if (backendUrl == null || backendUrl.isBlank()) {

            System.err.println(
                "BACKEND_API_URL is missing. No remote log submitted."
            );

            return "Error: remote logging not configured";
        }

        try {

            RemoteAccessLogService remoteLogs =
                new RemoteAccessLogService();

            remoteLogs.addLog(
                TEST_USER,
                LocalDateTime.now().toString(),
                level > 0 ? "1" : "0"
            );

            System.out.println("Remote access log saved.");

        } catch (Exception e) {

            System.err.println(
                "Remote access log FAILED: " + e.getMessage()
            );

            return "Error: remote access log failed";
        }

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
