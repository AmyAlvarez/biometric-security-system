"""Check prerequisites for running the Pi application stack on a laptop."""

import argparse
import importlib.util
import os
import re
import shutil
import socket
import subprocess
import sys
from pathlib import Path


PROJECT_DIR = Path(__file__).resolve().parents[1]


def load_local_env():
    try:
        from dotenv import load_dotenv
    except ImportError:
        sys.exit("python-dotenv is missing. Activate your virtual environment and run make deps.")

    # Keep the launchers' precedence: values in the project .env override inherited values.
    load_dotenv(PROJECT_DIR / ".env", override=True)


def check_tools():
    for command in ("java", "javac", "mvn"):
        if shutil.which(command) is None:
            sys.exit(f"{command} is missing. Install or select a JDK (21 or newer) and Maven.")
    javac = subprocess.run(["javac", "-version"], capture_output=True, text=True)
    version = re.search(r"\bjavac (\d+)", javac.stdout + javac.stderr)
    if javac.returncode or version is None or int(version.group(1)) < 21:
        sys.exit("Select a Java Development Kit (JDK) version 21 or newer.")

    modules = ("cv2", "numpy", "uvicorn", "fastapi", "sqlalchemy", "pymysql", "dotenv", "bcrypt", "email_validator")
    missing = [name for name in modules if importlib.util.find_spec(name) is None]
    if missing:
        sys.exit(f"Missing Python modules: {', '.join(missing)}. Activate your virtual environment and run make deps.")


def check_database():
    from sqlalchemy.exc import SQLAlchemyError

    missing = [name for name in ("PI_API_KEY", "ADMIN_INTEGRATION_KEY") if not os.getenv(name, "").strip()]
    if missing:
        sys.exit(f"Set {', '.join(missing)} in the local .env file before starting the simulation.")

    try:
        from backend.app.database.db import engine
    except (RuntimeError, ValueError) as error:
        sys.exit(f"Check the local database settings in .env: {error}")

    if engine.url.host not in ("127.0.0.1", "localhost", "::1"):
        sys.exit("The laptop simulation uses a local MySQL database. Set DB_HOST to localhost or a loopback address.")
    try:
        with engine.connect() as connection:
            tables = set(connection.exec_driver_sql("SHOW TABLES").scalars())
    except SQLAlchemyError:
        sys.exit("Couldn't connect to local MySQL. Check that it is running and verify the DB settings in .env.")

    missing_tables = {"users", "user_permissions", "permissions", "log_access_credentials", "access_logs"} - tables
    if missing_tables:
        sys.exit(f"The local database is missing tables: {', '.join(sorted(missing_tables))}. Load db/schema.sql.")


def check_models():
    try:
        import cv2
    except ImportError as error:
        sys.exit(f"Couldn't import OpenCV from the active Python environment: {error}")

    from computer_vision.feature_extraction import FaceExtractor

    try:
        FaceExtractor()
    except FileNotFoundError as error:
        sys.exit(f"{error}\nRun make models in the project folder to download the face models.")
    except (AttributeError, cv2.error) as error:
        sys.exit(f"Couldn't load the face models. Check your OpenCV installation and the model files.\n{error}")


def check_local_setup(ports=()):
    for port in ports:
        with socket.socket() as probe:
            probe.settimeout(1)
            if probe.connect_ex(("127.0.0.1", port)) == 0:
                sys.exit(f"Port {port} is already in use. Stop the previous launcher before running make run-pi-sim.")

    check_tools()
    check_database()
    check_models()
    print("Local setup checks passed: Python, Java, Maven, MySQL, and face models. Webcam access is checked at launch.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--ports", type=int, nargs="*", default=(), help="check that these local ports are free")
    args = parser.parse_args()
    load_local_env()
    check_local_setup(args.ports)


if __name__ == "__main__":
    main()
