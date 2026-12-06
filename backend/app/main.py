from pathlib import Path

from fastapi import FastAPI
from fastapi.responses import FileResponse
from fastapi.staticfiles import StaticFiles

from backend.app.routes import auth

FRONTEND = Path(__file__).resolve().parents[2] / "frontend"

app = FastAPI(title="Biometric Security System API")

# API routes
app.include_router(auth.router)


@app.get("/health")
def health():
    return {"status": "ok"}


@app.get("/", include_in_schema=False)
def home():
    return FileResponse(FRONTEND / "index.html")


@app.get("/auth/", include_in_schema=False)
def authentication_page():
    return FileResponse(FRONTEND / "auth" / "index.html")


# Expose shared assets here. Serve each HTML page through its explicit route
for directory in ("assets", "css"):
    app.mount(f"/static/{directory}", StaticFiles(directory=FRONTEND / directory))
