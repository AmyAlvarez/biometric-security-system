"""User enrollment and management endpoints. (Issues: Enroll New Users, Admin Dashboard)

Employees come from the MySQL users table. Face enrollment and lock access levels come from the
files scripts/enroll.py writes on the Pi (see services/face_registry.py).
"""

import re
from datetime import date
from typing import Annotated, Literal

from fastapi import APIRouter, Depends, HTTPException, Response, status
from fastapi.responses import StreamingResponse
from pydantic import BaseModel, ConfigDict, EmailStr, Field, PositiveInt
from sqlalchemy import bindparam, text
from sqlalchemy.orm import Session

from backend.app.database.db import get_db
from backend.app.routes.admin import require_admin
from backend.app.services import face_enrollment, face_registry, spring_admin

# All employee routes require an administrator, even for the read-only checks
router = APIRouter(dependencies=[Depends(require_admin)])
AccessLevel = Literal["none", "level_1", "level_2", "level_3", "top_secret"]
EmployeeId = Annotated[str, Field(min_length=1, max_length=20, pattern=r"^[A-Za-z0-9_-]+$")]



class DirectoryUser(BaseModel):
    """The browser gets this combined view of the employee, in addition to the employee's local face profile"""
    user_id: int
    # The internal user_id stays fixed, while the employee_id can be changed by an administrator
    employee_id: str
    first_name: str
    last_name: str
    name: str
    email: str
    enrollment_status: Literal["enrolled", "pending_face"]
    enrolled_on: date | None
    # Employee access levels are independent of dashboard roles.
    access_level: AccessLevel
    # For pending users: the command that finishes face enrollment on the Pi.
    enroll_command: str | None


# Both the create and edit requests use the same rules for names and reject unexpected fields, so joined them together
class EmployeeName(BaseModel):
    model_config = ConfigDict(str_strip_whitespace=True, extra="forbid")

    first_name: str = Field(min_length=1, max_length=50)
    last_name: str = Field(min_length=1, max_length=50)


class NewUser(EmployeeName):
    """Creating a record requires email + employee_id."""
    email: EmailStr = Field(max_length=100)
    employee_id: EmployeeId


class EmployeeEdit(EmployeeName):
    """Editing an employee supplies both names. The employee ID can be omitted to keep its current value"""
    employee_id: EmployeeId | None = None


class PermissionChange(BaseModel):
    """This request carries the face profile's lock access level, which is separate from the admin role"""
    model_config = ConfigDict(extra="forbid")
    access_level: AccessLevel


def face_name_for(first_name, last_name, user_id):
    """This is to auto build a filename for the manual enrollment command, that uses the internal ID as a fallback if removing unsupported characters leaves the name empty"""
    """A name scripts/enroll.py accepts (letters, digits, - and _, at most 40)."""
    name = re.sub(r"[^A-Za-z0-9_-]", "", f"{first_name}{last_name}")[:40]
    return name or f"user{user_id}"


def directory_user(row, faces, levels):
    """This formats one employee for the browser. Links the SQL rows of the face profile to a user_id, then uses the profile's filename to get the access level."""
    details = { # So code doesn't repeat
        "user_id": row["user_id"], "employee_id": row["employee_id"], "email": row["email"],
        "first_name": row["first_name"], "last_name": row["last_name"],
        "name": f"{row['first_name']} {row['last_name']}",
    }
    face = faces.get(row["user_id"])
    if face is None:
        # An employee can exist before a face capture. This runs the manual setup command, and shows no access until a face profile is available.
        command = (
            f"python3 scripts/enroll.py "
            f"{face_name_for(row['first_name'], row['last_name'], row['user_id'])} "
            f"--user-id {row['user_id']} --level 0"
        )
        return DirectoryUser(
            **details,
            enrollment_status="pending_face", enrolled_on=None,
            access_level="none", enroll_command=command,
        )
    face_name, enrolled = face
    return DirectoryUser(
        **details,
        enrollment_status="enrolled", enrolled_on=enrolled,
        access_level=face_registry.level_name(levels.get(face_name, 0)), enroll_command=None,
    )


USER_COLUMNS = "user_id, first_name, last_name, email, employee_id"


def active_user(db, employee_id):
    """Finds an active employee by the displayed ID used in the existin /users route"""
    row = db.execute(
        text(f"SELECT {USER_COLUMNS} FROM users WHERE employee_id = :employee_id AND is_active = 1"),
        {"employee_id": employee_id.strip()},
    ).mappings().first()
    if row is None:
        raise HTTPException(status_code=404, detail="Employee not found.")
    return row


@router.get("/users", response_model=list[DirectoryUser])
def list_users(db: Session = Depends(get_db)):
    """Populates the dashboard directory. Reads the face files once, then reuses them for each row"""
    rows = db.execute(
        text(f"SELECT {USER_COLUMNS} FROM users WHERE is_active = 1")
    ).mappings().all()
    faces, levels = face_registry.enrolled_faces(), face_registry.levels()
    users = [directory_user(row, faces, levels) for row in rows]
    return sorted(users, key=lambda user: user.name.casefold())


def validate_new_employee(user, db):
    """Share the duplicate check between form preview and actual save. Deactivated employees keep their rows, so their IDs and emails are still checked for conflicts. """
    taken = db.execute(
        text("SELECT employee_id, email, is_active FROM users WHERE employee_id = :employee_id OR email = :email"),
        {"employee_id": user.employee_id, "email": user.email},
    ).mappings().all()
    if taken:
        # Show the employee ID conflict first, if both the ID and the email are in use by a different employee
        same_id = [row for row in taken if row["employee_id"].casefold() == user.employee_id.casefold()]
        row = (same_id or taken)[0]
        what = "employee ID" if same_id else "email"
        removed = " by a removed user" if not row["is_active"] else ""
        raise HTTPException(status_code=409, detail=f"That {what} is already used{removed}. Go back to change it.")


@router.post("/users/check", status_code=204)
def check_new_employee(user: NewUser, db: Session = Depends(get_db)):
    """The form calls this before moving to the camera step. A 204 code means it can continue with the current details.
    The database stays untouched until it is actually saved."""
    validate_new_employee(user, db)


@router.post("/users", response_model=DirectoryUser, status_code=status.HTTP_201_CREATED)
def enroll_user(user: NewUser, db: Session = Depends(get_db), admin=Depends(require_admin)):
    """Repeats the duplicate check at save time, as someone could have used the ID or email after the form check.
    Spring then creates the employee in the database."""
    validate_new_employee(user, db)
    # The browser gets the employee's internal ID and uses it to start the camera capture sequence separately.
    # Also ends the read transaction so SQL's next snapshot includes the Java insert
    db.rollback()
    spring_admin.add_employee(user.model_dump(), admin["user_id"])
    row = active_user(db, user.employee_id)
    return directory_user(row, face_registry.enrolled_faces(), face_registry.levels())


@router.patch("/employees/{user_id}", response_model=DirectoryUser)
def edit_employee(user_id: PositiveInt, edit: EmployeeEdit, db: Session = Depends(get_db), admin=Depends(require_admin)):
    """First it sends the name and employee ID changes to Spring, and returns the refreshed directory entry.
    Then, it keeps the internal user ID so the existing face profile and log entries still match.
    Finally, it reads the updated in a new transaction after Java has commited the edit.
    """
    db.rollback()
    spring_admin.edit_employee(user_id, edit.model_dump(exclude_none=True), admin["user_id"])
    return employee_details(user_id, db)


def active_employee_by_id(db, user_id):
    """Looks up an active employee through the stable user_id. The newer edit, details, and face enrollment routes
    use this ID even after, or if, the displayed employee ID changes."""
    row = db.execute(
        text(f"SELECT {USER_COLUMNS} FROM users WHERE user_id = :user_id AND is_active = 1"),
        {"user_id": user_id},
    ).mappings().first()
    if row is None:
        raise HTTPException(404, "Employee not found. Refresh the employee list.")
    return row


@router.get("/employees/{user_id}", response_model=DirectoryUser)
def employee_details(user_id: PositiveInt, db: Session = Depends(get_db)):
    """Returns a current directory entry. The enrollment screen calls this before and after 
    a capture to check if the employee already has a face profile."""
    row = active_employee_by_id(db, user_id)
    return directory_user(row, face_registry.enrolled_faces(), face_registry.levels())


@router.post("/employees/{user_id}/face-enrollment")
def start_face_enrollment(user_id: PositiveInt, db: Session = Depends(get_db)):
    """Function to start the capture for an existing active employee whose face still needs enrollment.
    The camera service takes care of pausing recognition and streaming progress."""
    active_employee_by_id(db, user_id)
    if user_id in face_registry.enrolled_faces():
        raise HTTPException(409, "This employee already has a face profile. Refresh the directory.")
    registered_ids = face_registry.registered_user_ids()
    if registered_ids:
        """Older removals could have left face files behind. Now, those profiles
        are retired before capture so a deactivated employee's profile 
        is excluded from duplicate-face checks."""
        inactive = db.execute(
            text("SELECT user_id FROM users WHERE is_active = 0 AND user_id IN :ids")
            .bindparams(bindparam("ids", expanding=True)),
            {"ids": sorted(registered_ids)},
        ).scalars()
        face_registry.retire_faces(set(inactive))
    # Release the database transaction before waiting for the camera. Each line of the
    # response is a JSON update the browser can display as soon as it arrives.
    db.rollback()
    return StreamingResponse(face_enrollment.capture(user_id), media_type="application/x-ndjson",
                             headers={"Cache-Control": "no-store"})


@router.patch("/users/{employee_id:path}", response_model=DirectoryUser)
def change_permission(employee_id: str, change: PermissionChange, db: Session = Depends(get_db)):
    """Changes which locks an enrolled employee can open. Its value is stored by a face
     profile in levels.json, so that a directory entry alone cannot receive a level."""
    row = active_user(db, employee_id)
    faces = face_registry.enrolled_faces()
    if row["user_id"] not in faces:
        raise HTTPException(
            status_code=409,
            detail="Enroll this user's face on the Pi first. Access levels belong to a face profile.",
        )
    # The profile may have been retired since a previous lookup.
    if not face_registry.set_level(faces[row["user_id"]][0], face_registry.level_number(change.access_level)):
        raise HTTPException(409, "The face profile is no longer active. Refresh the employee directory.")
    return directory_user(row, faces, face_registry.levels())


@router.delete("/users/{employee_id:path}", status_code=status.HTTP_204_NO_CONTENT)
def remove_user(employee_id: str, db: Session = Depends(get_db), admin=Depends(require_admin)):
    """Remove the employee from the active directory and revoke their face access."""
    row = active_user(db, employee_id)
    # To keep the signed-in administrator from ever deactivating their own account.
    if row["user_id"] == admin["user_id"]:
        raise HTTPException(status_code=409, detail="You can't remove your own account while signed in with it.")
    # Deactivate instead of deleting so access-log history keeps the name.
    db.execute(text("UPDATE users SET is_active = 0 WHERE user_id = :user_id"), {"user_id": row["user_id"]})
    db.commit()
    # Recognition reads its clearance and face files from disk, so revoke those separately.
    face_registry.retire_faces({row["user_id"]})
    return Response(status_code=status.HTTP_204_NO_CONTENT)
