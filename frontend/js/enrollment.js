// Still needs comments
import { captureFace, changePermission, checkEmployee, enrollUser, fetchEmployee } from "./api.js?v=pi-dashboard";

export function setupEnrollment({ onOpen, onSaved, onClose, enrollmentBadge, permissionBadge }) {
    const byId = (id) => document.getElementById(id);
    const enrollment = byId("enrollment");
    const form = byId("employee-form");
    const steps = [...enrollment.querySelectorAll(".enrollment-steps li")];
    const panels = ["employee-step", "camera-step", "confirmation-step"].map(byId);
    const progress = byId("capture-progress");
    const cameraStatus = byId("camera-status");
    const back = byId("edit-employee");
    const start = byId("start-enrollment");
    const save = byId("save-employee");
    const saveError = byId("save-error");
    const detailError = byId("employee-details-error");
    const accessForm = byId("enrolled-access-form");
    const accessLevel = accessForm.elements.namedItem("level");
    const accessError = byId("enrolled-access-error");
    const accessStatus = byId("enrolled-access-status");
    accessLevel.replaceChildren(...[...byId("permission-field").querySelector("select").options]
        .map((option) => option.cloneNode(true)));

    let employee;
    let savedEmployee;

    function showStep(index) {
        panels.forEach((panel, position) => {
            panel.hidden = position !== index;
            const step = steps[position];
            step.classList.toggle("complete", position < index);
            if (position === index) {
                step.setAttribute("aria-current", "step");
            } else {
                step.removeAttribute("aria-current");
            }
        });
    }

    function showProgress({ samples, total, message }) {
        progress.max = total;
        progress.value = samples;
        cameraStatus.textContent = message || (
            samples === total ? "Saving the face profile…" : `${samples} of ${total} samples captured.`
        );
    }

    function showCapture(user) {
        byId("preview-employee").textContent = user.name
            ? `${user.name} · ${user.employee_id}`
            : `${user.first_name} ${user.last_name} · ${user.employee_id}`;
        showStep(1);
        byId("camera-title").focus();
    }

    function open(user) {
        form.reset();
        employee = undefined;
        savedEmployee = user;
        back.hidden = Boolean(user);
        saveError.hidden = true;
        detailError.hidden = true;
        showProgress({ samples: 0, total: 5, message: "Ready to capture five samples." });
        onOpen();
        enrollment.hidden = false;
        if (user) {
            showCapture(user);
        } else {
            showStep(0);
            byId("enrollment-title").focus();
        }
    }

    function showConfirmation(user) {
        const enrolled = user.enrollment_status === "enrolled";
        byId("confirmation-title").textContent = enrolled ? "Face enrolled" : "Employee saved";
        byId("saved-name").textContent = user.name;
        byId("saved-id").textContent = user.employee_id;
        byId("saved-status").replaceChildren(enrollmentBadge(user), permissionBadge(user));
        byId("saved-next").textContent = enrolled
            ? "Assign an access level below before testing recognition."
            : "You can finish enrollment from the employee’s details.";
        accessForm.hidden = !enrolled;
        accessLevel.value = user.access_level;
        accessError.hidden = true;
        accessStatus.textContent = "";
        showStep(2);
        byId("confirmation-title").focus();
    }

    byId("open-enrollment").addEventListener("click", () => open());
    enrollment.querySelectorAll("[data-close-enrollment]").forEach((button) => {
        button.addEventListener("click", () => {
            enrollment.hidden = true;
            onClose();
        });
    });

    form.addEventListener("submit", async (event) => {
        event.preventDefault();
        const fields = [...form.querySelectorAll("input")];
        fields.forEach((field) => { field.value = field.value.trim(); });
        if (!form.reportValidity()) return;

        const details = Object.fromEntries(fields.map((field) => [field.name, field.value]));
        const controls = [...form.querySelectorAll("input, button")];
        controls.forEach((control) => { control.disabled = true; });
        detailError.hidden = true;
        try {
            await checkEmployee(details);
            employee = details;
            saveError.hidden = true;
            showCapture(employee);
        } catch (error) {
            detailError.textContent = error instanceof TypeError ? "Couldn't check the employee details. Try again." : error.message;
            detailError.hidden = false;
        } finally {
            controls.forEach((control) => { control.disabled = false; });
        }
    });

    back.addEventListener("click", () => {
        showStep(0);
        form.elements.namedItem("first_name").focus();
    });

    async function saveEnrollment(capture) {
        const controls = [...panels[1].querySelectorAll("button")];
        controls.forEach((button) => { button.disabled = true; });
        start.textContent = capture ? "Enrolling…" : "Start enrollment";
        save.textContent = capture ? "Finish later" : "Saving…";
        saveError.hidden = true;

        try {
            if (!savedEmployee) {
                savedEmployee = await enrollUser(employee);
                onSaved(savedEmployee);
                back.hidden = true;
            }
            if (capture) {
                const userId = savedEmployee.user_id;
                savedEmployee = await fetchEmployee(userId);
                if (savedEmployee.enrollment_status !== "enrolled") {
                    showProgress({ samples: 0, total: 5, message: "Opening the device camera…" });
                    await captureFace(userId, showProgress);
                    savedEmployee = await fetchEmployee(userId);
                }
                onSaved(savedEmployee);
                if (savedEmployee.enrollment_status !== "enrolled") {
                    throw new Error("The saved face profile could not be found. Refresh the directory before retrying.");
                }
            }
            showConfirmation(savedEmployee);
        } catch (error) {
            cameraStatus.textContent = savedEmployee ? "Employee saved. You can retry enrollment or finish later." : "";
            saveError.textContent = error instanceof TypeError
                ? "Couldn't reach the server. Refresh the directory before trying again."
                : error.message;
            saveError.hidden = false;
        } finally {
            controls.forEach((button) => { button.disabled = false; });
            start.textContent = "Start enrollment";
            save.textContent = "Finish later";
        }
    }

    start.addEventListener("click", () => saveEnrollment(true));
    save.addEventListener("click", () => saveEnrollment(false));

    accessForm.addEventListener("submit", async (event) => {
        event.preventDefault();
        const level = accessLevel.value;
        const button = accessForm.querySelector("button");
        if (button.disabled) return;
        button.disabled = accessLevel.disabled = true;
        accessError.hidden = true;
        accessStatus.textContent = "";
        try {
            savedEmployee = await changePermission(savedEmployee.employee_id, level);
            onSaved(savedEmployee);
            byId("saved-status").replaceChildren(enrollmentBadge(savedEmployee), permissionBadge(savedEmployee));
            accessStatus.textContent = "Access level saved.";
        } catch (error) {
            accessError.textContent = error instanceof TypeError ? "Couldn't save the access level. Try again." : error.message;
            accessError.hidden = false;
        } finally {
            button.disabled = accessLevel.disabled = false;
        }
    });

    return open;
}
