const frame = document.getElementById("terminal-frame");
const cameraStatus = document.getElementById("terminal-camera-status");
const decision = document.getElementById("terminal-result");
const attempts = document.getElementById("terminal-attempts");
const resultLabels = { WAITING: "Waiting for a face", GRANTED: "Access granted", DENIED: "Access denied", ERROR: "Access check failed" };
let previewUrl;
let refreshing = false;

// Discard the previous JPEG so an unavailable camera never leaves a stale image on screen.
function showOffline(message) {
    frame.hidden = true;
    frame.removeAttribute("src");
    URL.revokeObjectURL(previewUrl);
    previewUrl = undefined;
    cameraStatus.hidden = false;
    cameraStatus.textContent = message;
}

// The home page uses local-device status and preview routes without the admin dashboard.
async function refresh() {
    if (refreshing || document.hidden) return;
    refreshing = true;
    try {
        const response = await fetch("/pi/terminal/status", { cache: "no-store" });
        if (!response.ok) {
            decision.textContent = "Unavailable";
            attempts.textContent = "—";
            showOffline(response.status === 403 ? "Open the website on the camera device to see the live view."
                : "The recognition controller is unavailable.");
            return;
        }
        const status = await response.json();
        const result = !status.online ? "Waiting for recognition" : status.lockoutSeconds
            ? `Locked out · ${status.lockoutSeconds}s remaining` : resultLabels[status.result];
        if (decision.textContent !== result) decision.textContent = result;
        attempts.textContent = status.online ? `${status.failedAttempts} / ${status.maxFailedAttempts}` : "—";
        // Check controller status first and request a JPEG only when recognition is available.
        if (status.enrolling || !status.online) {
            showOffline(status.enrolling ? "Camera paused for face enrollment." : "Start recognition to see the camera.");
            return;
        }
        const image = await fetch(`/pi/terminal/camera/${status.cameraId}/frame`, { cache: "no-store" });
        if (!image.ok) {
            showOffline(image.status === 409 ? "Camera paused for face enrollment." : "Waiting for a camera frame…");
            return;
        }
        const next = URL.createObjectURL(await image.blob());
        URL.revokeObjectURL(previewUrl);
        previewUrl = next;
        frame.src = next;
        frame.hidden = false;
        cameraStatus.hidden = true;
    } catch {
        decision.textContent = "Unavailable";
        attempts.textContent = "—";
        showOffline("Couldn’t reach the recognition controller.");
    } finally {
        refreshing = false;
    }
}

refresh();
setInterval(refresh, 650);
