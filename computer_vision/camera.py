import cv2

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

    def open(self):
        # connect to selected camera
        cap = cv2.VideoCapture(self.index)
        if not cap.isOpened():
            raise CameraError(f"could not open camera {self.index}")

        # set requested frame dimensions
        cap.set(cv2.CAP_PROP_FRAME_WIDTH, self.width)
        cap.set(cv2.CAP_PROP_FRAME_HEIGHT, self.height)
        self.cap = cap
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
        if self.cap is not None:
            self.cap.release()
            self.cap = None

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
