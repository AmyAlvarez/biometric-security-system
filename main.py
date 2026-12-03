from pathlib import Path
import shutil
import socket
import subprocess
import sys
import time
import json

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from computer_vision.camera import Camera
from computer_vision.feature_extraction import FaceExtractor
from computer_vision.matching import load_profile, match

HOST = "127.0.0.1"
PORT = 5050                             
PROJECT_DIR = Path(__file__).resolve().parents[1]
WEB_DIR = PROJECT_DIR / "java-web" / "biometric-web"
JAR = WEB_DIR / "target" / "biometric-web-0.0.1-SNAPSHOT.jar"
JAVA_LOG = Path(__file__).resolve().parent / "java.log"
JAVA_START_TIMEOUT = 60
RECONNECT_GRACE = 30
REPLY_TIMEOUT = 5
LEVEL_CHANGE_INTERVAL = 10
LEVEL_CHANGES = 3
BUILD_LOCK_PORT = 5051
FACES_DIR = PROJECT_DIR / "data" / "faces"
LEVELS_FILE = PROJECT_DIR / "data" / "levels.json"
NO_ACCESS = 99
MISS_LIMIT = 3

bridge = None
reader = None
camera = None
key = None
current_level = 1
locks = {}
lock_count = -1
last_level_change = time.time()
level_changes = 0
webcam = None
extractor = None
profiles = {}
levels = {}
misses = 0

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
            if time.time() - first_try > RECONNECT_GRACE:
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
    print(send("UPDATE", camera, current_level, key))
    for pin, level in locks.items(): 
        print(send("ADDLOCK", camera, pin, level))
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

def run_lock_updates(level):
    global current_level
    if level == current_level:
        return
    reply = send("UPDATE", camera, level, key)
    if reply == "Success" or reply == "Error already at this access level!":
        current_level = level
    print("Camera " + camera + " access level " + str(level) + ": " + reply)


def load_faces():
    global profiles, levels
    profiles = {p.stem: load_profile(p) for p in FACES_DIR.glob("*.npy")}
    levels = json.loads(LEVELS_FILE.read_text()) if LEVELS_FILE.exists() else {}

def detect_level():
    global misses
    vector = extractor.extract(webcam.capture())
    user = match(vector, profiles)[0] if vector is not None else None
    if user is None:
        misses += 1
        return current_level if misses < MISS_LIMIT else NO_ACCESS
    misses = 0
    return levels.get(user, NO_ACCESS)

def start():
    global webcam, extractor
    webcam = Camera().open()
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
    while(1):
        try:
            run_lock_updates(detect_level())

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

if __name__ == "__main__":
    run()
