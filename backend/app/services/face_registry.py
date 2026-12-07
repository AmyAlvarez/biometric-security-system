"""Face enrollment and lock access levels stored on the Pi.

scripts/enroll.py writes these files and main.py reads them:
  data/faces/<name>.npy   face profile (its file date is the enrollment date)
  data/user_ids.json      name -> users.user_id in MySQL
  data/levels.json        name -> access level (a lock opens when level >= the lock's level)

main.py re-reads levels.json while running.
"""

import json
import threading
from contextlib import contextmanager
from datetime import datetime, timezone
from pathlib import Path
from uuid import uuid4

from computer_vision.local_lock import local_lock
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
        # Retiremetn can move the file after reading the registry, so skip it if it is already gone.
        try:
            modified_at = profile.stat().st_mtime
        except FileNotFoundError:
            continue
        enrolled = datetime.fromtimestamp(modified_at, tz=timezone.utc).date()
        current = faces.get(int(user_id))
        # One face per user is expected; if there are two, report the newest.
        if current is None or enrolled >= current[1]:
            faces[int(user_id)] = (name, enrolled)
    return faces


def registered_user_ids():
    # Include registry entries whose face file is missing so stale mappings can be cleaned up.
    return {int(user_id) for user_id in _read_json(user_ids_file()).values()}


def levels():
    return _read_json(levels_file())


@contextmanager
def registry_write_lock():
    DATA_DIR.mkdir(parents=True, exist_ok=True)
    # The thread lock covers concurrent requests. The file lock also covers other Python processes.
    with _write_lock, local_lock(DATA_DIR / "face-registry.lock"):
        yield


def set_level(face_name, level):
    with registry_write_lock():
        # Check again while holding the lock in case the profile was just retired.
        if face_name not in _read_json(user_ids_file()) or not (faces_dir() / f"{face_name}.npy").is_file():
            return False
        data = levels()
        data[face_name] = int(level)
        _write_json(levels_file(), data)
        return True


def retire_faces(user_ids):
    """Revoke access and move profiles of deactivated employees out of the matcher."""
    if not user_ids:
        return
    with registry_write_lock():
        registry = _read_json(user_ids_file())
        retired = [name for name, user_id in registry.items() if int(user_id) in user_ids]
        if not retired:
            return

        # Write level 0 first because running recognition can still have the old profile in memory.
        access = levels()
        access.update(dict.fromkeys(retired, 0))
        _write_json(levels_file(), access)

        # Recognition scans data/faces. Move retired profiles outside that directory.
        archive = DATA_DIR / "retired-faces"
        for name in retired:
            profile = faces_dir() / f"{name}.npy"
            if profile.is_file():
                archive.mkdir(exist_ok=True)
                profile.replace(archive / f"{registry[name]}-{uuid4().hex}.npy")
            del registry[name]
        _write_json(user_ids_file(), registry)
