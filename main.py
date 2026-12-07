from pathlib import Path
import os
import signal
import shutil
import socket
import subprocess
import sys
import time
import json

sys.path.insert(0, str(Path(__file__).resolve().parent))

from backend.app.services.face_registry import registry_write_lock
from computer_vision.camera import Camera, CameraError
from computer_vision.camera_handoff import enrollment_requested
from computer_vision.camera_preview import CameraPreview
from computer_vision.feature_extraction import FaceExtractor
from computer_vision.matching import load_profile, match

HOST = "127.0.0.1"
PORT = 5050                             
PROJECT_DIR = Path(__file__).resolve().parent
WEB_DIR = PROJECT_DIR / "java-web" / "biometric-web"
JAR = WEB_DIR / "target" / "biometric-web-0.0.1-SNAPSHOT.jar"
JAVA_LOG = Path(__file__).resolve().parent / "java.log"
JAVA_START_TIMEOUT = 60
RECONNECT_GRACE = 30
LOCAL_PI_SIMULATION = os.getenv("LOCAL_PI_SIMULATION") == "1" and os.getenv("LOCK_SIMULATE") == "1"
REPLY_TIMEOUT = 5
LEVEL_CHANGE_INTERVAL = 10
LEVEL_CHANGES = 3
BUILD_LOCK_PORT = 5051
FACES_DIR = PROJECT_DIR / "data" / "faces"
LEVELS_FILE = PROJECT_DIR / "data" / "levels.json"
USER_IDS_FILE = PROJECT_DIR / "data" / "user_ids.json"   # name -> users.user_id (written by scripts/enroll.py)
LOCKS_FILE = PROJECT_DIR / "data" / "locks.json"         # optional {"17": 1}: locks to add at startup
NO_ACCESS = 0
MISS_LIMIT = 3
STABLE_FRAMES = 3          # same result this many frames in a row before it counts as an attempt
RETRY_DENIED_S = 5         # a denied person still in view is checked again (and counted again) this often
UNKNOWN_HOLD_S = 2.0       # a granted person who briefly reads as "unknown" is ignored for this long
LEVELS_CHECK_S = 2.0       # how often to look for access-level changes made on the dashboard
bridge = None
reader = None
camera = None
key = None
current_level = 0
locks = {}
lock_count = -1
last_level_change = time.time()
level_changes = 0
webcam = None
preview = None
extractor = None
profiles = {}
levels = {}
user_ids = {}
misses = 0
candidate = None           # identity seen in recent frames (name, or None for an unknown face)
stable = 0
candidate_since = 0.0
last_score = 0.0
NOTHING = object()
decided = NOTHING          # identity of the last attempt, NOTHING if nobody is in front of the camera
decided_granted = False
decided_at = 0.0
levels_mtime = None
last_levels_check = 0.0

def build_lock_taken():
    probe = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    try:
        probe.bind((HOST, BUILD_LOCK_PORT))
        return False
    except OSError:
        return True
    finally:
        probe.close()

def wait_for_build():
    print("Another script is building the jar, waiting for it to finish...")
    while(build_lock_taken()):
        time.sleep(2)
    if not JAR.exists():
        print("The other script's build failed, see java.log")
        return False
    return True

def build_jar():
    lock = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    try:
        lock.bind((HOST, BUILD_LOCK_PORT))
    except OSError:
        lock.close()
        return wait_for_build()
    try:
        if JAR.exists():
            return True
        mvn = shutil.which("mvn")
        if mvn is None:
            print("Could not find mvn, install Maven or build the jar by hand")
            return False
        print("Building the jar, this can take a few minutes (output in java.log)...")
        try:
            with open(JAVA_LOG, "a") as log:
                result = subprocess.run([mvn, "package", "-DskipTests"], cwd=str(WEB_DIR),
                                        stdout=log, stderr=subprocess.STDOUT)
        except OSError as e:
            print("Could not run mvn: " + str(e))
            return False
        if result.returncode != 0 or not JAR.exists():
            print("Build failed, see java.log")
            return False
        print("Build finished")
        return True
    finally:
        lock.close()

def start_java():
    if not JAR.exists() and not build_jar():
        return
    print("Java is not running, starting it (output in java.log)...")
    try:
        with open(JAVA_LOG, "a") as log:
            subprocess.Popen(["java", "-jar", str(JAR), "--from-python"],
                             stdout=log, stderr=subprocess.STDOUT, start_new_session=True)
    except OSError as e:
        print("Could not start Java: " + str(e))

def connect():
    global bridge, reader
    if bridge is not None:
        try:
            bridge.close()
        except OSError:
            pass
    first_try = time.time()
    launched_at = None
    while(1):
        try:
            bridge = socket.create_connection((HOST, PORT), timeout=REPLY_TIMEOUT)
            reader = bridge.makefile("r", encoding="utf-8")
            print("Connected to Java")
            return
        except OSError:
            if LOCAL_PI_SIMULATION:
                # The launcher owns Java, including its shutdown and restart.
                if time.time() - first_try > JAVA_START_TIMEOUT:
                    raise SystemExit("The local Java camera bridge did not start on port 5050.")
            elif time.time() - first_try > RECONNECT_GRACE:
                if launched_at is None or time.time() - launched_at > JAVA_START_TIMEOUT:
                    start_java()
                    launched_at = time.time()
            time.sleep(1)

def send(*parts):
    try:
        bridge.sendall((" ".join(str(p) for p in parts) + "\n").encode("utf-8"))
        reply = reader.readline()
    except OSError as e:
        raise ConnectionError(e)
    if reply == "":
        raise ConnectionError("Java closed the connection")
    return reply.strip()

def setup():
    global camera, key, lock_count
    camera = send("NEW")
    key = send("KEY", camera)
    reset_decision()
    for pin, level in locks.items():
        print(send("ADDLOCK", camera, pin, level, key))
    lock_count = -1

def refresh_locks(count):
    global locks, lock_count
    reply = send("LOCKS", camera)
    if reply.startswith("Error"):
        print(reply)
        lock_count = count 
        return
    locks = {}
    if reply != "NONE":
        for entry in reply.split(","):
            pin, level = entry.split(":")
            locks[int(pin)] = int(level)
    lock_count = count
    print("Camera " + camera + " locks: " + str(locks))

def restore():
    reply = send("UPDATE", camera, current_level, key)
    if reply == "Error invalid key!" or reply.startswith("Error: java.lang.ArrayIndexOutOfBoundsException"):
        print("Java was restarted, setting this camera up again")
        setup()
    else:
        print("Reconnected to the same Java program, still camera " + camera + " (" + reply + ")")

def reconnect():
    while(1):
        try:
            connect()
            restore()
            return
        except ConnectionError:
            print("Lost connection again while reconnecting, retrying...")
            time.sleep(1)

def reset_decision():
    global current_level, decided, decided_granted, candidate, stable
    current_level = 0
    decided = NOTHING
    decided_granted = False
    candidate = None
    stable = 0

def close_locks():
    # The person left: close everything. Lowering the level is not an access attempt, so it isn't logged.
    global current_level
    if current_level != NO_ACCESS:
        reply = send("UPDATE", camera, NO_ACCESS, key)
        print("Camera " + camera + " person left, locks closed: " + reply)
    current_level = NO_ACCESS

def attempt(user, level):
    # One access attempt. Java decides (lockout, permissions), logs it first, then moves the locks.
    global current_level, decided, decided_granted, decided_at
    user_id = user_ids.get(user, 0) if user is not None else 0
    reply = send("ACCESS", camera, key, user_id, level)
    decided, decided_at = user, time.time()
    decided_granted = reply == "GRANTED"
    current_level = level if decided_granted else NO_ACCESS
    who = user if user is not None else "unknown face"
    print("Camera " + camera + " attempt: " + who + " (user " + str(user_id) + ", level " + str(level) + ", score " + format(last_score, ".2f") + ") -> " + reply)
    
def load_face_profiles():
    global profiles, levels, user_ids, levels_mtime
    with registry_write_lock():
        profiles = {p.stem: load_profile(p) for p in FACES_DIR.glob("*.npy")}
        levels = json.loads(LEVELS_FILE.read_text()) if LEVELS_FILE.exists() else {}
        user_ids = json.loads(USER_IDS_FILE.read_text()) if USER_IDS_FILE.exists() else {}
        levels_mtime = file_mtime(LEVELS_FILE)
    missing = [name for name in profiles if name not in user_ids]
    print("Loaded " + str(len(profiles)) + " face profile(s)" + (", missing user IDs for: " + str(missing) if missing else ""))


def load_faces():
    global locks
    load_face_profiles()
    if LOCKS_FILE.exists():
        locks = {int(pin): int(level) for pin, level in json.loads(LOCKS_FILE.read_text()).items()}
    elif LOCAL_PI_SIMULATION and os.getenv("SIM_DEFAULT_LOCK", "1") == "1":
        locks = {17: 1}


def file_mtime(path):
    try:
        return path.stat().st_mtime_ns
    except FileNotFoundError:
        return None

def reload_levels():
    # The dashboard edits levels.json while this runs. If the level of the person in front of the
    # camera changed, close the locks (if they were open) and treat them as a new attempt.
    global levels, levels_mtime, last_levels_check
    if time.time() - last_levels_check < LEVELS_CHECK_S:
        return
    last_levels_check = time.time()
    mtime = file_mtime(LEVELS_FILE)
    if levels_mtime is None:
        levels_mtime = mtime
        return
    if mtime == levels_mtime:
        return
    try:
        new_levels = json.loads(LEVELS_FILE.read_text()) if mtime is not None else {}
    except (OSError, ValueError):
        return   # caught mid-write; try again next time
    levels_mtime = mtime
    old_levels, levels = levels, new_levels
    print("Access levels reloaded")
    if decided is NOTHING or decided is None:
        return
    if old_levels.get(decided, NO_ACCESS) != levels.get(decided, NO_ACCESS):
        print(decided + "'s access level changed, checking again")
        if decided_granted:
            close_locks()
        reset_decision()

def detect():
    # Returns (name or None, access level, whether a face was seen) for one camera frame.
    frame = webcam.capture()
    preview.submit(camera, frame)
    vector = extractor.extract(frame)
    if vector is None:
        return None, NO_ACCESS, False
    global last_score
    user, last_score = match(vector, profiles)
    if user is None:
        return None, NO_ACCESS, True
    return user, levels.get(user, NO_ACCESS), True

def process(user, level, face_seen):
    global misses, candidate, stable, decided, candidate_since
    if not face_seen:
        misses += 1
        candidate, stable = None, 0
        if misses >= MISS_LIMIT and decided is not NOTHING:
            decided = NOTHING
            close_locks()
        return
    misses = 0
    if user == candidate:
        stable += 1
    else:
        candidate, stable, candidate_since = user, 1, time.time()
    if stable < STABLE_FRAMES:
        return
    # Someone just granted whose face briefly scores as "unknown" (head turned, blur) is still the
    # same person; only treat it as a new attempt if it stays unknown for UNKNOWN_HOLD_S.
    if decided_granted and user is None and time.time() - candidate_since < UNKNOWN_HOLD_S:
        return
    same_person = decided is not NOTHING and decided == user
    retry_denied = same_person and not decided_granted and time.time() - decided_at >= RETRY_DENIED_S
    if not same_person or retry_denied:
        attempt(user, level)

def start():
    global webcam, extractor, preview
    webcam = Camera()
    preview = CameraPreview()
    extractor = FaceExtractor()
    load_faces()
    while(1):
        try:
            connect()
            setup()
            break
        except ConnectionError:
            print("Lost connection during setup, retrying...")
            time.sleep(1)

def run():
    start()
    paused = False
    retry_camera_at = 0.0
    while True:
        try:
            if enrollment_requested():
                if not paused:
                    close_locks()
                    webcam.close()
                    reset_decision()
                    paused = True
                    print("Recognition paused for enrollment.")
            elif paused and time.monotonic() >= retry_camera_at:
                try:
                    webcam.open()
                except CameraError as error:
                    print(f"Waiting to reopen the recognition camera: {error}")
                    retry_camera_at = time.monotonic() + 2
                else:
                    load_face_profiles()
                    paused = False
                    print("Recognition resumed.")

            if not paused:
                try:
                    reload_levels()
                    process(*detect())
                except CameraError:
                    if not enrollment_requested():
                        raise

            # Keep Java online and its existing lockout countdown running during enrollment.
            reply = send("CLOCK", camera)
            if reply.startswith("OK "):
                count = int(reply.split(" ")[1])
                if count != lock_count:
                    refresh_locks(count)
            else:
                print(reply)
        except ConnectionError as e:
            print("Lost connection to Java (" + str(e) + "), reconnecting...")
            reconnect()

        time.sleep(0.1)

def stop_on_sigterm(signum, frame):
    raise SystemExit(0)


if __name__ == "__main__":
    if LOCAL_PI_SIMULATION:
        signal.signal(signal.SIGTERM, stop_on_sigterm)
    try:
        run()
    except CameraError as error:
        sys.exit(f"Recognition camera error: {error}. Check camera permissions and close other camera apps.")
    finally:
        if webcam is not None:
            webcam.close()
