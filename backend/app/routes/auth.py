
"""
Biometric Security System
Authentication API

Development-only authorization endpoint.
Facial recognition integration is not yet implemented.
"""

import os
import secrets

from typing import Literal

from dotenv import load_dotenv
from fastapi import (
    APIRouter,
    Depends,
    Header,
    HTTPException,
    status,
)
from pydantic import BaseModel, Field
from sqlalchemy import text
from sqlalchemy.orm import Session

from backend.app.database.db import get_db

load_dotenv()

router = APIRouter(
    prefix="/authenticate",
    tags=["Authentication"],
)


# Read the Raspberry Pi API key from .env
PI_API_KEY = os.getenv("PI_API_KEY")

if not PI_API_KEY:
    raise RuntimeError(
        "PI_API_KEY is missing from the .env file."
    )


# Verify that the connecting device has the correct key
def verify_pi_api_key(
    x_api_key: str | None = Header(default=None)
):
    if (
        x_api_key is None
        or not secrets.compare_digest(x_api_key, PI_API_KEY)
    ):
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Invalid or missing API key",
        )


class AuthenticationRequest(BaseModel):
    user_id: int = Field(gt=0)
# Permission required to access the protected system.
# The Raspberry Pi cannot change this value.
REQUIRED_PERMISSION_ID = 1


class AuthenticationResponse(BaseModel):
    access_result: Literal["GRANTED", "DENIED"]
    reason: str
    user_id: int


@router.post(
    "",
    response_model=AuthenticationResponse,
    dependencies=[Depends(verify_pi_api_key)],
)
def authenticate(
    request: AuthenticationRequest,
    db: Session = Depends(get_db),
):
    # Find the employee in MySQL
    user = db.execute(
        text("""
            SELECT user_id, is_active
            FROM users
            WHERE user_id = :user_id
        """),
        {"user_id": request.user_id},
    ).mappings().first()

    if user is None:
        access_result = "DENIED"
        reason = "User not found"

    elif not user["is_active"]:
        access_result = "DENIED"
        reason = "User account is inactive"

    else:
        # Check the user's assigned permission
        permission = db.execute(
            text("""
                SELECT 1
                FROM user_permissions
                WHERE user_id = :user_id
                  AND permission_id = :permission_id
                LIMIT 1
            """),
            {
                "user_id": request.user_id,
                "permission_id": REQUIRED_PERMISSION_ID,
            },
        ).first()

        if permission is None:
            access_result = "DENIED"
            reason = "Required permission not assigned"

        else:
            access_result = "GRANTED"
            reason = "User active and permission verified"

    # These checks do not prove facial recognition occurred.
    # We are not writing camera access logs yet.
    return AuthenticationResponse(
        access_result=access_result,
        reason=reason,
        user_id=request.user_id,
    )
