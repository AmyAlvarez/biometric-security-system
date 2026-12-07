// Shared helper functions for calling the FastAPI backend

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

export function fetchAdmin() {
    return request("/admin/me", {}, "Couldn't load your account.");
}

export async function signOut() {
    await fetch("/admin/logout", { method: "POST" });
    window.location.assign("/login/");
}
