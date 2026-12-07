import { addLock, changeLockLevel, fetchPiStatus, stopLockout } from "./api.js?v=lock-controls";
import { setupSession } from "./session.js?v=employee-edit";

const byId = (id) => document.getElementById(id);
// FastAPI serves the same HTML for both URLs. Show controls or live status based on the route.
const manage = location.pathname.endsWith("/locks/");
const selector = byId("device-select");
const form = byId("add-lock");
const cameraField = form.elements.namedItem("camera");
const pinField = form.elements.namedItem("pin");
const addButton = form.querySelector("button");
const levelForm = byId("change-lock-level");
const levelLock = levelForm.elements.namedItem("lock");
const levelField = levelForm.elements.namedItem("level");
const levelButton = levelForm.querySelector("button");
const stopButton = byId("stop-lockout");
levelField.replaceChildren(...[...form.elements.namedItem("level").options].map((option) => option.cloneNode(true)));
const frame = byId("live-frame");
const frameStatus = byId("frame-status");
const labels = { LOCKED: "Locked", UNLOCKED: "Unlocked", BROKEN: "Fault" };
const timeFormat = new Intl.DateTimeFormat(undefined, { timeStyle: "medium" });
let cameras = [];
let loading = false;
let adding = false;
let savingLevel = false;
let clearingLockout = false;
let fetchingFrame = false;
let frameUrl;

const title = manage ? "Locks" : "Pi view";
document.title = `${title} | Biometric Security`;
byId("pi-title").textContent = title;
byId("pi-breadcrumb").textContent = title;
const nav = byId(manage ? "locks-nav" : "pi-nav");
nav.classList.add("current");
nav.setAttribute("aria-current", "page");
byId(manage ? "locks-view" : "device-view").hidden = false;
if (manage) {
    byId("related-view").href = "/dashboard/pi/";
    byId("related-view").textContent = "Open Pi view";
}

// Polling refreshes the options, so keep the current selection when it still exists.
function setOptions(select, items, placeholder) {
    const options = items.length ? items : [["", placeholder]];
    const previous = select.value;
    if (JSON.stringify([...select.options].map((option) => [option.value, option.text])) !== JSON.stringify(options)) {
        select.replaceChildren(...options.map(([value, label]) => new Option(label, value)));
        if (options.some(([value]) => value === previous)) select.value = previous;
    }
    select.disabled = !items.length;
}

function row(values) {
    const tr = document.createElement("tr");
    for (const value of values) {
        const cell = tr.insertCell();
        cell.textContent = value;
    }
    return tr;
}

function cameraName(id) {
    return `Camera ${id + 1}`;
}

// A camera may appear before a lock is assigned. Its selector value can have an empty pin.
function selected() {
    if (!selector.value) return {};
    const [id, pin] = selector.value.split(":");
    const camera = cameras.find((entry) => entry.id === Number(id));
    return { camera, lock: camera?.locks.find((entry) => String(entry.pin) === pin) };
}

// Show every registered lock. The edit and add forms only offer online cameras.
function renderLocks(availablePins) {
    const locks = cameras.flatMap((camera) => camera.locks.map((lock) => ({ camera, lock })));
    byId("lock-rows").replaceChildren(...locks.map(({ camera, lock }) =>
        row([`GPIO ${lock.pin}`, cameraName(camera.id), lock.level, camera.online ? labels[lock.state] : "Offline"])));
    byId("lock-list").hidden = !locks.length;
    byId("locks-empty").hidden = Boolean(locks.length);
    const editable = locks.filter(({ camera }) => camera.online);
    const previous = levelLock.value;
    setOptions(levelLock, editable.map(({ camera, lock }) => [
        `${camera.id}:${lock.pin}`, `${cameraName(camera.id)} · GPIO ${lock.pin}`,
    ]), "No lock online");
    levelForm.hidden = !editable.length;
    levelButton.disabled = savingLevel || !editable.length;
    if (previous !== levelLock.value) selectRequiredLevel();
    const online = cameras.filter((camera) => camera.online);
    setOptions(cameraField, online.map(({ id }) => [String(id), cameraName(id)]), "No camera online");
    setOptions(pinField, [...availablePins].sort((a, b) => a - b).map((pin) => [String(pin), `GPIO ${pin}`]),
        "No available pins");
    addButton.disabled = adding || !online.length || !availablePins.length;
    if (!online.length) byId("lock-form-status").textContent = "Start recognition to connect a camera.";
    else if (!availablePins.length) byId("lock-form-status").textContent = "All configured GPIO pins are assigned.";
    else byId("lock-form-status").textContent = "";
}

function selectRequiredLevel() {
    const [cameraId, pin] = levelLock.value.split(":").map(Number);
    const lock = cameras.find((entry) => entry.id === cameraId)?.locks.find((entry) => entry.pin === pin);
    if (lock) levelField.value = String(lock.level);
}

// Display the selected camera's recent attempts from this Java session.
function renderDevice() {
    const { camera, lock } = selected();
    const live = camera?.online;
    const state = lock && live ? labels[lock.state] : "—";
    byId("live-lock-state").textContent = camera && !live ? "Offline" : state;
    byId("live-failures").textContent = live ? `${camera.failedAttempts} / ${camera.maxFailedAttempts}` : "—";
    const lockout = byId("live-lockout");
    lockout.textContent = !live ? "—" : camera.lockoutSeconds
        ? `LOCKED OUT · ${camera.lockoutSeconds}s remaining` : "Clear";
    lockout.classList.toggle("pi-locked-out", Boolean(live && camera.lockoutSeconds));
    stopButton.disabled = clearingLockout || !live || !camera.lockoutSeconds;
    const attempts = camera?.recentAttempts ?? [];
    const granted = new Map(attempts.filter((entry) => entry.result === "GRANTED")
        .map((entry) => [entry.userId, entry.employeeId ? `${entry.name} (${entry.employeeId})` : entry.name]));
    byId("live-granted").textContent = [...granted.values()].join(", ") || "None this session";
    byId("camera-log-rows").replaceChildren(...attempts.map((entry) => row([
        timeFormat.format(new Date(entry.attemptedAt)),
        entry.employeeId ? `${entry.name} · ${entry.employeeId}` : entry.name,
        entry.result, entry.reason,
    ])));
    byId("camera-log-list").hidden = !attempts.length;
    byId("camera-log-empty").hidden = Boolean(attempts.length);
}

// Status refresh runs on a timer and after writes. Allow one request at a time.
async function refreshStatus() {
    if (loading) return;
    loading = true;
    let availablePins = [];
    const message = byId("controller-status");
    try {
        const status = await fetchPiStatus();
        ({ cameras, availablePins } = status);
        const online = cameras.filter((camera) => camera.online).length;
        const mode = status.simulated ? " · simulated GPIO" : "";
        message.textContent = online ? `${online} ${online === 1 ? "camera" : "cameras"} online${mode}`
            : "No camera online. Start recognition to see live status.";
        if (status.enrolling) message.textContent = "Face enrollment in progress. Recognition pauses until it finishes.";
    } catch (error) {
        cameras = [];
        message.textContent = error instanceof TypeError ? "Couldn't connect to the dashboard server." : error.message;
    } finally {
        loading = false;
    }

    if (manage) {
        renderLocks(availablePins);
    } else {
        const devices = cameras.flatMap((camera) => camera.locks.length
            ? camera.locks.map((lock) => [`${camera.id}:${lock.pin}`, `${cameraName(camera.id)} · GPIO ${lock.pin}`])
            : [[`${camera.id}:`, cameraName(camera.id)]]);
        const previous = selector.value;
        setOptions(selector, devices, "No camera connected");
        if (previous !== selector.value) clearFrame("Waiting for the selected camera…");
        renderDevice();
    }
}

function clearFrame(message) {
    frame.hidden = true;
    frame.removeAttribute("src");
    if (frameUrl) URL.revokeObjectURL(frameUrl);
    frameUrl = undefined;
    frameStatus.hidden = false;
    frameStatus.textContent = message;
}

// Get the selected camera's latest JPEG separately from the controller status poll.
async function refreshFrame() {
    if (fetchingFrame || document.hidden) return;
    const { camera } = selected();
    if (!camera?.online) {
        clearFrame("Camera offline.");
        return;
    }
    fetchingFrame = true;
    try {
        const response = await fetch(`/pi/camera/${camera.id}/frame`, { cache: "no-store" });
        if (response.status === 401) {
            location.assign("/login/");
            return;
        }
        const jpeg = response.ok ? await response.blob() : null;
        // The administrator can switch cameras while the JPEG is downloading.
        if (selected().camera?.id !== camera.id || !selected().camera?.online) return;
        if (jpeg) {
            // Release the previous image URL each time a new preview frame replaces it.
            if (frameUrl) URL.revokeObjectURL(frameUrl);
            frameUrl = URL.createObjectURL(jpeg);
            frame.src = frameUrl;
            frame.hidden = false;
            frameStatus.hidden = true;
        } else {
            clearFrame(response.status === 409
                ? "Recognition paused for face enrollment."
                : "Waiting for the device to send a camera frame…");
        }
    } catch {
        clearFrame("Camera feed unavailable.");
    } finally {
        fetchingFrame = false;
    }
}

selector.addEventListener("change", () => {
    clearFrame("Waiting for the selected camera…");
    renderDevice();
    refreshFrame();
});

// Register the chosen pin and refresh the available pins and lock list.
form.addEventListener("submit", async (event) => {
    event.preventDefault();
    if (addButton.disabled) return;
    const errorMessage = byId("lock-form-error");
    errorMessage.hidden = true;
    adding = addButton.disabled = true;
    try {
        await addLock({ camera_id: Number(cameraField.value), pin: Number(pinField.value),
                        level: Number(form.elements.namedItem("level").value) });
    } catch (error) {
        errorMessage.textContent = error instanceof TypeError ? "Couldn't connect to the dashboard server." : error.message;
        errorMessage.hidden = false;
    } finally {
        adding = false;
        await refreshStatus();
    }
});

levelLock.addEventListener("change", selectRequiredLevel);
// The required level changes in the running controller session.
levelForm.addEventListener("submit", async (event) => {
    event.preventDefault();
    if (levelButton.disabled) return;
    const [cameraId, pin] = levelLock.value.split(":").map(Number);
    const result = byId("level-result");
    savingLevel = levelButton.disabled = true;
    result.textContent = "Saving…";
    try {
        await changeLockLevel(cameraId, pin, Number(levelField.value));
        result.textContent = "Required access level saved for this session.";
    } catch (error) {
        result.textContent = error instanceof TypeError ? "Couldn't reach the dashboard server." : error.message;
    } finally {
        savingLevel = false;
        levelButton.disabled = false;
        await refreshStatus();
    }
});

// Clear the selected camera's lockout, then refresh its countdown and button state.
stopButton.addEventListener("click", async () => {
    const { camera } = selected();
    if (stopButton.disabled || !camera) return;
    const result = byId("stop-lockout-result");
    clearingLockout = stopButton.disabled = true;
    result.textContent = "Clearing lockout…";
    try {
        await stopLockout(camera.id);
        result.textContent = "Lockout stopped.";
    } catch (error) {
        result.textContent = error instanceof TypeError ? "Couldn't reach the dashboard server." : error.message;
    } finally {
        clearingLockout = false;
        await refreshStatus();
    }
});

setupSession();
refreshStatus();
setInterval(() => { if (!document.hidden) refreshStatus(); }, 1000);
if (!manage) setInterval(refreshFrame, 400);
