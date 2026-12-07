"""Dashboard API tests: admin sign-in, the user directory, access levels, and removal.

Uses an in-memory SQLite copy of the tables involved (no MySQL needed) and a temporary
data/ folder in place of the Pi's face files.
"""

import json
import os

os.environ.setdefault("DB_USER", "test")
os.environ.setdefault("DB_PASSWORD", "test")
os.environ.setdefault("PI_API_KEY", "test-key")

import bcrypt  # noqa: E402
import numpy as np  # noqa: E402
import pytest  # noqa: E402
from fastapi.testclient import TestClient  # noqa: E402
from sqlalchemy import create_engine, text  # noqa: E402
from sqlalchemy.orm import sessionmaker  # noqa: E402
from sqlalchemy.pool import StaticPool  # noqa: E402

from backend.app.database.db import get_db  # noqa: E402
from backend.app.main import app  # noqa: E402
from backend.app.routes import admin  # noqa: E402
from backend.app.services import face_registry  # noqa: E402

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
    page = client.get("/dashboard/", follow_redirects=False)
    assert page.status_code == 303 and page.headers["location"] == "/login/"


def test_only_administrators_with_the_right_password_sign_in(client):
    wrong = client.post("/admin/login", json={"employee_id": "0001", "password": "nope"})
    not_admin = client.post("/admin/login", json={"employee_id": "0004", "password": PASSWORD})
    assert wrong.status_code == not_admin.status_code == 401
    assert sign_in(client).json() == {"name": "Amy Alvarez", "employee_id": "0001"}
    assert client.get("/admin/me").json()["name"] == "Amy Alvarez"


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


def test_new_users_are_saved_as_pending(client):
    sign_in(client)
    new = {"first_name": "Gustavo", "last_name": "Chazan", "email": "gus@my.fit.edu", "employee_id": "0003"}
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


def test_removing_a_user_deactivates_them_and_clears_their_level(client):
    sign_in(client)
    assert client.delete("/users/0004").status_code == 204
    assert "0004" not in [user["employee_id"] for user in client.get("/users").json()]
    assert levels()["Equento"] == 0
    reuse = client.post("/users", json={
        "first_name": "E", "last_name": "R", "email": "new@my.fit.edu", "employee_id": "0004",
    })
    assert reuse.status_code == 409 and "removed user" in reuse.json()["detail"]


def test_admins_cannot_remove_themselves(client):
    sign_in(client)
    assert client.delete("/users/0001").status_code == 409
