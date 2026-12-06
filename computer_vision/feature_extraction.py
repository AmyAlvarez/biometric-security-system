from pathlib import Path
import cv2
import numpy as np

MODELS_DIR = Path(__file__).resolve().parent / "models"
DETECTOR_MODEL = MODELS_DIR / "face_detection_yunet_2023mar.onnx"
RECOGNIZER_MODEL = MODELS_DIR / "face_recognition_sface_2021dec.onnx"

# minimum confidence score and face dimensions for detection
MIN_DETECTION_SCORE = 0.8
MIN_FACE_SIZE = 80

class FaceExtractor:
    def __init__(self, detector_model=DETECTOR_MODEL, recognizer_model=RECOGNIZER_MODEL):
        # make sure both model and files are available before loading them
        for model in (detector_model, recognizer_model):
            if not Path(model).exists():
                raise FileNotFoundError(f"Missing model file: {model} (see models/README.md)")
                # load the YuNet face detector and SFace recognizer
        self.detector = cv2.FaceDetectorYN.create(
            str(detector_model), "", (320, 320), MIN_DETECTION_SCORE
        )
        self.recognizer = cv2.FaceRecognizerSF.create(str(recognizer_model), "")

    def detect_face(self, image):
        # update the detector to match the input image dimensions
        height, width = image.shape[:2]
        self.detector.setInputSize((width, height))
        _, faces = self.detector.detect(image)
        # return none if no faces found
        if faces is None:
            return None
        # select the largest detected face
        face = max(faces, key=lambda f: f[2] * f[3])
        # ignore faces that are too small to process reliably
        if min(face[2], face[3]) < MIN_FACE_SIZE:
            return None
        return face

    def extract(self, image):
        # find a face before attempting feature extraction
        face = self.detect_face(image)
        if face is None:
            return None
            
        # align and crop the face, then generate its feature vector
        aligned = self.recognizer.alignCrop(image, face)
        vector = self.recognizer.feature(aligned).flatten().astype(np.float32)
        
        # normalize the vector so coomparisons are less sensitive to magnitude
        return vector / np.linalg.norm(vector)

