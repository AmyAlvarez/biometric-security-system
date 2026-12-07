from pathlib import Path

from fastapi import FastAPI, Request
from fastapi.responses import FileResponse, RedirectResponse
from fastapi.staticfiles import StaticFiles

from backend.app.routes import admin, auth, logs, pi, users

FRONTEND = Path(__file__).resolve().parents[2] / "frontend"
# Pages that depend on being signed in must be re-checked by the server on every visit.
NO_STORE = {"Cache-Control": "no-store"}

app = FastAPI(title="Biometric Security System API")

# API routes
app.include_router(auth.router)
app.include_router(admin.router)
app.include_router(users.router)
app.include_router(logs.router)
app.include_router(pi.router) # Live camera status and lock controls use their own /pi API routes.


@app.get("/health")
def health():
    return {"status": "ok"}


@app.get("/", include_in_schema=False)
def home():
    return FileResponse(FRONTEND / "index.html")


@app.get("/login/", include_in_schema=False)
def login_page(request: Request):
    if admin.has_session(request):
        return RedirectResponse("/dashboard/", status_code=303, headers=NO_STORE)
    return FileResponse(FRONTEND / "login" / "index.html", headers=NO_STORE)


@app.get("/dashboard/", include_in_schema=False)
def dashboard(request: Request):
    if not admin.has_session(request):
        return RedirectResponse("/login/", status_code=303, headers=NO_STORE)
    return FileResponse(FRONTEND / "dashboard" / "index.html", headers=NO_STORE)


@app.get("/dashboard/logs/", include_in_schema=False)
def access_log_page(request: Request):
    if not admin.has_session(request):
        return RedirectResponse("/login/", status_code=303, headers=NO_STORE)
    return FileResponse(FRONTEND / "dashboard" / "logs.html", headers=NO_STORE)


@app.get("/auth/", include_in_schema=False)
def authentication_page():
    return FileResponse(FRONTEND / "auth" / "index.html")


# Both pages share an HTML file. The browser uses the URL to choose which view to show.
@app.get("/dashboard/pi/", include_in_schema=False)
@app.get("/dashboard/locks/", include_in_schema=False)
def pi_page(request: Request):
    if not admin.has_session(request):
        return RedirectResponse("/login/", status_code=303, headers=NO_STORE)
    return FileResponse(FRONTEND / "dashboard" / "pi.html", headers=NO_STORE)


# Expose shared assets here. Serve each HTML page through its explicit route
for directory in ("assets", "css", "js"):
    app.mount(f"/static/{directory}", StaticFiles(directory=FRONTEND / directory))
