// Access log page: recent attempts from GET /logs, refreshed every few seconds.
import { fetchLogs } from "./api.js";
import { initials, setupSession } from "./session.js";

const REFRESH_MS = 5000;

const byId = (id) => document.getElementById(id);
const rows = byId("log-rows");
const rowTemplate = byId("log-row");
const status = byId("log-status");
const state = byId("log-state");
const message = byId("log-message");
const retry = byId("log-retry");
const filter = byId("result-filter");
const search = byId("log-search");
const timeFormat = new Intl.DateTimeFormat("en-US", { dateStyle: "medium", timeStyle: "medium" });
const clockFormat = new Intl.DateTimeFormat("en-US", { timeStyle: "medium" });

let logs = [];
let loaded = false;
let loading = false;

function badge(text, kind) {
    const element = document.createElement("span");
    element.className = `badge badge-${kind}`;
    const dot = document.createElement("img");
    dot.src = `/static/assets/dot-${kind}.svg`;
    dot.alt = "";
    dot.width = 6;
    dot.height = 6;
    element.append(dot, text);
    return element;
}

function resultBadge(result) {
    if (result === "GRANTED") return badge("Granted", "enrolled");
    if (result === "DENIED") return badge("Denied", "denied");
    return badge("Error", "none");
}

// Attempts with no user_id are faces the camera didn't match to anyone enrolled.
const displayName = (log) => (log.user_id === null ? "Unknown face" : log.name);

function render() {
    const query = search.value.trim().toLowerCase();
    const shown = logs.filter((log) =>
        (filter.value === "all" || log.access_result === filter.value)
        && (!query || displayName(log).toLowerCase().includes(query) || (log.employee_id ?? "").toLowerCase().includes(query))
    );
    const fragment = document.createDocumentFragment();
    for (const log of shown) {
        const row = rowTemplate.content.cloneNode(true);
        const time = log.attempted_at ? new Date(log.attempted_at) : null;
        row.querySelector(".log-time").textContent = time ? timeFormat.format(time) : "—";
        row.querySelector(".avatar").textContent = log.user_id === null ? "?" : initials(log.name);
        row.querySelector(".name").textContent = displayName(log);
        row.querySelector(".employee-id").textContent = log.employee_id ?? "—";
        row.querySelector(".result").append(resultBadge(log.access_result));
        row.querySelector(".log-reason").textContent = log.reason ?? "";
        fragment.append(row);
    }
    rows.replaceChildren(fragment);

    byId("granted-count").textContent = logs.filter((log) => log.access_result === "GRANTED").length;
    byId("denied-count").textContent = logs.filter((log) => log.access_result === "DENIED").length;
    byId("unknown-count").textContent = logs.filter((log) => log.user_id === null).length;

    state.hidden = shown.length > 0;
    retry.hidden = true;
    message.textContent = logs.length === 0
        ? "No access attempts yet. They appear here when someone stands in front of the camera."
        : "No attempts match these filters.";
}

async function load() {
    if (loading) return;
    loading = true;
    try {
        logs = await fetchLogs();
        loaded = true;
        render();
        status.textContent = `Last ${logs.length} attempts · updated ${clockFormat.format(new Date())}`;
    } catch (error) {
        if (loaded) {
            status.textContent = "Couldn't refresh. Showing the last attempts loaded.";
        } else {
            state.hidden = false;
            message.textContent = error.message;
            retry.hidden = false;
        }
    } finally {
        loading = false;
    }
}

filter.addEventListener("change", render);
search.addEventListener("input", render);
retry.addEventListener("click", load);
setInterval(() => {
    if (document.visibilityState === "visible") load();
}, REFRESH_MS);
document.addEventListener("visibilitychange", () => {
    if (document.visibilityState === "visible") load();
});

state.hidden = false;
message.textContent = "Loading the access log…";
setupSession();
load();
