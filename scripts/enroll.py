#!/usr/bin/env python3
"""Enroll a person's face for the lockbox (Use Case 1).

Takes several face samples from the webcam, checks they are one consistent person who isn't
already enrolled, and saves:
  data/faces/<name>.npy   averaged SFace profile (what main.py matches against)
  data/levels.json        name -> access level (a lock opens when level >= the lock's level)
  data/user_ids.json      name -> users.user_id in MySQL (logged with every attempt)

Stop main.py first: only one program can use the camera. Start main.py again afterwards;
it loads faces when it starts.

Examples (run from the repo folder):
  python3 scripts/enroll.py Equento --user-id 3 --level 1
  python3 scripts/enroll.py Guest --user-id 5 --level 0      # recognized, but no clearance
  python3 scripts/enroll.py --list
  python3 scripts/enroll.py --remove Guest

--user-id is the number in the first column of the admin GUI's user list (users.user_id).
"""

import argparse
import json
import re
import sys
import time
from contextlib import closing
from pathlib import Path

import numpy as np

PROJECT_DIR = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(PROJECT_DIR))

from backend.app.services.face_registry import registry_write_lock  # noqa: E402
from computer_vision.camera import Camera, CameraError, load_image  # noqa: E402
from computer_vision.feature_extraction import FaceExtractor, MIN_FACE_SIZE  # noqa: E402
from computer_vision.matching import DEFAULT_THRESHOLD, load_profile, match, save_profile, similarity  # noqa: E402

DATA_DIR = PROJECT_DIR / "data"
FACES_DIR = DATA_DIR / "faces"
LEVELS_FILE = DATA_DIR / "levels.json"
USER_IDS_FILE = DATA_DIR / "user_ids.json"
NAME_RULE = re.compile(r"^[A-Za-z0-9_-]{1,40}$")
SAMPLE_GAP_S = 0.4


def read_json(path):
    return json.loads(path.read_text()) if path.exists() else {}


def write_json(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp = path.with_suffix(".tmp")
    tmp.write_text(json.dumps(data, indent=2, sort_keys=True) + "\n")
    tmp.replace(path)


def count_faces(extractor, image):
    """Faces big enough to use (the same size rule as FaceExtractor)."""
    height, width = image.shape[:2]
    extractor.detector.setInputSize((width, height))
    _, faces = extractor.detector.detect(image)
    if faces is None:
        return 0
    return sum(1 for f in faces if min(f[2], f[3]) >= MIN_FACE_SIZE)


def frames_from_camera(index, timeout_s):
    cam = Camera(index).open()
    try:
        end = time.time() + timeout_s
        while time.time() < end:
            yield cam.capture()
    finally:
        cam.close()


def frames_from_images(paths):
    for p in paths:
        yield load_image(p)


def collect_samples(extractor, frames, wanted, existing, gap_s=SAMPLE_GAP_S, quiet=False):
    """Return a list of normalized vectors from one consistent person, or raise ValueError."""
    samples = []
    last = 0.0
    shown = None
    for frame in frames:
        n = count_faces(extractor, frame)
        status = "no face" if n == 0 else "one person at a time" if n > 1 else None
        if status:
            if status != shown and not quiet:
                print("  ...", status)
            shown = status
            continue
        shown = None
        if time.time() - last < gap_s:
            continue
        vector = extractor.extract(frame)
        if vector is None:
            continue
        if not samples:
            who, score = match(vector, existing)
            if who is not None:
                raise ValueError(f"this face is already enrolled as '{who}' (similarity {score:.2f})")
        elif similarity(samples[0], vector) < DEFAULT_THRESHOLD:
            print("  ...different face than the first sample, starting over")
            samples = []
            continue
        samples.append(vector)
        last = time.time()
        if not quiet:
            print(f"  sample {len(samples)}/{wanted}")
        if len(samples) >= wanted:
            return samples
    raise ValueError(f"only got {len(samples)} of {wanted} usable samples")


def check_profile_target(name, user_id, profile_path, replace):
    if profile_path.exists() and not replace:
        sys.exit(f"'{name}' is already enrolled. Use --replace to enroll them again.")
    user_ids = read_json(USER_IDS_FILE)
    if any(n != name and uid == user_id for n, uid in user_ids.items()):
        sys.exit(f"user_id {user_id} is already enrolled.")
    return user_ids


def enroll(args):
    name = args.name
    if not NAME_RULE.match(name):
        sys.exit("Name must be 1-40 letters, digits, '-' or '_' (it becomes a file name).")
    if args.user_id is None or args.user_id <= 0:
        sys.exit("--user-id is required: the person's users.user_id from the database (a positive number).")
    if args.level < 0:
        sys.exit("--level can't be negative.")

    profile_path = FACES_DIR / f"{name}.npy"
    check_profile_target(name, args.user_id, profile_path, args.replace)

    existing = {p.stem: load_profile(p) for p in FACES_DIR.glob("*.npy") if p.stem != name}
    extractor = FaceExtractor()

    if args.images:
        frames = frames_from_images(args.images)
        print(f"Enrolling {name} from {len(args.images)} image(s)...")
    else:
        frames = frames_from_camera(args.camera, args.timeout)
        print(f"Enrolling {name}: look at the camera, alone, until {args.samples} samples are taken...")

    try:
        with closing(frames):
            samples = collect_samples(extractor, frames, args.samples, existing,
                                      gap_s=0.0 if args.images else SAMPLE_GAP_S)
            profile = np.mean(samples, axis=0)
            profile = profile / np.linalg.norm(profile)
            with registry_write_lock():
                user_ids = check_profile_target(name, args.user_id, profile_path, args.replace)
                new_profile = not profile_path.exists()
                try:
                    save_profile(profile, profile_path)
                    levels = read_json(LEVELS_FILE)
                    levels[name] = args.level
                    write_json(LEVELS_FILE, levels)
                    user_ids[name] = args.user_id
                    write_json(USER_IDS_FILE, user_ids)
                except OSError:
                    if new_profile:
                        profile_path.unlink(missing_ok=True)
                    raise
    except CameraError as error:
        sys.exit(str(error))
    except ValueError as e:
        sys.exit(f"Enrollment failed: {e}.")

    spread = min(similarity(profile, s) for s in samples)
    print(f"Enrolled {name}: user_id {args.user_id}, level {args.level}, "
          f"{len(samples)} samples (lowest sample-to-profile similarity {spread:.2f}).")
    print("Restart main.py so it loads the new face.")


def list_people():
    levels = read_json(LEVELS_FILE)
    user_ids = read_json(USER_IDS_FILE)
    names = sorted({p.stem for p in FACES_DIR.glob("*.npy")} | set(levels) | set(user_ids))
    if not names:
        print("Nobody is enrolled yet.")
        return
    print(f"{'Name':20} {'user_id':>8} {'level':>6}  face")
    for n in names:
        face = "yes" if (FACES_DIR / f"{n}.npy").exists() else "MISSING"
        print(f"{n:20} {str(user_ids.get(n, '-')):>8} {str(levels.get(n, '-')):>6}  {face}")


def remove(name):
    found = False
    path = FACES_DIR / f"{name}.npy"
    with registry_write_lock():
        if path.exists():
            path.unlink()
            found = True
        for f in (LEVELS_FILE, USER_IDS_FILE):
            data = read_json(f)
            if name in data:
                del data[name]
                write_json(f, data)
                found = True
    print(f"Removed {name}." if found else f"'{name}' is not enrolled.")
    if found:
        print("Restart main.py so it forgets them.")


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("name", nargs="?", help="person's name (letters, digits, - or _)")
    ap.add_argument("--user-id", type=int, help="users.user_id in MySQL (required to enroll)")
    ap.add_argument("--level", type=int, default=1, help="access level (default 1; 0 = no clearance)")
    ap.add_argument("--samples", type=int, default=5, help="face samples to average (default 5)")
    ap.add_argument("--camera", type=int, default=0, help="camera index (default 0)")
    ap.add_argument("--timeout", type=float, default=30, help="seconds to wait for samples (default 30)")
    ap.add_argument("--replace", action="store_true", help="enroll again over an existing profile")
    ap.add_argument("--images", nargs="+", help="enroll from photo files instead of the camera (testing)")
    ap.add_argument("--list", action="store_true", help="list enrolled people")
    ap.add_argument("--remove", metavar="NAME", help="remove a person")
    args = ap.parse_args()

    if args.list:
        list_people()
    elif args.remove:
        remove(args.remove)
    elif args.name:
        enroll(args)
    else:
        ap.print_help()


if __name__ == "__main__":
    main()
