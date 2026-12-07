"""Face enrollment and lock access levels stored on the Pi.

scripts/enroll.py writes these files and main.py reads them:
  data/faces/<name>.npy   face profile (its file date is the enrollment date)
  data/user_ids.json      name -> users.user_id in MySQL
  data/levels.json        name -> access level (a lock opens when level >= the lock's level)

The dashboard only changes levels.json. main.py re-reads it while running.
"""

import json
import threading
from datetime import datetime, timezone
from pathlib import Path

DATA_DIR = Path(__file__).resolve().parents[3] / "data"

# Dashboard names for the numeric levels; the position is the number main.py uses.
LEVEL_NAMES = ("none", "level_1", "level_2", "level_3", "top_secret")

_write_lock = threading.Lock()


def faces_dir():
    return DATA_DIR / "faces"


def levels_file():
    return DATA_DIR / "levels.json"


def user_ids_file():
    return DATA_DIR / "user_ids.json"


def _read_json(path):
    try:
        return json.loads(path.read_text())
    except FileNotFoundError:
        return {}


def _write_json(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp = path.with_suffix(".tmp")
    tmp.write_text(json.dumps(data, indent=2, sort_keys=True) + "\n")
    tmp.replace(path)


def level_name(level):
    level = int(level)
    if level <= 0:
        return LEVEL_NAMES[0]
    return LEVEL_NAMES[min(level, len(LEVEL_NAMES) - 1)]


def level_number(name):
    return LEVEL_NAMES.index(name)


def enrolled_faces():
    """{user_id: (face name, enrolled date)} for every user with a face profile on this Pi."""
    faces = {}
    for name, user_id in _read_json(user_ids_file()).items():
        profile = faces_dir() / f"{name}.npy"
        if not profile.exists():
            continue
        enrolled = datetime.fromtimestamp(profile.stat().st_mtime, tz=timezone.utc).date()
        current = faces.get(int(user_id))
        # One face per user is expected; if there are two, report the newest.
        if current is None or enrolled >= current[1]:
            faces[int(user_id)] = (name, enrolled)
    return faces


def levels():
    return _read_json(levels_file())


def set_level(face_name, level):
    with _write_lock:
        data = levels()
        data[face_name] = int(level)
        _write_json(levels_file(), data)


def clear_level(face_name):
    """Remove all clearance (used when a user is removed)."""
    set_level(face_name, 0)
