
# Model files

    python3 scripts/download_models.py

- Face detection model: `face_detection_yunet_2023mar.onnx` (YuNet, about 230 KB)
  https://github.com/opencv/opencv_zoo/raw/main/models/face_detection_yunet/face_detection_yunet_2023mar.onnx
  Mirror: https://huggingface.co/opencv/face_detection_yunet/resolve/main/face_detection_yunet_2023mar.onnx
- Face recognition model: `face_recognition_sface_2021dec.onnx` (SFace, about 37 MB)
  https://github.com/opencv/opencv_zoo/raw/main/models/face_recognition_sface/face_recognition_sface_2021dec.onnx
  Mirror: https://huggingface.co/opencv/face_recognition_sface/resolve/main/face_recognition_sface_2021dec.onnx

Both need OpenCV 4.8 or newer (`cv2.FaceDetectorYN` / `cv2.FaceRecognizerSF`).

