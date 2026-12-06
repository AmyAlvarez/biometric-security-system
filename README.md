# Biometric Security System

CSE 2410 team project: facial-recognition access control. A camera captures a face, the
recognition engine (Raspberry Pi) identifies the person, the access control system grants
or denies access, and a Java controller operates the physical lock. Administrators manage
users and review access logs through a web dashboard.

1. **Computer vision (Python).** `main.py` reads frames from the webcam, finds the face with
   YuNet, turns it into a feature vector with SFace and compares it against the enrolled faces
   in `data/faces/`. It also checks image quality (too dark, too far, two people, covered face,
   and so on) and shows a status screen with the live feed and a banner like ACCESS GRANTED or
   LOCKED OUT.
2. **Access control and web app (Java, Spring Boot).** It runs the web
   dashboard on port 8080, and it listens on port 5050 for messages from `main.py`
   (`ACCESS`, `UPDATE`, `CLOCK`). For each attempt it checks the user's permissions in MySQL,
   enforces the lockout after too many failures, writes to `access_logs` and drives the lock.
3. **Lock Hardware.** 
   

## Setup

### 1. Database


### 2. Web app (Spring Boot)



### 3. Computer vision (Python)

On the Pi, `scripts/setup_pi.sh` does most of this for you (see the next section). On a laptop:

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

Run it:

```sh
python3 main.py              # opens the status window if there's a desktop
python3 main.py --headless   # no window
```

Press `q` or Esc in the window to stop. The locks close on exit.

### 4. Raspberry Pi and lock


