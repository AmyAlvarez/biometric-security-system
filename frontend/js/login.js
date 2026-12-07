// Administrator sign-in: POST /admin/login, then open the dashboard.
const form = document.getElementById("login-form");
const error = document.getElementById("login-error");
const submit = document.getElementById("login-submit");

form.addEventListener("submit", async (event) => {
    event.preventDefault();
    if (submit.disabled) return;
    const employeeId = form.elements.namedItem("employee_id");
    const password = form.elements.namedItem("password");
    employeeId.value = employeeId.value.trim();
    if (!form.reportValidity()) return;

    submit.disabled = true;
    submit.textContent = "Signing in…";
    error.hidden = true;
    try {
        const response = await fetch("/admin/login", {
            method: "POST",
            headers: { Accept: "application/json", "Content-Type": "application/json" },
            body: JSON.stringify({ employee_id: employeeId.value, password: password.value }),
        });
        if (response.ok) {
            window.location.assign("/dashboard/");
            return;
        }
        const { detail } = await response.json().catch(() => ({}));
        error.textContent = typeof detail === "string" ? detail : "Couldn't sign in. Try again.";
    } catch {
        error.textContent = "Couldn't reach the lockbox. Check that you're on the same network and try again.";
    }
    error.hidden = false;
    password.value = "";
    password.focus();
    submit.disabled = false;
    submit.textContent = "Sign in";
});
