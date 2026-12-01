
"""FastAPI entry point for the Biometric Security System."""

from pathlib import Path

from fastapi import FastAPI
from fastapi.responses import RedirectResponse
from fastapi.staticfiles import StaticFiles

from backend.app.routes import users

app = FastAPI(title="Biometric Security System API")

# Find the frontend folder
PROJECT_ROOT = Path(__file__).resolve().parents[2]
FRONTEND_DIR = PROJECT_ROOT / "frontend"

# Serve HTML, CSS, and JavaScript
app.mount(
    "/frontend",
    StaticFiles(directory=FRONTEND_DIR),
    name="frontend",
)

@app.get("/")
def home():
    return RedirectResponse(url="/frontend/dashboard/index.html")

@app.get("/health")
def health():
    return {"status": "ok"}

# Register API endpoints
app.include_router(users.router)
