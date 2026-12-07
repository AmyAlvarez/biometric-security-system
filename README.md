# Biometric Security System

CSE 2410 team project: facial-recognition access control. A camera captures a face, the
recognition engine (Raspberry Pi) identifies the person, the access control system grants
or denies access, and a Java controller operates the physical lock. Administrators manage
users and review access logs through a web dashboard.

1. **Computer vision (Python).** `main.py` reads frames from the webcam, finds the face with
   YuNet, turns it into a feature vector with SFace and compares it against the enrolled faces
   in `data/faces/`. 
2. **Access control and web app (Java, Spring Boot).** It runs the web
   dashboard on port 8080, and it listens on port 5050 for messages from `main.py`
   (`ACCESS`, `UPDATE`, `CLOCK`). For each attempt it checks the user's permissions in MySQL,
   enforces the lockout after too many failures, writes to `access_logs` and drives the lock.
3. **Lock Hardware.** Uses a 12V lock-style cabinet solenoid and a MOSFET switch module on GPIO17 (physical pin 11). Uses red and green LEDs, along with a buzzer for the door. The wiring is in `hardware/wiring/README.md`
   

## Setup

### 1. Database


### 2. Web app (Spring Boot)



### 3. Computer vision (Python)

On a laptop:

```sh
make venv
source .venv/bin/activate        # Windows: .\.venv\Scripts\Activate.ps1
make deps
python3 scripts/download_models.py
```

The download script puts `face_detection_yunet_2023mar.onnx` and
`face_recognition_sface_2021dec.onnx` into `computer_vision/models/` and checks that OpenCV can
load them. You need OpenCV 4.8 or newer. If the script can't reach GitHub or Hugging Face, the
links are in `computer_vision/models/README.md` and you can download them by hand.

Enroll someone (stop `main.py` first, only one program can use the camera):

```sh
python3 scripts/enroll.py Equento --user-id 3 --level 1
python3 scripts/enroll.py --list
python3 scripts/enroll.py --remove Equento
```

`--user-id` is the person's `user_id` in MySQL, so add them on the dashboard first. Enrollment
saves `data/faces/<name>.npy`, `data/levels.json` and `data/user_ids.json`.

### Run the Pi software on a laptop

Use GNU Make and the project's Python environment on Windows, Linux, or macOS.
On Windows, activate the environment with `\.venv\Scripts\Activate.ps1` in PowerShell
or `\.venv\Scripts\activate.bat` in Command Prompt. On Linux and macOS, run
`source .venv/bin/activate`.

Use your local MySQL database and its settings in `.env`. The development launcher
uses the real webcam and face models and keeps Java's GPIO simulation enabled.

**POSSIBLY MISSING NEED TO SETUP ADMIN PASSWORD, HOW TO SET UP DATABASE**

1. Activate the Python environment. Run `make setup-local` to check the prerequisites.
2. Start `make run-pi-sim` and open the FastAPI dashboard at `http://127.0.0.1:8000`.
   If `data/locks.json` is absent, the launcher uses one simulated lock at level 1.
   Add a test employee or open a pending employee and choose **Enroll Face**.
3. Choose **Start enrollment** and look into the laptop's webcam until the five
   samples are captured. Recognition pauses, releases the webcam, then reloads
   face profiles and resumes afterward. Assign **Level 1 Access** from the confirmation
   screen for a grant test, or leave **No access** for a denial test.
4. Present the enrolled face, watch the simulated decision in the terminal, and
   check **Access log** in FastAPI. Press Ctrl+C when you want to stop all three processes.

`make run-all` is available when you want both websites with the camera free.
Both launch targets can also be run without Make. After activating the Python
environment, use `python -m scripts.run_local run-all` or
`python -m scripts.run_local run-pi-sim` from the project folder. The equivalent
setup check is `python -m scripts.check_local_setup`.

**Pi view** shows the selected camera's live preview, its lock state, and recent
attempts from the current Java session. **Access log** shows stored attempts from
MySQL. **Locks** lists configured pins and lets an administrator register a lock
on an online camera. The controller lists supported GPIO outputs. The project wiring
example uses BCM GPIO 17.
To try Add Lock with the default simulated lock disabled, run
`make run-pi-sim SIM_DEFAULT_LOCK=0` in a checkout without `data/locks.json`.
Locks added from the website apply to the current controller session.

### 4. Raspberry Pi and lock

Use `scripts/setup_pi.sh` on the Pi, then run `python3 main.py` from the project folder.


