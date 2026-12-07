// Signed-in administrator shown in the sidebar, and the Sign out button. Shared by the dashboard pages.
import { fetchAdmin, signOut } from "./api.js";

export function initials(name) {
    return name.trim().split(/\s+/).slice(0, 2).map((part) => part[0]).join("").toUpperCase();
}

export async function setupSession() {
    document.getElementById("sign-out").addEventListener("click", signOut);
    try {
        const admin = await fetchAdmin();
        document.getElementById("admin-name").textContent = admin.name;
        document.getElementById("admin-initials").textContent = initials(admin.name);
    } catch {
        // Keep the generic "Security administrator" label.
    }
}
