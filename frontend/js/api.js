// Shared helper functions for calling the FastAPI backend
// Still needs comments

// The administrator's sign-in ended or was revoked: go back to the sign-in page.
function signInAgain() {
    window.location.assign("/login/");
    return new Promise(() => {}); // the page is navigating away; never settle
}

// Turn a FastAPI error response into one sentence for the user.
async function errorMessage(response, fallback) {
    let detail;
    try {
        ({ detail } = await response.json());
    } catch {
        return fallback;
    }
    if (typeof detail === "string") return detail;
    if (Array.isArray(detail)) {
        const fields = detail.map((problem) => problem.loc?.at(-1));
        if (fields.includes("email")) return "Enter a valid email address.";
        if (fields.includes("employee_id")) return "Use 1-20 letters, digits, underscores, or hyphens for the employee ID.";
        return "Check the employee details and try again.";
    }
    return fallback;
}

async function request(url, options, fallback) {
    const response = await fetch(url, {
        ...options,
        headers: { Accept: "application/json", ...options?.headers },
    });
    if (response.status === 401) return signInAgain();
    if (!response.ok) throw new Error(await errorMessage(response, fallback));
    return response.status === 204 ? null : response.json();
}

export function fetchUsers() {
    return request("/users", {}, "Couldn't load the user directory. Try again.");
}

export function enrollUser(employee) {
    return request("/users", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(employee),
    }, "Couldn't save the employee. Your details are still here. Try again.");
}

export function checkEmployee(employee) {
    return request("/users/check", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(employee),
    }, "Couldn't check the employee details. Try again.");
}

export function editEmployee(userId, employee) {
    return request(`/employees/${userId}`, {
        method: "PATCH",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(employee),
    }, "Couldn't save the changes. Your details are still here.");
}

export function fetchEmployee(userId) {
    return request(`/employees/${userId}`, {}, "Couldn't load the employee. Try refreshing the directory.");
}

export async function captureFace(userId, onProgress) {
    const response = await fetch(`/employees/${userId}/face-enrollment`, {
        method: "POST",
        headers: { Accept: "application/x-ndjson" },
    });
    if (response.status === 401) return signInAgain();
    if (!response.ok) throw new Error(await errorMessage(response, "Couldn't start face enrollment."));

    const reader = response.body.pipeThrough(new TextDecoderStream()).getReader();
    let pending = "";
    let completed = false;
    try {
        while (true) {
            const { value, done } = await reader.read();
            if (done) break;
            const lines = (pending + value).split("\n");
            pending = lines.pop();
            for (const line of lines) {
                const update = JSON.parse(line);
                if (update.state === "error") throw new Error(update.message);
                if (update.state === "complete") completed = true;
                if (update.state === "progress") onProgress(update);
            }
        }
    } finally {
        await reader.cancel().catch(() => {});
        reader.releaseLock();
    }
    if (!completed) throw new Error("The enrollment connection closed. Refresh the employee record before retrying.");
}

function userUrl(employeeId) {
    const pathId = employeeId === "." || employeeId === ".." ? employeeId + " " : employeeId;
    return `/users/${encodeURIComponent(pathId)}`;
}

export function changePermission(employeeId, accessLevel) {
    return request(userUrl(employeeId), {
        method: "PATCH",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ access_level: accessLevel }),
    }, "Couldn't save the permission. Try again.");
}

export function removeUser(employeeId) {
    return request(userUrl(employeeId), { method: "DELETE" }, "Couldn't remove the user. Try again.");
}

export function fetchLogs() {
    return request("/logs", {}, "Couldn't load the access log. Try again.");
}

export function fetchPiStatus() {
    return request("/pi/status", { cache: "no-store" }, "Couldn't read the Pi controller status.");
}

export function addLock(lock) {
    return request("/pi/locks", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(lock),
    }, "Couldn't add the lock.");
}

export function changeLockLevel(cameraId, pin, level) {
    return request(`/pi/cameras/${cameraId}/locks/${pin}/level`, {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ level }),
    }, "Couldn't change the required access level.");
}

export function stopLockout(cameraId) {
    return request(`/pi/cameras/${cameraId}/lockout/clear`, { method: "POST" }, "Couldn't stop the lockout.");
}

export function fetchAdmin() {
    return request("/admin/me", {}, "Couldn't load your account.");
}

export async function signOut() {
    await fetch("/admin/logout", { method: "POST" });
    window.location.assign("/login/");
}
