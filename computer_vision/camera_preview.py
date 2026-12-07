"""Publish recent webcam frames without delaying the recognition loop."""

import os
import time
from contextlib import suppress
from http.client import HTTPConnection, HTTPException
from pathlib import Path
from queue import Empty, Full, Queue
from threading import Thread

import cv2
from dotenv import dotenv_values


class CameraPreview:
    def __init__(self):
        env_file = Path(__file__).resolve().parents[1] / ".env"
        self.key = os.getenv("PI_API_KEY") or dotenv_values(env_file).get("PI_API_KEY")
        self.port = int(os.getenv("CAMERA_PREVIEW_PORT", "8000"))
        # A one-frame queue keeps a slow preview from building up behind recognition.
        self.frames = Queue(maxsize=1)
        self.next_frame = 0.0
        if self.key:
            Thread(target=self.publish, name="camera-preview", daemon=True).start()

    def submit(self, camera_id, frame):
        now = time.monotonic()
        if not self.key or now < self.next_frame:
            return
        # Throttle preview updates and replace any queued frame with the newest one.
        self.next_frame = now + 0.3
        with suppress(Empty):
            self.frames.get_nowait()
        with suppress(Full):
            self.frames.put_nowait((camera_id, frame))

    def publish(self):
        # Encoding and HTTP requests run on the background thread, outside the camera loop.
        while True:
            camera_id, frame = self.frames.get()
            ok, jpeg = cv2.imencode(".jpg", frame, [cv2.IMWRITE_JPEG_QUALITY, 70])
            if not ok:
                continue
            connection = HTTPConnection("127.0.0.1", self.port, timeout=0.75)
            try:
                connection.request("PUT", f"/pi/camera/{camera_id}/frame", body=jpeg.tobytes(),
                                   headers={"Content-Type": "image/jpeg", "X-API-Key": self.key})
                connection.getresponse().close()
            except (OSError, HTTPException):
                # Recognition still works when the web dashboard is stopped.
                pass
            finally:
                connection.close()
