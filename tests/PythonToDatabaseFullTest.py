from pathlib import Path
import shutil
import socket
import subprocess
import time

HOST = "127.0.0.1"
PORT = 5050                             
PROJECT_DIR = Path(__file__).resolve().parents[2]
WEB_DIR = PROJECT_DIR / "java-web" / "biometric-web"
JAR = WEB_DIR / "target" / "biometric-web-0.0.1-SNAPSHOT.jar"
JAVA_LOG = Path(__file__).resolve().parent / "java.log"
JAVA_START_TIMEOUT = 60
RECONNECT_GRACE = 30
REPLY_TIMEOUT = 5
LEVEL_CHANGE_INTERVAL = 5
LEVEL_CHANGES = 10
BUILD_LOCK_PORT = 5051

bridge = None
reader = None
camera = None

hasRunUserTests = False;
key = None
current_level = 1
locks = {}
lock_count = -1
last_level_change = time.time()
level_changes = 0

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
                result = subprocess.run([mvn, "package", "-DskipTests"], cwd=str(WEB_DIR), stdout=log, stderr=subprocess.STDOUT)
        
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
        with open(JAVA_LOG, "a") as log: subprocess.Popen(["java", "-jar", str(JAR), "--from-python"],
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

    if reply != "NONE" and reply != "OK 0":
        for entry in reply.split(","):
            pin, level = entry.split(":")
            locks[int(pin)] = int(level)
    
    lock_count = count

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
    
    reply = send("ACCESS", camera, key, 1, level)

    if reply == "Success" or reply == "Error already at this access level!":
        current_level = level

    print("Camera " + camera + " access level " + str(level) + ": " + reply)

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
        if level_changes < LEVEL_CHANGES and time.time() - last_level_change >= LEVEL_CHANGE_INTERVAL:
            
            last_level_change = time.time()

            if current_level==1:
                temp_level = 0
            else:
                temp_level = 1
            
            run_lock_updates(temp_level)

            level_changes += 1
        else:
            if level_changes == LEVEL_CHANGES and not(hasRunUserTests):
                print(send("CHANGEUSERNAME", "EMP101", "Ayoung6192:)", "EMP101", "EMP004"))

                print(send("PULLLOG", "EMP004", "Ayoung6192:)"))
                time.sleep(20)
                print("Logs should have printed above.")
                ## time.sleep(20)
                print(send("PULLUSERS", "EMP004", "Ayoung6192:)"))
                print("User list should have printed above.")
                ## time.sleep(20)
                print(send("PULLLOCKS", "EMP004", "Ayoung6192:)"))
                print("Locks should have finished printing. (No locks implemented in test due to time restraints)")
                

                print(send("CHANGEPASSWORD", "EMP004", "Ayoung6192:)", "EMP004", "PasswordIs1234"))
                print(send("PULLUSERS", "EMP004", "PasswordIs1234"))
                print("(If userers were displayed, then password update was succesful!)")
                ## time.sleep(20)
                print(send("CHANGEPASSWORD", "EMP004", "PasswordIs1234", "EMP004", "Ayoung6192:)"))
                print("^^ Reverted password back ^^")

                print(send("CHANGEUSERNAME", "EMP004", "Ayoung6192:)", "EMP004", "EMP101"))
                print(send("PULLUSERS", "EMP101", "Ayoung6192:)"))
                print("Ryan Cofer's User ID should now be \"EMP101\"")
                ## time.sleep(20)
                print(send("CHANGEUSERNAME", "EMP101", "Ayoung6192:)", "EMP101", "EMP004"))
                print("^^ Reverted username back ^^")

                print(send("CHANGERNAME", "EMP004", "Ayoung6192:)", "Ryan Cofer", "R Cofer"))
                print(send("PULLUSERS", "EMP004", "Ayoung6192:)"))
                print("User ID EMP004's name should now be \"R Cofer\"")
                ## time.sleep(20)
                print(send("CHANGERNAME", "EMP004", "Ayoung6192:)", "R Cofer", "Ryan Cofer"))
                print("^^ Reverted username back ^^")
                
                ## print(send("NEWUSER", "EMP004", "Ayoung6192:)", "Billy", "Bob", "billy@gmail.edu", "EMP101"))
                ## print(send("PULLUSERS", "EMP004", "Ayoung6192:)"))

                hasRunUserTests = True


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
