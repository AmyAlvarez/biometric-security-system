import argparse
import sys
import urllib.request
from pathlib import Path

MODELS_DIR = Path(__file__).resolve().parents[1] / "computer_vision" / "models"
MODELS = {
    "face_detection_yunet_2023mar.onnx": (
        100_000,  # smallest believable size in bytes (a failed download is usually a tiny HTML/JSON page)
        ["https://github.com/opencv/opencv_zoo/raw/main/models/face_detection_yunet/face_detection_yunet_2023mar.onnx",
         "https://huggingface.co/opencv/face_detection_yunet/resolve/main/face_detection_yunet_2023mar.onnx"],
    ),
    "face_recognition_sface_2021dec.onnx": (
        30_000_000,
        ["https://github.com/opencv/opencv_zoo/raw/main/models/face_recognition_sface/face_recognition_sface_2021dec.onnx",
         "https://huggingface.co/opencv/face_recognition_sface/resolve/main/face_recognition_sface_2021dec.onnx"],
    ),
}


def fetch(url, dest, min_size):
    tmp = dest.with_suffix(".part")
    request = urllib.request.Request(url, headers={"User-Agent": "biometric-model-download"})
    with urllib.request.urlopen(request, timeout=60) as response, open(tmp, "wb") as out:
        while chunk := response.read(1 << 16):
            out.write(chunk)
    size = tmp.stat().st_size
    if size < min_size:
        tmp.unlink()
        raise ValueError(f"only {size} bytes, expected at least {min_size}")
    tmp.replace(dest)


def loads(path):
    try:
        import cv2
    except ImportError:
        return True  # can't check without OpenCV; the size check already passed
    try:
        if "yunet" in path.name:
            cv2.FaceDetectorYN.create(str(path), "", (320, 320))
        else:
            cv2.FaceRecognizerSF.create(str(path), "")
        return True
    except cv2.error as e:
        print(f"  OpenCV could not load {path.name}: {e}")
        return False


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--force", action="store_true", help="download again even if the file exists")
    args = ap.parse_args()
    MODELS_DIR.mkdir(parents=True, exist_ok=True)
    failed = []
    for name, (min_size, urls) in MODELS.items():
        dest = MODELS_DIR / name
        if dest.exists() and dest.stat().st_size >= min_size and not args.force:
            print(f"{name}: already here")
        else:
            for url in urls:
                print(f"{name}: downloading from {url.split('/')[2]}...")
                try:
                    fetch(url, dest, min_size)
                    break
                except Exception as e:
                    print(f"  failed: {e}")
        if dest.exists() and dest.stat().st_size >= min_size and loads(dest):
            print(f"  OK ({dest.stat().st_size / 1e6:.1f} MB)")
        else:
            failed.append(name)
    if failed:
        sys.exit("Could not get: " + ", ".join(failed) + ". See computer_vision/models/README.md to download by hand.")
    print("Models ready in " + str(MODELS_DIR))


if __name__ == "__main__":
    main()
