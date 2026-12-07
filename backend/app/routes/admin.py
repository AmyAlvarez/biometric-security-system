"""Admin login for the dashboard. (Issue: Admin Login for Dashboard)

Uses the same credentials as the Java admin GUI: an active user with the Administrator
permission and a bcrypt password in log_access_credentials (set with --setup-log-password).
"""

import secrets
import threading
import time

import bcrypt
from fastapi import APIRouter, Depends, HTTPException, Request, Response, status
from pydantic import BaseModel, Field
from sqlalchemy import text
from sqlalchemy.orm import Session

from backend.app.database.db import get_db

router = APIRouter(prefix="/admin", tags=["Admin"])

SESSION_COOKIE = "bss_admin"
SESSION_SECONDS = 8 * 60 * 60
MAX_FAILED_LOGINS = 5
LOGIN_LOCKOUT_SECONDS = 5 * 60

# Checked when the employee ID is unknown so a wrong ID takes as long as a wrong password.
_DUMMY_HASH = bcrypt.hashpw(b"not-a-real-password", bcrypt.gensalt(12)).decode()

_lock = threading.Lock()
_sessions = {}   # token -> {"user_id", "employee_id", "name", "expires"}
_failures = {}   # client address -> (consecutive failures, locked until)


class LoginRequest(BaseModel):
    employee_id: str = Field(min_length=1, max_length=30)
    password: str = Field(min_length=1, max_length=200)


def _client(request: Request):
    return request.client.host if request.client else "unknown"


def _check_password(password, password_hash):
    data = password.encode("utf-8")
    if len(data) > 72:  # bcrypt's limit, same rule as the Java side
        return False
    try:
        return bcrypt.checkpw(data, password_hash.encode("utf-8"))
    except ValueError:
        return False


_ADMIN_CHECK = """
    u.is_active = 1
    AND EXISTS (
        SELECT 1
        FROM user_permissions AS up
        JOIN permissions AS p ON p.permission_id = up.permission_id
        WHERE up.user_id = u.user_id
          AND p.permission_name = 'Administrator'
    )
"""


def _find_admin(db, employee_id):
    return db.execute(
        text(f"""
            SELECT u.user_id, u.employee_id, u.first_name, u.last_name, c.password_hash
            FROM users AS u
            JOIN log_access_credentials AS c ON c.user_id = u.user_id
            WHERE u.employee_id = :employee_id AND {_ADMIN_CHECK}
        """),
        {"employee_id": employee_id},
    ).mappings().first()


def _active_admin(db, user_id):
    # The session uses the internal user ID, which stays the same if the employee ID changes.
    return db.execute(
        text(f"""
            SELECT u.employee_id, u.first_name, u.last_name
            FROM users AS u WHERE u.user_id = :user_id AND {_ADMIN_CHECK}
        """),
        {"user_id": user_id},
    ).mappings().first()


def has_session(request: Request):
    """Quick check for page routes: is there an unexpired sign-in cookie? (API routes use require_admin.)"""
    token = request.cookies.get(SESSION_COOKIE)
    with _lock:
        session = _sessions.get(token) if token else None
        return session is not None and session["expires"] > time.time()


def require_admin(request: Request, db: Session = Depends(get_db)):
    """Dependency for every dashboard API route: the signed-in administrator, or 401."""
    token = request.cookies.get(SESSION_COOKIE)
    now = time.time()
    with _lock:
        session = _sessions.get(token) if token else None
        if session and session["expires"] <= now:
            del _sessions[token]
            session = None
    # An admin who was removed or lost the Administrator permission is signed out right away.
    if session is None:
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Sign in as an administrator.")
    admin = _active_admin(db, session["user_id"])
    if admin is None:
        with _lock:
            _sessions.pop(token, None)
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Sign in as an administrator.")
    return {
        # Use the latest name and employee ID so edits also appear in the signed-in profile.
        **session,
        "employee_id": admin["employee_id"],
        "name": f"{admin['first_name']} {admin['last_name']}".strip(),
    }


@router.post("/login")
def login(credentials: LoginRequest, request: Request, response: Response, db: Session = Depends(get_db)):
    client = _client(request)
    now = time.time()
    with _lock:
        failures, locked_until = _failures.get(client, (0, 0.0))
    if locked_until > now:
        minutes = int((locked_until - now) // 60) + 1
        raise HTTPException(
            status_code=status.HTTP_429_TOO_MANY_REQUESTS,
            detail=f"Too many failed sign-ins. Try again in {minutes} minute{'s' if minutes != 1 else ''}.",
        )

    admin = _find_admin(db, credentials.employee_id.strip())
    password_ok = _check_password(credentials.password, admin["password_hash"] if admin else _DUMMY_HASH)
    if admin is None or not password_ok:
        with _lock:
            failures += 1
            _failures[client] = (
                (0, now + LOGIN_LOCKOUT_SECONDS) if failures >= MAX_FAILED_LOGINS else (failures, 0.0)
            )
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Employee ID or password is incorrect, or this employee isn't an administrator.",
        )

    token = secrets.token_urlsafe(32)
    session = {
        "user_id": admin["user_id"],
        "employee_id": admin["employee_id"],
        "name": f"{admin['first_name']} {admin['last_name']}".strip(),
        "expires": now + SESSION_SECONDS,
    }
    with _lock:
        _failures.pop(client, None)
        _sessions[token] = session
    response.set_cookie(
        SESSION_COOKIE, token, max_age=SESSION_SECONDS, httponly=True, samesite="strict", path="/",
    )
    return {"name": session["name"], "employee_id": session["employee_id"]}


@router.post("/logout", status_code=status.HTTP_204_NO_CONTENT)
def logout(request: Request):
    token = request.cookies.get(SESSION_COOKIE)
    with _lock:
        _sessions.pop(token, None)
    response = Response(status_code=status.HTTP_204_NO_CONTENT)
    response.delete_cookie(SESSION_COOKIE, path="/")
    return response


@router.get("/me")
def me(admin=Depends(require_admin)):
    return {"name": admin["name"], "employee_id": admin["employee_id"]}
