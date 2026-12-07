# Biometric Security System

CSE 2410 team project: facial-recognition access control. A camera captures a face, the
recognition engine (Raspberry Pi) identifies the person, the access control system grants
or denies access, and a Java controller operates the physical lock. Administrators manage
users and review access logs through a web dashboard.

Team: Ryan Cofer, Alexis Young, Amy Alvarez, Equento Ruch, Gustavo Chazan

Everything shares one MySQL database, `biometric_security_db`.

## Project layout

```
main.py                     the program that runs on the Pi (camera -> recognition -> Java)
computer_vision/            camera, face detection and matching code
  models/                   the two ONNX model files go here (not in git)
scripts/
  setup_pi.sh               installs everything on a fresh Pi
  enroll.py                 enroll, list or remove a face
  pi_component_test.py      bench test for the LEDs, buzzer, door sensor and lock
  seed_db.py                placeholder for seeding the database (empty for now)
java-web/biometric-web/     Spring Boot dashboard + the access control logic (com.biometric.logic)
backend/, frontend/         an older FastAPI version of the dashboard (not used anymore)
hardware/
  wiring/README.md          pin map and circuits
  lock-controller/          standalone lock test program (Java + Pi4J)
database/                   full MySQL dump with sample users
db/schema.sql               tables only
tests/                      pytest tests + the full Python-to-database test script
docs/                       milestones, ADRs, diagrams, demo link
Makefile                    shortcuts for setting up the Python environment
```

1. **Computer vision (Python).** `main.py` reads frames from the webcam, finds the face with
   YuNet, turns it into a feature vector with SFace and compares it against the enrolled faces
   in `data/faces/`. 
2. **Access control and web app (Java, Spring Boot).** It runs the web
   dashboard on port 8080, and it listens on port 5050 for messages from `main.py`
   (`ACCESS`, `UPDATE`, `CLOCK`). For each attempt it checks the user's permissions in MySQL,
   enforces the lockout after too many failures, writes to `access_logs` and drives the lock.
3. **Lock Hardware.** Uses a 12V lock-style cabinet solenoid and a MOSFET switch module on GPIO17 (physical pin 11). Uses red and green LEDs, along with a buzzer for the door. The wiring is in `hardware/wiring/README.md`

## What you need
- Python 3.10 or newer
- Java 21 and Maven
- MYSQL 8
- A USB webcame (we use a Logitech C922)
- For the real/physical lockbox (a Raspberry Pi 4)


## Setup

### 1. Database

Create the database and load the dump. It has the tables, our sample users and the three
permissions (Basic Access, Restricted Access, Administrator):

```sh
mysql -u root -p -e "CREATE DATABASE biometric_security_db"
mysql -u root -p biometric_security_db < database/biometric_security_db.sql
```

If you'd rather start with empty tables, load `db/schema.sql` instead and add the three
permissions yourself. Then create a MySQL user for the app and give it access to the database.

### 2. Settings

Copy the example file and fill in your own values:

```sh
cp .env.example .env
```

| Setting | What it's for |
|---|---|
| `DB_HOST`, `DB_PORT`, `DB_NAME` | Where MySQL is. Defaults are `localhost`, `3306` and `biometric_security_db` |
| `DB_USER`, `DB_PASSWORD` | The MySQL user from step 1 |
| `PI_API_KEY` | Shared secret for the Spring Boot device APIs. Any long random string works |
| `BACKEND_API_URL` | Optional. If it's set, Java sends access logs to this URL instead of writing them itself |

Spring Boot doesn't read `.env` by itself, so load the values into your terminal before you
start Java (or `main.py`, since it can start Java for you):

```sh
set -a; source .env; set +a          # macOS, Linux, Pi
```

On Windows PowerShell, set them one at a time, for example `$env:DB_USER = "biometric_app"`.

### 3. Python environment

This is for the face recognition code.

```sh
make venv
source .venv/bin/activate            # Windows: .\.venv\Scripts\Activate.ps1
make deps
```

No `make`? Run `python -m venv .venv`, activate it, then `pip install -r requirements.txt`.

### 4. Face models

```sh
python3 computer_vision/models/download_models.py
```

This downloads `face_detection_yunet_2023mar.onnx` and `face_recognition_sface_2021dec.onnx`
into `computer_vision/models/` and checks that OpenCV can load them. Add `--force` to download
them again. You need OpenCV 4.8 or newer. If the download fails, the links are in
`computer_vision/models/README.md` and you can save the files there by hand.

### 5. Build the Java app and set the admin password

Changes in the admin window need an administrator's employee ID plus a password stored in the
database. Build the app, then set the password once from a terminal:

```sh
cd java-web/biometric-web
mvn package -DskipTests
java -jar target/biometric-web-0.0.1-SNAPSHOT.jar --setup-log-password
cd ../..
```

It asks for an employee ID and a password. That employee needs the Administrator permission
(in the sample data, that's EMP004).

### 6. Raspberry Pi

On a freshly flashed Raspberry Pi OS (64-bit), clone the repo and run this from the repo root:

```sh
bash scripts/setup_pi.sh
```

It installs OpenCV from apt (that build already includes YuNet and SFace), Java and Maven,
creates `.venv`, adds you to the `gpio`, `video` and `dialout` groups and checks the camera.
Log out and back in after the first run. You still need to do steps 2, 4 and 5 on the Pi.

Wire everything as shown in `hardware/wiring/README.md`, then check it:

```sh
python3 scripts/pi_component_test.py
```

Type `a` to run all the checks (LEDs, buzzer, door sensor and a 3 second unlock), `c` to check
the camera and `q` to quit. Only one program can use the GPIO pins at a time, so quit this
before you start `main.py`.

## Using it

### Start the Java app

From the repo root, with the settings from step 2 loaded:

```sh
java -jar java-web/biometric-web/target/biometric-web-0.0.1-SNAPSHOT.jar --gui
```

This starts the Spring Boot dashboard, the port 5050 bridge that `main.py` connects to, and the
desktop admin window. Leave off `--gui` if there's no screen (for example over SSH). If you
skip this step, `main.py` starts Java by itself in the background, just without the window.

### Web dashboard

Open http://localhost:8080/. It shows how many employees and access log entries there are, and
a table of every employee with their email, permissions and whether they're active. For now the
web dashboard is read-only. Use the admin window for changes.

### Admin window

Pick a request type, fill in the administrator's employee ID and the password from step 5, and
press Execute request. It can:

- add a user (first name, last name, email, employee ID)
- view users, the access logs and the lock status
- change an employee's ID or name, or the admin password
- add a lock (GPIO pin and the access level it needs)

New users start with no permissions and no face. Their face is enrolled next, with the camera.

### Enroll a face

Stop `main.py` first, since only one program can use the camera. Then:

```sh
python3 scripts/enroll.py Equento --user-id 6 --level 1
```

`--user-id` is the number in the first column of the admin window's user list (`users.user_id`)
and `--level` is their access level. Level 0 means they're recognized but can't open anything. The script takes several samples, checks
they're all the same person and that the face isn't already enrolled, then saves
`data/faces/Equento.npy`, `data/levels.json` and `data/user_ids.json`.

```sh
python3 scripts/enroll.py --list            # who is enrolled
python3 scripts/enroll.py --remove Equento  # remove someone
```

Face data stays in `data/`, which is in `.gitignore`. Please don't commit it.

### Run the lockbox

```sh
python3 main.py
```

It connects to Java (starting it if needed), loads the enrolled faces and starts watching the
camera. Every attempt is printed in the terminal with the person, their level, the match score
and GRANTED or DENIED, and it's saved to `access_logs`. Stop it with Ctrl+C.

- **Granted:** the lock opens and the green LED stays on, with one short beep. The lock closes
  when the person walks away, and never stays open longer than 10 seconds so the solenoid
  doesn't overheat.
- **Denied:** the red LED blinks 3 times, with two short beeps.
- **Locked out:** after 5 failed attempts in a row, the red LED flashes and nobody gets in for
  5 minutes. For a demo you can shorten that with `LOCKOUT_MAX_FAILED` and `LOCKOUT_SECONDS`
  (for example 3 and 60).

If an attempt can't be written to the access log, it's denied. The lock only opens for an
attempt that got logged.

The locks come from `data/locks.json`, which maps a GPIO pin to the level needed to open it:

```json
{"17": 1}
```

The solenoid on GPIO17 opens for anyone with level 1 or higher. You can also add
locks from the admin window. If you edit someone's level in `data/levels.json` while `main.py`
is running, it picks up the change.

On a laptop, where `pinctrl` isn't installed, Java simulates the lock and just prints what it
would have done. You can force that on the Pi with `LOCK_SIMULATE=1`, which is handy when the
solenoid isn't plugged in.

### Testing the lock by itself

`hardware/lock-controller` is a small console program for testing the solenoid without the rest
of the system. Its README lists the commands:

```sh
cd hardware/lock-controller
mvn package
java -jar target/lock-controller.jar
```

## Running the tests

### Python

From the repo root, with the venv active:

```sh
python3 -m pytest tests -v
```

Point pytest at the `tests` folder. Plain `pytest` (and `make test`) also tries to load
`scripts/pi_component_test.py`, which only works on a Pi, so it stops with an import error
anywhere else.

These tests don't need MySQL, the webcam or the model files. There are 19 right now and they
all pass. 

| File | Checks |
|---|---|
| `tests/test_matching.py` | Cosine similarity, the 0.36 threshold, rejecting a stranger, saving and loading face profiles |
| `tests/test_users.py` | Admin sign-in and blocking repeated failed sign-ins, the user list, adding and removing users, changing access levels. Uses an in-memory SQLite copy of the tables and a temporary `data/` folder |

### Python to Java to database (full run)

`tests/PythonToDatabaseFullTest.py` checks the whole path from Python, through the port 5050
bridge, into the Java logic and MySQL, without needing a camera. It isn't a pytest test. It's a
script you run and watch.

Start Java first, with MySQL running and the settings from step 2 loaded:

```sh
java -jar java-web/biometric-web/target/biometric-web-0.0.1-SNAPSHOT.jar
```

Then, in a second terminal from the repo root:

```sh
python3 tests/PythonToDatabaseFullTest.py
```

It registers itself as a camera, then switches the access level between 0 and 1 every
10 seconds, 10 times. It also adds a test user (Billy Bob) through the admin login, so the
admin employee ID and password near the bottom of the script have to match yours. Each reply
from Java is printed, and the attempts end up in the `access_logs` table, so you can check
them on the dashboard. It keeps running after that, so stop it with Ctrl+C. Use a test
database, because it writes real rows. The second time you run it, adding the user fails
because that employee ID already exists. That's expected.


### By hand on the Pi

Some things can only be checked with the real hardware: the wiring
(`scripts/pi_component_test.py`), recognition with the real camera and lighting, and the whole
flow of adding someone in the admin window, enrolling their face, running `main.py`, and watching
the lock open and the attempt show up in the access log.


## More documentation

- `hardware/wiring/README.md`: pin map, circuits and safety rules
- `hardware/lock-controller/README.md`: the lock controller
- `computer_vision/models/README.md`: model files and download links
- `docs/`: milestone documents and architecture decision records
