# Lock controller (Java + Pi4J)

Opens and closes the lockbox solenoid, detects a broken lock, and creates lock objects. It follows
the `LockLogic` class in the Milestone 4 UML diagram and the safety rules in
`hardware/wiring/README.md`.

> **Only one program may control the GPIO pins.** Stop the Python demo (`lockbox-demo/app.py`) and
> `scripts/pi_component_test.py` before running this. Otherwise both will drive GPIO 17.

## What's here

| File | What it does |
|---|---|
| `lock/Lock.java` | One lock: `unlock(ms)`, `lock()`, `checkBroken()`, `markBroken()`, `clearBroken()` |
| `lock/LockLogic.java` | All locks: `newLock(...)`, `getLocks()`, `getLockStates()`, `signalLocks(...)`, `brokenLock(...)`, `checkAll()`, `startMonitoring(ms)` |
| `lock/LockState.java` | `LOCKED`, `UNLOCKED`, `BROKEN` |
| `lock/SafePins.java` | Which GPIO pins a lock is allowed to use |
| `lock/LockStatusReporter.java` | Pushes lock state to the web app's `PUT /api/device/lock-status` |
| `lock/hw/Pi4jLockHardware.java` | Real pins through Pi4J (normal use) |
| `lock/hw/PinctrlLockHardware.java` | Real pins through the `pinctrl` command (fallback if Pi4J won't start) |
| `lock/hw/FakeLockHardware.java` | Fake pins for testing on a laptop |
| `lock/LockSelfTest.java` | 37 checks of the logic using fake pins |
| `LockController.java` | Console program for testing the real lock on the Pi |

### How it maps to the class diagram

| Diagram | Code |
|---|---|
| `locks : Lock[]` | `getLocks()` |
| `lockStates : State[]` | `getLockStates()` returns `LockState[]` |
| `newLock(State) : Lock` | `newLock(String id, int coilPin, Integer reedPin)`. A lock always starts `LOCKED`, so it takes pins instead of a state |
| `brokenLock(State, int)` | `brokenLock(int index, String reason)` to mark one by hand, and `checkAll()` / `startMonitoring()` to detect faults |
| `signalLocks(State[], Lock[]) : State[]` | `signalLocks(LockState[] targets)` returns the resulting states |
| `updateDatabase(State[])` | `addListener(new LockStatusReporter(url, apiKey))` |

## Using it from your code

```java
LockLogic logic = new LockLogic(Pi4jLockHardware.factory());
Lock box = logic.newLock("controller-01", 17, 24);   // solenoid on GPIO 17, reed switch on GPIO 24
logic.startMonitoring(200);                           // check for faults every 200 ms
logic.addListener(new LockStatusReporter("http://127.0.0.1:8080", System.getenv("PI_API_KEY")));

box.unlock(3000);        // opens for 3 s, then relocks by itself. Returns false if refused
box.lock();              // lock now (always safe to call)
box.isBroken();          // true after a fault
box.brokenReason();      // what went wrong
box.clearBroken();       // back in service after someone checks it

// on exit:
logic.close();                  // relocks everything
Pi4jLockHardware.shutdown();
```

## Safety rules the code enforces

1. A lock starts `LOCKED` with the coil off. Every error turns the coil off.
2. `unlock(ms)` is a timed pulse: at least 0.5 s, **at most 5 s**, then it relocks by itself.
3. Pulses are **at least 5 s apart**, so the solenoid can cool.
4. A `BROKEN` lock refuses to unlock until `clearBroken()` is called.
5. `newLock()` only accepts safe pins:
   - **Solenoid:** 12, 13, 16, 17, 18, 19, 20, 21, 25, 26. GPIO 0–8 are refused because they go high at boot, which would unlock the box every time the Pi powers up. The LED, buzzer and reed pins are refused too.
   - **Door sensor:** 4, 5, 6, 12, 13, 16, 18, 19, 20, 21, 24, 25, 26.
   - The same pin can't be used by two locks.
6. The console program relocks on exit, including Ctrl+C.

## How "broken" is detected

`checkBroken()` runs every 200 ms once `startMonitoring(200)` is on. A lock becomes `BROKEN` when:

- **The coil pin doesn't match what it should be.** For example, it reads on while the lock should be locked: a stuck pin, or another program driving GPIO 17.
- **Unlocking fails:** the pin didn't switch on, or Pi4J threw an error.
- **The door opens while the lock is locked:** the reed switch goes from closed to open with no unlock. That means it was forced open or the latch failed.

These are **not** faults:
- The door opens during an unlock.
- The door is left open after it relocks.
- The door is still moving in the first 2 s after a relock.

With our hardware, these checks can't detect a solenoid that burned out while its pin still works. That would need a current sensor.

## Build and run on the Pi

`scripts/setup_pi.sh` already installs `default-jdk` and `maven`. Check the Java version first:

```bash
java -version
```

| Java on the Pi | Build command | Pi4J used |
|---|---|---|
| 21 to 24 | `mvn package` | 3.0.3 with the GpioD plugin |
| 25 or newer | `mvn package` (try first), or `mvn -P pi4j-v4 package` | 4.0.2 with the FFM plugin |

```bash
cd hardware/lock-controller
mvn package
java -cp target/lock-controller.jar edu.fit.biometric.lock.LockSelfTest   # logic test, no pins used
java -jar target/lock-controller.jar                                       # real lock (Pi4J)
```

If Pi4J fails to start (for example, a native-library error), use the fallback, which drives the
pins with the same `pinctrl` tool used during wiring:

```bash
java -jar target/lock-controller.jar --hw=pinctrl
```

To also send the lock state to the web app:

```bash
PI_API_KEY=... java -jar target/lock-controller.jar --report=http://127.0.0.1:8080
```

### Console commands

| Command | Does |
|---|---|
| `u` or `u 2` | Unlock for 3 s (or 2 s). It caps at 5 s |
| `l` | Lock now |
| `s` | Status (state, fault, door) |
| `c` | Check for faults now |
| `b` | Mark the lock broken (to test the fault path) |
| `r` | Clear the fault |
| `q` | Relock and quit |

## Notes for the web app

- The lock-status endpoint accepts only `LOCKED`, `UNLOCKED` and `UNKNOWN`, so a `BROKEN` lock is
  reported as `UNKNOWN`. Adding `BROKEN` to `LockStatusController` would show faults on the dashboard.
- Lock IDs follow the same rule as `device_id`: 1–50 letters, digits, `-` or `_`. The first lock is
  `controller-01`, the endpoint's default.
- There is no unlock endpoint on purpose. The lock should open only from a face decision made on
  the Pi, never from a web request.

## What has and hasn't been tested

- **Tested:** `LockSelfTest` passes (37 of 37) with fake pins. `Pi4jLockHardware` and
  `LockController` compile against the Pi4J 3.0.3 and 4.0.2 source code.
- **Not tested yet:**
  - `mvn package` (the build couldn't download from Maven Central).
  - Running on the real Pi with the real solenoid.

  Run the console with `u`, `l`, `s` and `b`/`r` on the Pi before relying on it.
