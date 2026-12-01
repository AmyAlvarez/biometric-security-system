
/*
 * Biometric Security System
 * Dashboard User Management
 */

const API_BASE_URL = "http://127.0.0.1:8000";

document.addEventListener("DOMContentLoaded", () => {
    loadUsers();

    const form = document.getElementById("add-user-form");

    if (form) {
        form.addEventListener("submit", addEmployee);
    }
});

// Retrieve employees from MySQL through FastAPI
async function loadUsers() {
    const tableBody = document.getElementById("users-table-body");
    const totalUsers = document.getElementById("total-users");
    const activeUsers = document.getElementById("active-users");

    tableBody.innerHTML =
        '<tr><td colspan="5">Loading employees...</td></tr>';

    try {
        const response = await fetch(`${API_BASE_URL}/users`);

        if (!response.ok) {
            throw new Error(`HTTP error: ${response.status}`);
        }

        const users = await response.json();

        totalUsers.textContent = users.length;
        activeUsers.textContent =
            users.filter(user => Boolean(user.is_active)).length;

        tableBody.replaceChildren();

        if (users.length === 0) {
            const row = tableBody.insertRow();
            const cell = row.insertCell();
            cell.colSpan = 5;
            cell.textContent = "No employees found.";
            return;
        }

        users.forEach(user => {
            const row = tableBody.insertRow();

            const values = [
                user.employee_id,
                `${user.first_name} ${user.last_name}`,
                user.email,
                user.permission_name || "Not Assigned",
                user.is_active ? "Active" : "Inactive"
            ];

            values.forEach(value => {
                const cell = row.insertCell();
                cell.textContent = value;
            });
        });

    } catch (error) {
        console.error("Error loading employees:", error);

        tableBody.replaceChildren();
        const row = tableBody.insertRow();
        const cell = row.insertCell();
        cell.colSpan = 5;
        cell.textContent = "Unable to load employees.";

        totalUsers.textContent = "—";
        activeUsers.textContent = "—";
    }
}

// Save a new employee through FastAPI
async function addEmployee(event) {
    event.preventDefault();

    const form = document.getElementById("add-user-form");
    const saveButton = document.getElementById("save-employee");

    const employee = {
        first_name: document.getElementById("first-name").value.trim(),
        last_name: document.getElementById("last-name").value.trim(),
        email: document.getElementById("employee-email").value.trim(),
        employee_id: document.getElementById("employee-id").value.trim(),
        permission_id: Number(
            document.getElementById("permission-id").value
        )
    };

    saveButton.disabled = true;
    saveButton.textContent = "Saving...";

    try {
        const response = await fetch(`${API_BASE_URL}/users`, {
            method: "POST",
            headers: {
                "Content-Type": "application/json"
            },
            body: JSON.stringify(employee)
        });

        const result = await response.json();

        if (!response.ok) {
            const message =
                typeof result.detail === "string"
                    ? result.detail
                    : "Unable to register employee.";

            throw new Error(message);
        }

        alert("Employee registered successfully!");

        form.reset();

        await loadUsers();

    } catch (error) {
        console.error("Error adding employee:", error);
        alert("Error: " + error.message);

    } finally {
        saveButton.disabled = false;
        saveButton.textContent = "Save Employee";
    }
}

/* ========================================
   ACCESS LOGS
   ======================================== */

// Retrieve authentication history from FastAPI
async function loadAccessLogs() {
    const tableBody = document.getElementById("logs-table-body");
    const totalLogs = document.getElementById("total-logs");
    const logsStatus = document.getElementById("logs-status");

    if (!tableBody) {
        return;
    }

    try {
        const response = await fetch(`${API_BASE_URL}/logs`);

        if (!response.ok) {
            throw new Error(`HTTP error: ${response.status}`);
        }

        const logs = await response.json();

        // Clear the table
        tableBody.replaceChildren();

        // Update the dashboard count
        totalLogs.textContent = logs.length;

        // Display a message when no logs exist
        if (logs.length === 0) {
            const row = tableBody.insertRow();
            const cell = row.insertCell();

            cell.colSpan = 4;
            cell.textContent =
                "No authentication attempts recorded yet.";

            logsStatus.textContent =
                "Waiting for the Raspberry Pi camera system.";

            return;
        }

        // Display each authentication attempt
        logs.forEach(log => {
            const row = tableBody.insertRow();

            const timestamp = log.attempted_at
                ? new Date(log.attempted_at).toLocaleString()
                : "Unknown";

            const values = [
                log.name || "Unknown User",
                log.access_result,
                log.reason || "No reason provided",
                timestamp
            ];

            values.forEach(value => {
                const cell = row.insertCell();
                cell.textContent = value;
            });
        });

        logsStatus.textContent =
            "Displaying the latest authentication records.";

    } catch (error) {
        console.error("Error loading access logs:", error);

        tableBody.replaceChildren();

        const row = tableBody.insertRow();
        const cell = row.insertCell();

        cell.colSpan = 4;
        cell.textContent =
            "Unable to load authentication history.";

        totalLogs.textContent = "—";

        logsStatus.textContent =
            "Check that the FastAPI server is running.";
    }
}

// Load logs when the dashboard opens
document.addEventListener("DOMContentLoaded", loadAccessLogs);
