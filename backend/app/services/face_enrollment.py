"""Stream progress from the existing webcam enrollment command."""

import asyncio
import json
import re
import sys
from contextlib import ExitStack, aclosing, suppress
from pathlib import Path

from anyio import CancelScope

from computer_vision.camera_handoff import (
    LOCK_BUSY_ERRORS,
    camera_lock_path,
    lock_is_held,
    request_enrollment,
)

PROJECT_DIR = Path(__file__).resolve().parents[3]
SAMPLES = 5
ENROLLMENT_TIMEOUT = 45
HANDOFF_TIMEOUT = 8
_capture_lock = asyncio.Lock()


def event(state, **details):
    # The browser parses each complete JSON line as one progress update.
    return json.dumps({"state": state, **details}) + "\n"


async def capture(user_id):
    # Reject a second capture in this server process. The file lock coordinates other processes.
    if _capture_lock.locked():
        yield event("error", message="Another face enrollment is running. Wait for it to finish.")
        return

    async with _capture_lock, aclosing(capture_with_handoff(user_id)) as events:
        async for update in events:
            yield update


async def capture_with_handoff(user_id):
    # Hold the enrollment request until capture finishes or the stream is closed.
    with ExitStack() as ownership:
        try:
            ownership.enter_context(request_enrollment())
        except OSError as error:
            if error.errno in LOCK_BUSY_ERRORS:
                yield event("error", message="The camera is being scheduled for enrollment. Wait a moment and retry.")
            else:
                yield event("error", message="Couldn't request the camera for enrollment.")
            return

        clock = asyncio.get_running_loop().time
        deadline = clock() + HANDOFF_TIMEOUT
        # Recognition sees the request and releases its separate lock on camera 0.
        path = camera_lock_path()
        if lock_is_held(path):
            yield event("progress", samples=0, total=SAMPLES, message="Waiting for recognition to release the camera…")
        while lock_is_held(path):
            if clock() >= deadline:
                yield event("error", message="The camera is still busy. Check the recognition terminal and retry.")
                return
            await asyncio.sleep(0.1)

        yield event("progress", samples=0, total=SAMPLES, message="Opening the device camera…")
        async with aclosing(run_capture(user_id)) as events:
            async for update in events:
                yield update


async def run_capture(user_id):
    # Use the server's Python environment. Unbuffered output lets progress reach the browser
    # as samples are collected, and new faces start at level 0 until an admin grants access.
    try:
        process = await asyncio.create_subprocess_exec(
            sys.executable, "-u", str(PROJECT_DIR / "scripts" / "enroll.py"), f"user{user_id}",
            "--user-id", str(user_id), "--level", "0", "--samples", str(SAMPLES),
            cwd=PROJECT_DIR, stdout=asyncio.subprocess.PIPE, stderr=asyncio.subprocess.STDOUT,
        )
    except OSError:
        yield event("error", message="Couldn't start face enrollment on the camera device.")
        return

    error_message = "Face capture did not complete. Check the camera and try again."
    clock = asyncio.get_running_loop().time
    deadline = clock() + ENROLLMENT_TIMEOUT
    completed = False
    try:
        # Use one deadline for the entire capture, including the wait for the script to exit.
        while line := await asyncio.wait_for(process.stdout.readline(), deadline - clock()):
            message = line.decode(errors="replace").strip()
            if sample := re.fullmatch(r"sample (\d+)/\d+", message):
                yield event("progress", samples=int(sample[1]), total=SAMPLES)
            elif message.endswith("starting over"):
                yield event("progress", samples=0, total=SAMPLES, message="Keep the same person in view.")
            elif message.startswith("Camera is busy") or message.startswith("Could not open camera"):
                error_message = message
            elif "this face is already enrolled" in message:
                error_message = "This face matches an existing profile. Check who is enrolled in the directory."
            elif "already enrolled" in message:
                error_message = "This employee already has a face profile. Refresh the directory."
            elif "usable samples" in message:
                error_message = "Capture timed out before five usable samples. Face the camera alone and retry."

        completed = await asyncio.wait_for(process.wait(), deadline - clock()) == 0
    except TimeoutError:
        error_message = "Enrollment timed out. Refresh the employee record before retrying."
    finally:
        # If the browser disconnects or capture times out, stop the script before handing back the camera.
        if process.returncode is None:
            with suppress(ProcessLookupError):
                process.kill()
            with CancelScope(shield=True):
                await process.wait()

    yield event("complete") if completed else event("error", message=error_message)
