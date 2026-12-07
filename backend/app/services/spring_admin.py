"""Server-side calls to Spring Boot's local administrator API."""

import json
import os
from http.client import HTTPConnection, HTTPException as HTTPClientError

from fastapi import HTTPException


def add_employee(employee: dict, admin_user_id: int) -> None:
    # Spring returns 201 after it creates the employee in MySQL.
    _save_employee("POST", "/api/internal/admin/users", 201, employee, admin_user_id)


def edit_employee(user_id: int, employee: dict, admin_user_id: int) -> None:
    # Spring returns 204 after saving the edit. The calling route reads the new details from MySQL.
    _save_employee("PUT", f"/api/internal/admin/users/{user_id}", 204, employee, admin_user_id)


def _save_employee(method: str, path: str, success_status: int, employee: dict, admin_user_id: int) -> None:
    # Java checks both the shared key and the active administrator's internal user ID.
    key = os.getenv("ADMIN_INTEGRATION_KEY", "").strip()
    if not key:
        raise HTTPException(503, "Employee changes are unavailable. The Java integration key is missing.")

    connection = HTTPConnection("127.0.0.1", 8080, timeout=5)
    try:
        connection.request(
            method,
            path,
            body=json.dumps({**employee, "admin_user_id": admin_user_id}).encode(),
            headers={"Content-Type": "application/json", "X-API-Key": key},
        )
        result = connection.getresponse().status
    except (OSError, HTTPClientError) as error:
        raise HTTPException(503, "Couldn't reach Java. Check the employee list before trying again.") from error
    finally:
        connection.close()

    if result == success_status:
        return
    # Translate Spring's status codes into errors the FastAPI dashboard can display.
    if result == 409:
        detail = "That employee ID is already used." if method == "PUT" else (
            "That employee ID or email is already used. Go back to change it."
        )
        raise HTTPException(409, detail)
    if result == 404 and method == "PUT":
        raise HTTPException(404, "Employee not found. Refresh the employee list.")
    if result == 400:
        raise HTTPException(422, "Java rejected the employee details. Check them and try again.")
    if result == 403:
        raise HTTPException(403, "Java could not verify your administrator access.")
    if result == 401:
        raise HTTPException(503, "Java rejected the integration key. Check the server configuration.")
    raise HTTPException(503, "Java couldn't confirm the save. Check the employee list before trying again.")
