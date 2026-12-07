"""Administrator views for the live camera controller and its locks."""

import json
import os
import time
from http.client import HTTPConnection, HTTPException as HTTPClientError
from threading import Lock
from urllib.parse import urlencode

from fastapi import APIRouter, Depends, HTTPException, Request, Response
from pydantic import BaseModel, Field, NonNegativeInt
from sqlalchemy import bindparam, text
from sqlalchemy.orm import Session

from backend.app.database.db import get_db
from backend.app.routes.admin import require_admin
from backend.app.routes.auth import verify_pi_api_key
from computer_vision.camera_handoff import enrollment_requested

router = APIRouter(prefix="/pi")
# Keep only the latest frame for each camera in memory. Old frames expire quickly.
MAX_FRAME_BYTES = 350_000
FRAME_TTL = 4
_frames: dict[int, tuple[float, bytes]] = {}
_frame_lock = Lock()


class NewLock(BaseModel):
    camera_id: NonNegativeInt
    pin: int = Field(ge=0, le=27)
    level: int = Field(ge=1, le=4)


class LockLevel(BaseModel):
    level: int = Field(ge=1, le=4)


def controller(method, endpoint, *, payload=None):
    # FastAPI checks the browser session and uses a separate server-side key to call Java.
    key = os.getenv("ADMIN_INTEGRATION_KEY", "").strip()
    if not key:
        raise HTTPException(503, "The Java integration key is missing.")
    connection = HTTPConnection("127.0.0.1", 8080, timeout=4)
    try:
        connection.request(method, f"/api/internal/admin/{endpoint}",
                           body=json.dumps(payload) if payload is not None else None,
                           headers={"Content-Type": "application/json", "X-API-Key": key})
        response = connection.getresponse()
        if response.status == 200:
            return json.loads(response.read())
        if response.status in (201, 204):
            return None
        if response.status == 400:
            raise HTTPException(422, "Choose a supported GPIO pin and a level from 1 to 4.")
        if response.status == 409:
            raise HTTPException(409, "The camera is offline or that GPIO pin is already assigned.")
        if response.status == 404:
            raise HTTPException(404, "The camera or controller endpoint was not found. Restart the updated Java service.")
        if response.status == 403:
            raise HTTPException(403, "Java could not verify your administrator access.")
        raise HTTPException(503, "Java could not handle the request. Check the controller and its integration key.")
    except (OSError, HTTPClientError, ValueError) as error:
        raise HTTPException(503, "Couldn't reach the Java controller.") from error
    finally:
        connection.close()


@router.get("/status")
def status(response: Response, db: Session = Depends(get_db), admin=Depends(require_admin)):
    result = controller("GET", f"pi?{urlencode({'admin_user_id': admin['user_id']})}")
    # Java reports recent attempts by internal user ID. Look up their display names in MySQL.
    attempts = [attempt for camera in result["cameras"] for attempt in camera["recentAttempts"]]
    user_ids = {attempt["userId"] for attempt in attempts if attempt["userId"]}
    employees = {}
    if user_ids:
        employees = {row["user_id"]: row for row in db.execute(
            text("SELECT user_id, first_name, last_name, employee_id FROM users WHERE user_id IN :ids")
            .bindparams(bindparam("ids", expanding=True)), {"ids": sorted(user_ids)},
        ).mappings()}
    for attempt in attempts:
        employee = employees.get(attempt["userId"])
        attempt["name"] = (f"{employee['first_name']} {employee['last_name']}" if employee
                           else "Unknown face" if not attempt["userId"] else "Employee unavailable")
        attempt["employeeId"] = employee["employee_id"] if employee else None
    response.headers["Cache-Control"] = "no-store"
    result["enrolling"] = enrollment_requested()
    return result


@router.post("/locks", status_code=201)
def add_lock(lock: NewLock, admin=Depends(require_admin)):
    controller("POST", "locks", payload={**lock.model_dump(), "admin_user_id": admin["user_id"]})
    return {"message": "Lock added."}


@router.put("/cameras/{camera_id}/locks/{pin}/level", status_code=204)
def change_lock_level(camera_id: NonNegativeInt, pin: NonNegativeInt, change: LockLevel,
                      admin=Depends(require_admin)):
    controller("PUT", f"cameras/{camera_id}/locks/{pin}/level",
               payload={"level": change.level, "admin_user_id": admin["user_id"]})


@router.post("/cameras/{camera_id}/lockout/clear", status_code=204)
def clear_lockout(camera_id: NonNegativeInt, admin=Depends(require_admin)):
    controller("POST", f"cameras/{camera_id}/lockout/clear", payload={"admin_user_id": admin["user_id"]})


def require_local_terminal(request: Request):
    if (request.client is None or request.client.host not in ("127.0.0.1", "::1")
            or request.url.hostname not in ("127.0.0.1", "localhost", "::1")):
        raise HTTPException(403, "Live access status is available on this device.")


@router.get("/terminal/status", dependencies=[Depends(require_local_terminal)])
def terminal_status(response: Response):
    result = controller("GET", "terminal")
    result["enrolling"] = enrollment_requested()
    response.headers.update({"Cache-Control": "no-store", "Cross-Origin-Resource-Policy": "same-origin"})
    return result


@router.get("/terminal/camera/{camera_id}/frame", dependencies=[Depends(require_local_terminal)])
def terminal_frame(camera_id: NonNegativeInt):
    # Reuse the frame lookup after applying this route's local-device check.
    response = camera_frame(camera_id)
    response.headers["Cross-Origin-Resource-Policy"] = "same-origin"
    return response


@router.put("/camera/{camera_id}/frame", status_code=204, dependencies=[Depends(verify_pi_api_key)])
async def publish_frame(camera_id: NonNegativeInt, request: Request):
    if request.client is None or request.client.host not in ("127.0.0.1", "::1"):
        raise HTTPException(403, "The camera preview publisher must be on this device.")
    if request.headers.get("content-type") != "image/jpeg":
        raise HTTPException(415, "Expected a JPEG frame.")
    # Limit the request as it arrives so a large upload cannot fill the frame buffer.
    frame = bytearray()
    async for chunk in request.stream():
        if len(frame) + len(chunk) > MAX_FRAME_BYTES:
            raise HTTPException(413, "Camera frame too large.")
        frame.extend(chunk)
    if not frame.startswith(b"\xff\xd8") or not frame.endswith(b"\xff\xd9"):
        raise HTTPException(422, "Invalid JPEG frame.")
    now = time.monotonic()
    with _frame_lock:
        for stale_id in [key for key, (when, _) in _frames.items() if now - when > FRAME_TTL]:
            _frames.pop(stale_id)
        _frames[camera_id] = (now, bytes(frame))


@router.get("/camera/{camera_id}/frame", dependencies=[Depends(require_admin)])
def camera_frame(camera_id: NonNegativeInt):
    headers = {"Cache-Control": "no-store"}
    # Hide the preview during enrollment and discard the last recognition frame.
    if enrollment_requested():
        with _frame_lock:
            _frames.pop(camera_id, None)
        return Response(status_code=409, headers=headers)
    with _frame_lock:
        frame = _frames.get(camera_id)
    if frame is None or time.monotonic() - frame[0] > FRAME_TTL:
        return Response(status_code=404, headers=headers)
    return Response(frame[1], media_type="image/jpeg", headers=headers)
