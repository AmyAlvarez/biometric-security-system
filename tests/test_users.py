"""Dashboard API tests: admin sign-in, the user directory, access levels, and removal.

Uses an in-memory SQLite copy of the tables involved (no MySQL needed) and a temporary
data/ folder in place of the Pi's face files.
"""

import asyncio
import json

import bcrypt
import numpy as np
import pytest
from fastapi.testclient import TestClient
from sqlalchemy import create_engine, text
from sqlalchemy.orm import sessionmaker
from sqlalchemy.pool import StaticPool

from backend.app.database.db import get_db
from backend.app.main import app
from backend.app.routes import admin, pi
from backend.app.services import face_enrollment, face_registry, spring_admin
from computer_vision import camera_handoff

PASSWORD = "correct-horse-battery"

SCHEMA = """
CREATE TABLE users (
    user_id INTEGER PRIMARY KEY AUTOINCREMENT,
    first_name TEXT NOT NULL, last_name TEXT NOT NULL,
    email TEXT NOT NULL UNIQUE, employee_id TEXT NOT NULL UNIQUE,
    is_active INTEGER NOT NULL DEFAULT 1
);
CREATE TABLE permissions (permission_id INTEGER PRIMARY KEY, permission_name TEXT NOT NULL UNIQUE);
CREATE TABLE user_permissions (user_id INTEGER NOT NULL, permission_id INTEGER NOT NULL);
CREATE TABLE log_access_credentials (user_id INTEGER PRIMARY KEY, password_hash TEXT NOT NULL);
"""


@pytest.fixture
def client(tmp_path, monkeypatch):
    engine = create_engine("sqlite://", connect_args={"check_same_thread": False}, poolclass=StaticPool)
    with engine.begin() as connection:
        for statement in SCHEMA.split(";"):
            if statement.strip():
                connection.execute(text(statement))
        connection.execute(text("""
            INSERT INTO users (user_id, first_name, last_name, email, employee_id) VALUES
                (1, 'Amy', 'Alvarez', 'amy@my.fit.edu', '0001'),
                (9, 'Equento', 'Ruch', 'equento@my.fit.edu', '0004'),
                (10, 'Ryan', 'Cofer', 'ryan@my.fit.edu', '0002'),
                (11, 'Tyler', 'Hanks', 'tyler@my.fit.edu', '0006')
        """))
        connection.execute(text("INSERT INTO permissions VALUES (1, 'Administrator'), (2, 'Employee')"))
        connection.execute(text("INSERT INTO user_permissions VALUES (1, 1)"))
        # Spring's BCryptPasswordEncoder writes $2a$ hashes; make sure those verify.
        password_hash = bcrypt.hashpw(PASSWORD.encode(), bcrypt.gensalt(4)).decode().replace("$2b$", "$2a$", 1)
        connection.execute(text("INSERT INTO log_access_credentials VALUES (1, :hash)"), {"hash": password_hash})

    session = sessionmaker(bind=engine)

    def test_db():
        db = session()
        try:
            yield db
        finally:
            db.close()

    app.dependency_overrides[get_db] = test_db

    data = tmp_path / "data"
    (data / "faces").mkdir(parents=True)
    for name in ("Equento", "Ryan"):
        np.save(data / "faces" / f"{name}.npy", np.ones(128, dtype=np.float32))
    (data / "user_ids.json").write_text(json.dumps({"Equento": 9, "Ryan": 10}))
    (data / "levels.json").write_text(json.dumps({"Equento": 1, "Ryan": 0}))
    monkeypatch.setattr(face_registry, "DATA_DIR", data)
    monkeypatch.setattr(admin, "_sessions", {})
    monkeypatch.setattr(admin, "_failures", {})

    yield TestClient(app)
    app.dependency_overrides.clear()


def sign_in(client):
    response = client.post("/admin/login", json={"employee_id": "0001", "password": PASSWORD})
    assert response.status_code == 200
    return response


def levels():
    return json.loads((face_registry.DATA_DIR / "levels.json").read_text())


def test_dashboard_requires_admin(client):
    assert client.get("/users").status_code == 401
    assert client.get("/logs").status_code == 401
    assert client.get("/pi/status").status_code == 401
    assert client.get("/pi/camera/0/frame").status_code == 401
    assert client.put("/pi/cameras/0/locks/17/level", json={"level": 2}).status_code == 401
    assert client.post("/pi/cameras/0/lockout/clear").status_code == 401
    assert client.get("/pi/terminal/status").status_code == 403
    page = client.get("/dashboard/", follow_redirects=False)
    assert page.status_code == 303 and page.headers["location"] == "/login/"
    log_page = client.get("/dashboard/logs/", follow_redirects=False)
    assert log_page.status_code == 303 and log_page.headers["location"] == "/login/"


def test_only_administrators_with_the_right_password_sign_in(client):
    wrong = client.post("/admin/login", json={"employee_id": "0001", "password": "nope"})
    not_admin = client.post("/admin/login", json={"employee_id": "0004", "password": PASSWORD})
    assert wrong.status_code == not_admin.status_code == 401
    assert sign_in(client).json() == {"name": "Amy Alvarez", "employee_id": "0001"}
    assert client.get("/admin/me").json()["name"] == "Amy Alvarez"


def test_employee_details_check_reports_duplicates_without_creating_users(client):
    sign_in(client)
    details = {"first_name": "Test", "last_name": "Employee", "email": "new@my.fit.edu", "employee_id": "0004"}
    duplicate = client.post("/users/check", json=details)
    assert duplicate.status_code == 409 and "employee ID" in duplicate.json()["detail"]
    assert client.post("/users/check", json={**details, "employee_id": "NEW_1"}).status_code == 204
    assert "NEW_1" not in {user["employee_id"] for user in client.get("/users").json()}


def test_pi_status_labels_attempts_for_the_selected_camera(client, monkeypatch):
    sign_in(client)

    def status_from_java(method, path):
        assert (method, path) == ("GET", "pi?admin_user_id=1")
        return {"cameras": [{"id": 0, "recentAttempts": [{"userId": 9, "result": "GRANTED"}]}],
                "availablePins": [], "simulated": True}

    monkeypatch.setattr(pi, "controller", status_from_java)
    response = client.get("/pi/status")
    assert response.status_code == 200
    attempt = response.json()["cameras"][0]["recentAttempts"][0]
    assert attempt["name"] == "Equento Ruch" and attempt["employeeId"] == "0004"


def test_repeated_failed_sign_ins_are_blocked(client):
    for _ in range(admin.MAX_FAILED_LOGINS):
        client.post("/admin/login", json={"employee_id": "0001", "password": "nope"})
    blocked = client.post("/admin/login", json={"employee_id": "0001", "password": PASSWORD})
    assert blocked.status_code == 429


def test_directory_combines_mysql_users_with_face_files(client):
    sign_in(client)
    users = {user["employee_id"]: user for user in client.get("/users").json()}
    assert [user["name"] for user in client.get("/users").json()] == [
        "Amy Alvarez", "Equento Ruch", "Ryan Cofer", "Tyler Hanks",
    ]
    assert users["0004"]["enrollment_status"] == "enrolled"
    assert users["0004"]["access_level"] == "level_1"
    assert users["0002"]["access_level"] == "none"
    assert users["0006"]["enrollment_status"] == "pending_face"
    assert users["0006"]["enroll_command"] == "python3 scripts/enroll.py TylerHanks --user-id 11 --level 0"


def test_changing_a_level_writes_levels_json(client):
    sign_in(client)
    response = client.patch("/users/0004", json={"access_level": "level_3"})
    assert response.status_code == 200 and response.json()["access_level"] == "level_3"
    assert levels() == {"Equento": 3, "Ryan": 0}


def test_pending_users_get_a_level_only_after_face_enrollment(client):
    sign_in(client)
    response = client.patch("/users/0006", json={"access_level": "level_1"})
    assert response.status_code == 409
    assert "Tyler" not in json.dumps(levels())


def test_face_enrollment_streams_for_an_active_pending_employee(client, monkeypatch):
    url = "/employees/11/face-enrollment"
    assert client.post(url).status_code == 401
    sign_in(client)
    assert client.post("/employees/9/face-enrollment").status_code == 409
    assert client.post("/employees/9999/face-enrollment").status_code == 404

    monkeypatch.setenv("LOCAL_PI_SIMULATION", "1")

    async def capture(user_id):
        assert user_id == 11
        yield face_enrollment.event("progress", samples=3, total=5)
        yield face_enrollment.event("complete")

    monkeypatch.setattr(face_enrollment, "capture", capture)
    response = client.post(url)
    assert response.headers["content-type"].startswith("application/x-ndjson")
    assert [json.loads(line) for line in response.text.splitlines()] == [
        {"state": "progress", "samples": 3, "total": 5}, {"state": "complete"},
    ]


def test_failed_enrollment_releases_the_pause_request(tmp_path, monkeypatch):
    monkeypatch.setattr(camera_handoff, "DATA_DIR", tmp_path)
    monkeypatch.setattr(camera_handoff, "ENROLLMENT_REQUEST", tmp_path / "enrollment.lock")

    async def fail_capture(user_id):
        assert camera_handoff.enrollment_requested()
        yield face_enrollment.event("error", message="Test capture failure")

    async def collect():
        return [json.loads(line) async for line in face_enrollment.capture(11)]

    monkeypatch.setattr(face_enrollment, "run_capture", fail_capture)
    assert asyncio.run(collect())[-1]["state"] == "error"
    assert not camera_handoff.enrollment_requested()


def test_new_users_are_saved_by_java_as_pending(client, monkeypatch):
    sign_in(client)
    new = {"first_name": "Gustavo", "last_name": "Chazan", "email": "gus@my.fit.edu", "employee_id": "0003"}

    def save_from_java(employee, admin_user_id):
        assert employee == new
        assert admin_user_id == 1
        db_provider = app.dependency_overrides[get_db]()
        db = next(db_provider)
        try:
            db.execute(text("""
                INSERT INTO users (first_name, last_name, email, employee_id)
                VALUES (:first_name, :last_name, :email, :employee_id)
            """), employee)
            db.commit()
        finally:
            db_provider.close()

    monkeypatch.setattr(spring_admin, "add_employee", save_from_java)
    response = client.post("/users", json=new)
    assert response.status_code == 201
    user = response.json()
    assert user["enrollment_status"] == "pending_face" and user["access_level"] == "none"
    assert user["enroll_command"].startswith("python3 scripts/enroll.py GustavoChazan --user-id ")

    duplicate_id = client.post("/users", json={**new, "email": "other@my.fit.edu"})
    duplicate_email = client.post("/users", json={**new, "employee_id": "0099"})
    assert duplicate_id.status_code == duplicate_email.status_code == 409
    assert "employee ID" in duplicate_id.json()["detail"]
    assert "email" in duplicate_email.json()["detail"]


def test_java_connection_failure_leaves_directory_unchanged(client, monkeypatch):
    sign_in(client)
    monkeypatch.setenv("ADMIN_INTEGRATION_KEY", "test-admin-key")

    def unavailable(*args, **kwargs):
        raise ConnectionRefusedError

    monkeypatch.setattr(spring_admin.HTTPConnection, "request", unavailable)
    employee = {"first_name": "New", "last_name": "Employee", "email": "new@my.fit.edu", "employee_id": "TEST-1"}
    invalid = client.post("/users", json={**employee, "employee_id": "INVALID ID"})
    assert invalid.status_code == 422
    response = client.post("/users", json=employee)
    assert response.status_code == 503
    assert "Couldn't reach Java" in response.json()["detail"]
    assert employee["employee_id"] not in {user["employee_id"] for user in client.get("/users").json()}


def test_employee_edit_uses_internal_id_and_keeps_face_profile(client, monkeypatch):
    edit = {"first_name": "Equento James", "last_name": "Ruch", "employee_id": "EDIT-9"}
    assert client.patch("/employees/9", json=edit).status_code == 401
    sign_in(client)

    def edit_from_java(user_id, details, admin_user_id):
        assert user_id == 9 and admin_user_id == 1
        assert details == edit
        db_provider = app.dependency_overrides[get_db]()
        db = next(db_provider)
        try:
            db.execute(text("""
                UPDATE users SET first_name = :first_name, last_name = :last_name, employee_id = :employee_id
                WHERE user_id = :user_id
            """), {**details, "user_id": user_id})
            db.commit()
        finally:
            db_provider.close()

    monkeypatch.setattr(spring_admin, "edit_employee", edit_from_java)
    response = client.patch("/employees/9", json=edit)
    assert response.status_code == 200
    updated = response.json()
    assert updated["user_id"] == 9 and updated["employee_id"] == "EDIT-9"
    assert updated["first_name"] == "Equento James" and updated["last_name"] == "Ruch"
    assert updated["enrollment_status"] == "enrolled" and updated["access_level"] == "level_1"


def test_removing_a_user_deactivates_them_and_retires_their_face(client):
    sign_in(client)
    assert client.delete("/users/0004").status_code == 204
    assert "0004" not in [user["employee_id"] for user in client.get("/users").json()]
    assert levels()["Equento"] == 0
    assert 9 not in face_registry.enrolled_faces()
    assert 9 not in face_registry.registered_user_ids()
    assert list((face_registry.DATA_DIR / "retired-faces").glob("9-*.npy"))
    reuse = client.post("/users", json={
        "first_name": "E", "last_name": "R", "email": "new@my.fit.edu", "employee_id": "0004",
    })
    assert reuse.status_code == 409 and "removed user" in reuse.json()["detail"]


def test_enrollment_retires_profiles_from_earlier_removals(client, monkeypatch):
    sign_in(client)
    db_provider = app.dependency_overrides[get_db]()
    db = next(db_provider)
    try:
        db.execute(text("UPDATE users SET is_active = 0 WHERE user_id = 9"))
        db.commit()
    finally:
        db_provider.close()

    async def capture(user_id):
        assert user_id == 11
        assert not (face_registry.faces_dir() / "Equento.npy").exists()
        assert 9 not in face_registry.registered_user_ids()
        assert levels()["Equento"] == 0
        assert (face_registry.faces_dir() / "Ryan.npy").is_file()
        yield face_enrollment.event("complete")

    monkeypatch.delenv("LOCAL_PI_SIMULATION", raising=False)
    monkeypatch.setattr(face_enrollment, "capture", capture)
    response = client.post("/employees/11/face-enrollment")
    assert response.status_code == 200
    assert json.loads(response.text)["state"] == "complete"


def test_admins_cannot_remove_themselves(client):
    sign_in(client)
    assert client.delete("/users/0001").status_code == 409
