
"""
Biometric Security System
Access Logs API
"""

from typing import Literal

from fastapi import APIRouter, Depends, HTTPException
from pydantic import BaseModel, Field
from sqlalchemy import text
from sqlalchemy.orm import Session

from backend.app.database.db import get_db
from backend.app.routes.admin import require_admin

# Access history is for administrators only.
router = APIRouter(prefix="/logs", tags=["Access Logs"], dependencies=[Depends(require_admin)])


# Information required to create a log
class AccessLogCreate(BaseModel):
    user_id: int | None = None
    access_result: Literal["GRANTED", "DENIED", "ERROR"]
    reason: str | None = Field(default=None, max_length=255)


# Retrieve the most recent authentication attempts
@router.get("")
def get_access_logs(db: Session = Depends(get_db)):

    query = text("""
        SELECT
            al.log_id,
            al.user_id,
            u.first_name,
            u.last_name,
            u.employee_id,
            al.access_result,
            al.reason,
            al.attempted_at
        FROM access_logs AS al
        LEFT JOIN users AS u
            ON al.user_id = u.user_id
        ORDER BY al.attempted_at DESC, al.log_id DESC
        LIMIT 100
    """)

    result = db.execute(query)
    logs = []

    for row in result.mappings():
        record = dict(row)

        if record["user_id"] is None:
            record["name"] = "Unknown User"
        elif record["first_name"] is not None:
            record["name"] = (
                f"{record['first_name']} {record['last_name']}"
            )
        else:
            record["name"] = "Deleted User"

        if record["attempted_at"] is not None:
            record["attempted_at"] = (
                record["attempted_at"].isoformat()
            )

        logs.append(record)

    return logs


# Record a simulated authentication attempt
@router.post("", status_code=201)
def create_access_log(
    log: AccessLogCreate,
    db: Session = Depends(get_db)
):
    # Check that the provided user exists
    if log.user_id is not None:
        user = db.execute(
            text("""
                SELECT user_id
                FROM users
                WHERE user_id = :user_id
            """),
            {"user_id": log.user_id}
        ).first()

        if user is None:
            raise HTTPException(
                status_code=404,
                detail="User not found"
            )

    try:
        result = db.execute(
            text("""
                INSERT INTO access_logs
                    (user_id, access_result, reason)
                VALUES
                    (:user_id, :access_result, :reason)
            """),
            {
                "user_id": log.user_id,
                "access_result": log.access_result,
                "reason": log.reason
            }
        )

        db.commit()

        return {
            "message": "Access log recorded successfully",
            "log_id": result.lastrowid
        }

    except Exception:
        db.rollback()
        raise
