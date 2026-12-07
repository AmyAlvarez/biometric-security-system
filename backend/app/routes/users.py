"""User enrollment and management endpoints. (Issues: Enroll New Users, Admin Dashboard)

Employees come from the MySQL users table. Face enrollment and lock access levels come from the
files scripts/enroll.py writes on the Pi (see services/face_registry.py).
"""

import re
from datetime import date
from typing import Literal

from fastapi import APIRouter, Depends, HTTPException, Response, status
from pydantic import BaseModel, ConfigDict, EmailStr, Field
from sqlalchemy import text
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from backend.app.database.db import get_db
from backend.app.routes.admin import require_admin
from backend.app.services import face_registry

router = APIRouter(dependencies=[Depends(require_admin)])
AccessLevel = Literal["none", "level_1", "level_2", "level_3", "top_secret"]


class DirectoryUser(BaseModel):
    user_id: int
    employee_id: str
    name: str
    email: str
    enrollment_status: Literal["enrolled", "pending_face"]
    enrolled_on: date | None
    # Employee access levels are independent of dashboard roles.
    access_level: AccessLevel
    # For pending users: the command that finishes face enrollment on the Pi.
    enroll_command: str | None


class NewUser(BaseModel):
    model_config = ConfigDict(str_strip_whitespace=True, extra="forbid")

    first_name: str = Field(min_length=1, max_length=50)
    last_name: str = Field(min_length=1, max_length=50)
    email: EmailStr = Field(max_length=100)
    employee_id: str = Field(min_length=1, max_length=30)


class PermissionChange(BaseModel):
    model_config = ConfigDict(extra="forbid")

    access_level: AccessLevel


def face_name_for(first_name, last_name, user_id):
    """A name scripts/enroll.py accepts (letters, digits, - and _, at most 40)."""
    name = re.sub(r"[^A-Za-z0-9_-]", "", f"{first_name}{last_name}")[:40]
    return name or f"user{user_id}"


def directory_user(row, faces, levels):
    face = faces.get(row["user_id"])
    if face is None:
        command = (
            f"python3 scripts/enroll.py "
            f"{face_name_for(row['first_name'], row['last_name'], row['user_id'])} "
            f"--user-id {row['user_id']} --level 0"
        )
        return DirectoryUser(
            user_id=row["user_id"], employee_id=row["employee_id"],
            name=f"{row['first_name']} {row['last_name']}", email=row["email"],
            enrollment_status="pending_face", enrolled_on=None,
            access_level="none", enroll_command=command,
        )
    face_name, enrolled = face
    return DirectoryUser(
        user_id=row["user_id"], employee_id=row["employee_id"],
        name=f"{row['first_name']} {row['last_name']}", email=row["email"],
        enrollment_status="enrolled", enrolled_on=enrolled,
        access_level=face_registry.level_name(levels.get(face_name, 0)), enroll_command=None,
    )


USER_COLUMNS = "user_id, first_name, last_name, email, employee_id"


def active_user(db, employee_id):
    row = db.execute(
        text(f"SELECT {USER_COLUMNS} FROM users WHERE employee_id = :employee_id AND is_active = 1"),
        {"employee_id": employee_id.strip()},
    ).mappings().first()
    if row is None:
        raise HTTPException(status_code=404, detail="Employee not found.")
    return row


@router.get("/users", response_model=list[DirectoryUser])
def list_users(db: Session = Depends(get_db)):
    rows = db.execute(
        text(f"SELECT {USER_COLUMNS} FROM users WHERE is_active = 1")
    ).mappings().all()
    faces, levels = face_registry.enrolled_faces(), face_registry.levels()
    users = [directory_user(row, faces, levels) for row in rows]
    return sorted(users, key=lambda user: user.name.casefold())


@router.post("/users", response_model=DirectoryUser, status_code=status.HTTP_201_CREATED)
def enroll_user(user: NewUser, db: Session = Depends(get_db)):
    taken = db.execute(
        text("SELECT employee_id, email, is_active FROM users WHERE employee_id = :employee_id OR email = :email"),
        {"employee_id": user.employee_id, "email": user.email},
    ).mappings().all()
    if taken:
        same_id = [row for row in taken if row["employee_id"].casefold() == user.employee_id.casefold()]
        row = (same_id or taken)[0]
        what = "employee ID" if same_id else "email"
        removed = " by a removed user" if not row["is_active"] else ""
        raise HTTPException(status_code=409, detail=f"That {what} is already used{removed}. Go back to change it.")

    try:
        result = db.execute(
            text("""
                INSERT INTO users (first_name, last_name, email, employee_id)
                VALUES (:first_name, :last_name, :email, :employee_id)
            """),
            user.model_dump(),
        )
        db.commit()
    except IntegrityError:
        db.rollback()
        raise HTTPException(status_code=409, detail="That employee ID or email is already used. Go back to change it.")

    row = db.execute(
        text(f"SELECT {USER_COLUMNS} FROM users WHERE user_id = :user_id"),
        {"user_id": result.lastrowid},
    ).mappings().one()
    return directory_user(row, face_registry.enrolled_faces(), face_registry.levels())


@router.patch("/users/{employee_id:path}", response_model=DirectoryUser)
def change_permission(employee_id: str, change: PermissionChange, db: Session = Depends(get_db)):
    row = active_user(db, employee_id)
    faces = face_registry.enrolled_faces()
    if row["user_id"] not in faces:
        raise HTTPException(
            status_code=409,
            detail="Enroll this user's face on the Pi first. Access levels belong to a face profile.",
        )
    face_registry.set_level(faces[row["user_id"]][0], face_registry.level_number(change.access_level))
    return directory_user(row, faces, face_registry.levels())


@router.delete("/users/{employee_id:path}", status_code=status.HTTP_204_NO_CONTENT)
def remove_user(employee_id: str, db: Session = Depends(get_db), admin=Depends(require_admin)):
    row = active_user(db, employee_id)
    if row["user_id"] == admin["user_id"]:
        raise HTTPException(status_code=409, detail="You can't remove your own account while signed in with it.")
    # Deactivate instead of deleting so access-log history keeps the name.
    db.execute(text("UPDATE users SET is_active = 0 WHERE user_id = :user_id"), {"user_id": row["user_id"]})
    db.commit()
    face = face_registry.enrolled_faces().get(row["user_id"])
    if face is not None:
        face_registry.clear_level(face[0])
    return Response(status_code=status.HTTP_204_NO_CONTENT)
