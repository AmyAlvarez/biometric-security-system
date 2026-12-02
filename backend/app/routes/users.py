
"""API endpoints for managing authorized users."""

from fastapi import APIRouter, Depends, HTTPException
from pydantic import BaseModel, EmailStr, Field
from sqlalchemy import text
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from backend.app.database.db import get_db

router = APIRouter(prefix="/users", tags=["Users"])


# Data required when registering a new employee
class UserCreate(BaseModel):
    first_name: str = Field(min_length=1, max_length=50)
    last_name: str = Field(min_length=1, max_length=50)
    email: EmailStr
    employee_id: str = Field(min_length=1, max_length=30)
    permission_id: int


# Retrieve all users and their permissions
@router.get("")
def get_users(db: Session = Depends(get_db)):

    query = text("""
        SELECT
            u.user_id,
            u.first_name,
            u.last_name,
            u.email,
            u.employee_id,
            u.is_active,
            p.permission_name
        FROM users AS u
        LEFT JOIN user_permissions AS up
            ON u.user_id = up.user_id
        LEFT JOIN permissions AS p
            ON up.permission_id = p.permission_id
        ORDER BY u.user_id
    """)

    result = db.execute(query)
    return [dict(row) for row in result.mappings()]


# Register a new employee
@router.post("", status_code=201)
def create_user(user: UserCreate, db: Session = Depends(get_db)):

    first_name = user.first_name.strip()
    last_name = user.last_name.strip()
    employee_id = user.employee_id.strip()

    if not first_name or not last_name or not employee_id:
        raise HTTPException(
            status_code=422,
            detail="Name and employee ID cannot be blank"
        )

    # Check whether the requested permission exists
    permission = db.execute(
        text("""
            SELECT permission_id
            FROM permissions
            WHERE permission_id = :permission_id
        """),
        {"permission_id": user.permission_id}
    ).first()

    if permission is None:
        raise HTTPException(
            status_code=400,
            detail="Invalid access permission"
        )

    try:
        # Insert the employee
        result = db.execute(
            text("""
                INSERT INTO users
                    (first_name, last_name, email, employee_id, is_active)
                VALUES
                    (:first_name, :last_name, :email, :employee_id, TRUE)
            """),
            {
                "first_name": first_name,
                "last_name": last_name,
                "email": str(user.email),
                "employee_id": employee_id
            }
        )

        new_user_id = result.lastrowid

        # Assign the selected access permission
        db.execute(
            text("""
                INSERT INTO user_permissions
                    (user_id, permission_id)
                VALUES
                    (:user_id, :permission_id)
            """),
            {
                "user_id": new_user_id,
                "permission_id": user.permission_id
            }
        )

        # Save both changes together
        db.commit()

        return {
            "message": "Employee registered successfully",
            "user_id": new_user_id,
            "employee_id": employee_id
        }

    except IntegrityError:
        db.rollback()

        raise HTTPException(
            status_code=409,
            detail="Employee ID or email already exists"
        )

    except Exception:
        db.rollback()
        raise
