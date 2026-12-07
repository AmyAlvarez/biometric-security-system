"""Recent changes in this commit will most likely be reversed.
These changes work, but are probably not needed."""

from contextlib import ExitStack

import cv2

from computer_vision.camera_handoff import LOCK_BUSY_ERRORS, camera_lock_path
from computer_vision.local_lock import local_lock

# custom error for probelms opening or reading from camera
class CameraError(RuntimeError):
    pass

class Camera:
    # store camera setting for later use
    def __init__(self, index=0, width=640, height=480):
        self.index = index
        self.width = width
        self.height = height
        self.cap = None
        self._resources = None

    def open(self):
        # connect to selected camera
        if self.cap is not None:
            return self

        path = camera_lock_path(self.index)
        path.parent.mkdir(parents=True, exist_ok=True)
        # Acquire ownership before opening the webcam so cooperating processes take turns.
        with ExitStack() as resources:
            try:
                resources.enter_context(local_lock(path, blocking=False))
            except OSError as error:
                if error.errno in LOCK_BUSY_ERRORS:
                    raise CameraError("Camera is busy. Stop recognition or wait for the other enrollment.") from error
                raise

            cap = cv2.VideoCapture(self.index)
            resources.callback(cap.release)
            if not cap.isOpened():
                raise CameraError(f"Could not open camera {self.index}. Check camera permissions and close other camera apps.")
            # set requested frame dimensions
            cap.set(cv2.CAP_PROP_FRAME_WIDTH, self.width)
            cap.set(cv2.CAP_PROP_FRAME_HEIGHT, self.height)
            self.cap = cap
            # Keep both resources open until close(). If setup fails, the stack cleans them up here.
            self._resources = resources.pop_all()
        return self

    def capture(self):
        # open camera if not opened yet
        if self.cap is None:
            self.open()
        # skip some frames to get more recent image
        for _ in range(2):  
            self.cap.grab()
        ok, frame = self.cap.read()
        if not ok:
            raise CameraError("camera returned no frame")
        return frame

    def close(self):
        # release camera when finish using 
        if self._resources is not None:
            resources, self._resources = self._resources, None
            self.cap = None
            # ExitStack releases OpenCV first, then unlocks the file for the next process.
            resources.close()

    def __enter__(self):
        # allow camera to be used with a 'with' statement
        return self.open()

    def __exit__(self, *args):
        # auto release when leaving the 'with' block
        self.close()


def load_image(path):
    # load an image from given file path
    img = cv2.imread(str(path))
    if img is None:
        raise CameraError(f"could not read image {path}")
    return img
