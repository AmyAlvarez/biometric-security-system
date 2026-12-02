import cv2

class CameraError(RuntimeError):
    pass

class Camera:
    def __init__(self, index=0, width=640, height=480):
        self.index = index
        self.width = width
        self.height = height
        self.cap = None

    def open(self):
        cap = cv2.VideoCapture(self.index)
        if not cap.isOpened():
            raise CameraError(f"could not open camera {self.index}")
        cap.set(cv2.CAP_PROP_FRAME_WIDTH, self.width)
        cap.set(cv2.CAP_PROP_FRAME_HEIGHT, self.height)
        self.cap = cap
        return self

    def capture(self):
        if self.cap is None:
            self.open()
        for _ in range(2):  
            self.cap.grab()
        ok, frame = self.cap.read()
        if not ok:
            raise CameraError("camera returned no frame")
        return frame

    def close(self):
        if self.cap is not None:
            self.cap.release()
            self.cap = None

    def __enter__(self):
        return self.open()

    def __exit__(self, *args):
        self.close()


def load_image(path):
    img = cv2.imread(str(path))
    if img is None:
        raise CameraError(f"could not read image {path}")
    return img
