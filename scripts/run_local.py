"""Build and launch the local application stack without a platform-specific shell."""

import argparse
import os
import shutil
import signal
import subprocess
import sys
import time
from pathlib import Path

from scripts.check_local_setup import PROJECT_DIR, check_local_setup, load_local_env


SPRING_DIR = Path("java-web") / "biometric-web"
SPRING_JAR = SPRING_DIR / "target" / "biometric-web-0.0.1-SNAPSHOT.jar"
SHUTDOWN_TIMEOUT = 5


def wait_for_shutdown(processes):
    deadline = time.monotonic() + SHUTDOWN_TIMEOUT
    for process in processes:
        try:
            process.wait(timeout=max(0, deadline - time.monotonic()))
        except subprocess.TimeoutExpired:
            continue


def run_services(java, args):
    simulate = args.mode == "run-pi-sim"
    env = os.environ.copy()
    spring_env = env.copy()
    if simulate:
        env.update(LOCK_SIMULATE="1", LOCAL_PI_SIMULATION="1")
        spring_env.update(env, SERVER_ADDRESS="127.0.0.1", SERVER_PORT="8080", BACKEND_API_URL="")

    services = [
        ("Spring Boot", [java, "-jar", str(SPRING_JAR)], spring_env),
        ("FastAPI", [sys.executable, "-m", "uvicorn", "backend.app.main:app",
                     "--host", args.host, "--port", str(args.port)], env),
    ]
    if simulate:
        recognition_env = dict(env, CAMERA_PREVIEW_PORT=str(args.port), SIM_DEFAULT_LOCK=args.sim_default_lock)
        services.append(("Recognition", [sys.executable, "-u", "main.py"], recognition_env))

    processes = {}
    try:
        for name, command, service_env in services:
            print(f"Starting {name}...", flush=True)
            processes[name] = subprocess.Popen(command, cwd=PROJECT_DIR, env=service_env)

        while True:
            for name, process in processes.items():
                status = process.poll()
                if status is not None:
                    print(f"{name} exited with status {status}. Stopping the remaining services.", flush=True)
                    return status if status >= 0 else 128 - status
            time.sleep(0.25)
    except KeyboardInterrupt:
        # Console children also receive Ctrl+C. Let them close the camera and servers first.
        wait_for_shutdown(processes.values())
        return 130
    finally:
        for process in processes.values():
            process.terminate()
        wait_for_shutdown(processes.values())
        for process in processes.values():
            if process.poll() is None:
                process.kill()
                process.wait()


def stop_on_sigterm(signum, frame):
    raise SystemExit(128 + signum)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("mode", choices=("run-all", "run-pi-sim"))
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--port", type=int, default=8000)
    parser.add_argument("--sim-default-lock", default="1")
    args = parser.parse_args()
    signal.signal(signal.SIGTERM, stop_on_sigterm)

    load_local_env()
    if args.mode == "run-pi-sim":
        check_local_setup((args.port, 8080, 5050))

    # shutil.which uses PATHEXT on Windows, where Maven is usually installed as mvn.cmd.
    maven = shutil.which("mvn")
    java = shutil.which("java")
    if not maven or not java:
        sys.exit("Java and Maven must be on PATH. Install or select a JDK (21 or newer) and Maven.")

    try:
        build = subprocess.run(
            [maven, "-f", str(SPRING_DIR / "pom.xml"), "-DskipTests", "package"],
            cwd=PROJECT_DIR,
        )
        if build.returncode:
            return build.returncode
        return run_services(java, args)
    except KeyboardInterrupt:
        return 130
    except OSError as error:
        sys.exit(f"Could not launch the local stack: {error}")


if __name__ == "__main__":
    sys.exit(main())
