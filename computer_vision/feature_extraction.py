from pathlib import Path
import cv2
import numpy as np

MODELS_DIR = Path(__file__).resolve().parent / "models"
DETECTOR_MODEL = MODELS_DIR / "face_detection_yunet_2023mar.onnx"
RECOGNIZER_MODEL = MODELS_DIR / "face_recognition_sface_2021dec.onnx"

MIN_DETECTION_SCORE = 0.8
MIN_FACE_SIZE = 80

class FaceExtractor:
    def __init__(self, detector_model=DETECTOR_MODEL, recognizer_model=RECOGNIZER_MODEL):
        for model in (detector_model, recognizer_model):
            if not Path(model).exists():
                raise FileNotFoundError(f"Missing model file: {model} (see models/README.md)")
        self.detector = cv2.FaceDetectorYN.create(
            str(detector_model), "", (320, 320), MIN_DETECTION_SCORE
        )
        self.recognizer = cv2.FaceRecognizerSF.create(str(recognizer_model), "")

    def detect_face(self, image):
        height, width = image.shape[:2]
        self.detector.setInputSize((width, height))
        _, faces = self.detector.detect(image)
        if faces is None:
            return None
        face = max(faces, key=lambda f: f[2] * f[3])
        if min(face[2], face[3]) < MIN_FACE_SIZE:
            return None
        return face

    def extract(self, image):
        face = self.detect_face(image)
        if face is None:
            return None
        aligned = self.recognizer.alignCrop(image, face)
        vector = self.recognizer.feature(aligned).flatten().astype(np.float32)
        return vector / np.linalg.norm(vector)

