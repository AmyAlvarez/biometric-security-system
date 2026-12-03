from pathlib import Path
import socket
import subprocess
import time

HOST = "127.0.0.1"
PORT = 5050                             
CLASS_DIR = str(Path(__file__).resolve().parent)
JAVA_LOG = Path(CLASS_DIR) / "java.log"
JAVA_START_TIMEOUT = 15
RECONNECT_GRACE = 5
REPLY_TIMEOUT = 5

bridge = None
reader = None
camera = None
key = None
current_level = 1
locks = {}
lock_count = -1

def start_java():
    print("Java is not running, starting it (output in java.log)...")
    try:
        with open(JAVA_LOG, "a") as log:     # the child keeps its own copy of the handle
            subprocess.Popen(["java", "-cp", CLASS_DIR, "ControlMain", "--from-python"],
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
    if reply == "Success" or reply == "Error already at this access level!":
        print("Reconnected to the same Java program, still camera " + camera)
    else:
        print("Java was restarted, setting this camera up again")
        setup()

def reconnect():
    while(1):
        try:
            connect()
            restore()
            return
        except ConnectionError:
            print("Lost connection again while reconnecting, retrying...")
            time.sleep(1)

def run_lock_updates():
    pass

while(1):
    try:
        connect()
        setup()
        break
    except ConnectionError:
        print("Lost connection during setup, retrying...")
        time.sleep(1)

while(1):
    try:
        run_lock_updates()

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
