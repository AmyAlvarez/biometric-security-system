#!/bin/bash
# Steps to set up the Raspberry Pi. (Issue: Set Up Raspberry Pi Environment)
#
# Target: Raspberry Pi 4, Raspberry Pi OS (64-bit, Debian 13 "trixie"), freshly flashed with
# Raspberry Pi Imager (hostname, user, Wi-Fi and SSH set in Imager's customisation step).
# Campus Wi-Fi that needs a school login (eduroam) can't be set in Imager: use a phone hotspot
# or home Wi-Fi for setup.
#
# Run from the repository root on the Pi:
#     bash scripts/setup_pi.sh            # install + checks
#     bash scripts/setup_pi.sh --upgrade  # also runs a full OS upgrade first (reboot afterwards)
#
# Safe to run more than once.

set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

step() { printf '\n\033[1;36m==> %s\033[0m\n' "$*"; }
ok()   { printf '  \033[32mOK\033[0m   %s\n' "$*"; }
warn() { printf '  \033[33mWARN\033[0m %s\n' "$*"; }

if [[ "$(id -u)" -eq 0 ]]; then
    echo "Run this as your normal user, not with sudo. It calls sudo itself where needed."
    exit 1
fi

# ---------------------------------------------------------------- 1. OS packages
if [[ "${1:-}" == "--upgrade" ]]; then
    step "Full OS upgrade (can take 10-20 minutes over a hotspot)"
    sudo apt update
    sudo apt full-upgrade -y
fi

step "Installing system packages"
sudo apt update
# OpenCV comes from apt rather than pip: the Raspberry Pi OS build (4.10) already includes the
# YuNet face detector and SFace recognizer, and a pip copy in the venv would shadow it.
sudo apt install -y \
    python3-venv python3-pip \
    python3-opencv python3-numpy \
    python3-gpiozero python3-lgpio python3-serial \
    git v4l-utils
# Java toolchain for hardware/lock-controller (Pi4J). Recent Pi4J releases need Java 21+;
# check the installed version with `java -version`.
sudo apt install -y default-jdk maven

# ---------------------------------------------------------------- 2. Python environment
step "Creating the Python virtual environment (.venv)"
# --system-site-packages lets the venv use apt's OpenCV and GPIO libraries.
if [[ ! -d .venv ]]; then
    python3 -m venv --system-site-packages .venv
    ok "created .venv"
else
    ok ".venv already exists"
fi
# shellcheck disable=SC1091
source .venv/bin/activate
python -m pip install --upgrade pip >/dev/null
# Install everything in requirements.txt except OpenCV (provided by apt above).
grep -viE '^[[:space:]]*opencv' requirements.txt > /tmp/requirements-pi.txt
python -m pip install -r /tmp/requirements-pi.txt
ok "Python packages installed"

# ---------------------------------------------------------------- 3. Folders
step "Creating local folders (ignored by git)"
mkdir -p data computer_vision/models
ok "data/ (face data, never committed) and computer_vision/models/ (model files)"

# ---------------------------------------------------------------- 4. Permissions
step "Checking user groups"
missing=()
for g in gpio dialout video; do
    if id -nG "$USER" | tr ' ' '\n' | grep -qx "$g"; then
        ok "in group $g"
    else
        missing+=("$g")
    fi
done
if (( ${#missing[@]} )); then
    sudo usermod -aG "$(IFS=,; echo "${missing[*]}")" "$USER"
    warn "added to: ${missing[*]} - log out and back in (or reboot) before running the system"
fi

# ---------------------------------------------------------------- 5. Checks
step "Checking libraries"
python - <<'PY'
import cv2, gpiozero, serial, numpy
print(f"  OK   OpenCV {cv2.__version__}, numpy {numpy.__version__}")
for name in ("FaceDetectorYN", "FaceRecognizerSF"):
    status = "OK  " if hasattr(cv2, name) else "MISSING"
    print(f"  {status} cv2.{name}")
PY

step "Checking the camera"
if ls /dev/video* >/dev/null 2>&1 && v4l2-ctl --list-devices 2>/dev/null | grep -qiE 'webcam|c92|usb'; then
    ok "USB camera found:"
    v4l2-ctl --list-devices 2>/dev/null | grep -iA1 -E 'webcam|c92|usb' | sed 's/^/       /'
else
    warn "no USB webcam detected - plug it in and re-run, or check v4l2-ctl --list-devices"
fi

step "Checking power and temperature"
if command -v vcgencmd >/dev/null; then
    t="$(vcgencmd get_throttled)"
    if [[ "$t" == "throttled=0x0" ]]; then ok "$t"; else warn "$t (check the 5 V 3 A supply and cooling)"; fi
fi

step "Done"
cat <<'EOF'
  Next:
    source .venv/bin/activate              # each new terminal
    python3 scripts/pi_component_test.py   # bench-test the wiring (hardware/wiring/README.md)
    uvicorn backend.app.main:app --host 127.0.0.1 --port 8000   # run the backend
  Face model downloads: see computer_vision/models/README.md
EOF
