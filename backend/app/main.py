
"""
FastAPI entry point
Biometric Security System
"""

from pathlib import Path

from fastapi import FastAPI
from fastapi.responses import RedirectResponse
from fastapi.staticfiles import StaticFiles

from backend.app.routes import users, logs, auth

app = FastAPI(
    title="Biometric Security System API"
)

# Project directories
PROJECT_ROOT = Path(__file__).resolve().parents[2]
FRONTEND_DIR = PROJECT_ROOT / "frontend"

# Serve frontend website files
app.mount(
    "/frontend",
    StaticFiles(directory=FRONTEND_DIR),
    name="frontend"
)


@app.get("/")
def home():
    return RedirectResponse(
        url="/frontend/dashboard/index.html"
    )


@app.get("/health")
def health():
    return {"status": "ok"}


# API routes
app.include_router(users.router)
app.include_router(logs.router)
app.include_router(auth.router)