"""Coordinate camera ownership within one checkout, across local processes."""

from errno import EACCES, EAGAIN
from pathlib import Path

from computer_vision.local_lock import local_lock

DATA_DIR = Path(__file__).resolve().parents[1] / "data"
# This lock asks recognition to pause. Each camera has a separate lock for actual ownership.
ENROLLMENT_REQUEST = DATA_DIR / "camera-enrollment.lock"
LOCK_BUSY_ERRORS = (EACCES, EAGAIN)


def camera_lock_path(index=0):
    return DATA_DIR / f"camera-{index}.lock"


def lock_is_held(path):
    # Lock files can remain on disk. Try to acquire the OS lock to see if it is in use.
    if not path.exists():
        return False
    try:
        with local_lock(path, blocking=False):
            return False
    except OSError as error:
        if error.errno in LOCK_BUSY_ERRORS:
            return True
        raise


def enrollment_requested():
    return lock_is_held(ENROLLMENT_REQUEST)


def request_enrollment():
    DATA_DIR.mkdir(parents=True, exist_ok=True)
    return local_lock(ENROLLMENT_REQUEST, blocking=False)
