package com.biometric.biometric_web;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;

import com.biometric.logic.CameraLogic;
import com.biometric.logic.GlobalFlags;
import com.biometric.logic.SecurityLock;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

// FastAPI calls this controller on the same machine for employee writes and live Pi controls.
@RestController
public class InternalAdminController {
    private final UserService users;
    private final JdbcTemplate jdbc;
    private final byte[] expectedKey;

    public InternalAdminController(UserService users, JdbcTemplate jdbc,
            @Value("${ADMIN_INTEGRATION_KEY:}") String apiKey) {
        this.users = users;
        this.jdbc = jdbc;
        this.expectedKey = apiKey.trim().getBytes(StandardCharsets.UTF_8);
    }

    // Map FastAPI's snake_case JSON fields to Java record fields.
    public record NewEmployee(
            @JsonProperty("admin_user_id") Integer adminUserId,
            @JsonProperty("first_name") String firstName,
            @JsonProperty("last_name") String lastName,
            String email,
            @JsonProperty("employee_id") String employeeId) {}

    public record EmployeeEdit(
            @JsonProperty("admin_user_id") Integer adminUserId,
            @JsonProperty("first_name") String firstName,
            @JsonProperty("last_name") String lastName,
            @JsonProperty("employee_id") String employeeId) {}

    public record NewLock(@JsonProperty("admin_user_id") Integer adminUserId,
            @JsonProperty("camera_id") int cameraId, int pin, int level) {}
    public record LockLevel(@JsonProperty("admin_user_id") Integer adminUserId, int level) {}
    public record AdminAction(@JsonProperty("admin_user_id") Integer adminUserId) {}

    // The home terminal needs a small summary for the first camera sending heartbeats.
    @GetMapping("/api/internal/admin/terminal")
    public Map<String, Object> terminalStatus(HttpServletRequest request,
            @RequestHeader(name = "X-API-Key", required = false) String apiKey) {
        requireLocalIntegration(request, apiKey);
        List<CameraLogic> cameras;
        synchronized (GlobalFlags.class) {
            cameras = List.copyOf(GlobalFlags.interfaces);
        }
        for (CameraLogic camera : cameras) {
            CameraLogic.Snapshot state = camera.snapshot();
            if (state.online()) {
                String result = state.recentAttempts().isEmpty() ? "WAITING" : state.recentAttempts().getFirst().result();
                return Map.of("online", true, "cameraId", state.id(), "result", result,
                        "failedAttempts", state.failedAttempts(), "maxFailedAttempts", state.maxFailedAttempts(),
                        "lockoutSeconds", state.lockoutSeconds());
            }
        }
        return Map.of("online", false);
    }

    // The signed-in dashboard needs every camera and the list of unclaimed GPIO pins.
    @GetMapping("/api/internal/admin/pi")
    public Map<String, Object> piStatus(HttpServletRequest request,
            @RequestHeader(name = "X-API-Key", required = false) String apiKey,
            @RequestParam("admin_user_id") Integer adminUserId) {
        requireAdmin(request, apiKey, adminUserId);
        List<CameraLogic> cameras;
        List<Integer> availablePins;
        synchronized (GlobalFlags.class) {
            cameras = List.copyOf(GlobalFlags.interfaces);
            availablePins = GlobalFlags.availableInterfacePins == null
                    ? List.of() : List.copyOf(GlobalFlags.availableInterfacePins);
        }
        // Take camera snapshots after leaving the global monitor. Each camera protects its own state.
        return Map.of("cameras", cameras.stream().map(CameraLogic::snapshot).toList(),
                "availablePins", availablePins, "simulated", SecurityLock.simulated());
    }

    // Reuse CameraLogic registration for the browser's Add Lock form.
    @PostMapping("/api/internal/admin/locks")
    @ResponseStatus(HttpStatus.CREATED)
    public void addLock(HttpServletRequest request,
            @RequestHeader(name = "X-API-Key", required = false) String apiKey,
            @RequestBody NewLock lock) {
        requireAdmin(request, apiKey, lock.adminUserId());
        CameraLogic camera = camera(lock.cameraId());
        synchronized (camera) {
            if (!camera.online(System.currentTimeMillis())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Camera is offline");
            }
            try {
                if (!camera.registerLock(lock.pin(), lock.level())) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "This GPIO pin is already assigned or unavailable");
                }
            } catch (IllegalArgumentException error) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, error.getMessage());
            }
        }
    }

    // Update the required access level of a registered lock on an online camera.
    @PutMapping("/api/internal/admin/cameras/{cameraId}/locks/{pin}/level")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changeLockLevel(HttpServletRequest request,
            @RequestHeader(name = "X-API-Key", required = false) String apiKey,
            @PathVariable("cameraId") int cameraId, @PathVariable("pin") int pin, @RequestBody LockLevel change) {
        requireAdmin(request, apiKey, change.adminUserId());
        if (change.level() < 1 || change.level() > 4) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Level must be 1 to 4");
        }
        CameraLogic camera = camera(cameraId);
        synchronized (camera) {
            if (!camera.online(System.currentTimeMillis())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Camera is offline");
            }
            if (!camera.changeLockLevel(pin, change.level())) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Lock not found");
            }
        }
    }

    // Clear an active lockout for the selected camera without replacing the camera or its locks.
    @PostMapping("/api/internal/admin/cameras/{cameraId}/lockout/clear")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void clearLockout(HttpServletRequest request,
            @RequestHeader(name = "X-API-Key", required = false) String apiKey,
            @PathVariable("cameraId") int cameraId, @RequestBody AdminAction action) {
        requireAdmin(request, apiKey, action.adminUserId());
        CameraLogic camera = camera(cameraId);
        synchronized (camera) {
            if (!camera.online(System.currentTimeMillis())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Camera is offline");
            }
            camera.clearLockout();
        }
    }

    // Camera IDs are indexes in the same registry used by the Python bridge.
    private CameraLogic camera(int cameraId) {
        synchronized (GlobalFlags.class) {
            if (cameraId < 0 || cameraId >= GlobalFlags.interfaces.size()) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Camera not found");
            }
            return GlobalFlags.interfaces.get(cameraId);
        }
    }

    // Use the same employee creation service as the Java desktop workflow.
    @PostMapping("/api/internal/admin/users")
    @ResponseStatus(HttpStatus.CREATED)
    public void addEmployee(HttpServletRequest request,
            @RequestHeader(name = "X-API-Key", required = false) String apiKey,
            @RequestBody NewEmployee employee) {
        requireAdmin(request, apiKey, employee.adminUserId());
        try {
            users.addUser(employee.firstName(), employee.lastName(), employee.email(), employee.employeeId());
        } catch (UserService.DuplicateEmployeeException error) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, error.getMessage());
        } catch (IllegalArgumentException error) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, error.getMessage());
        }
    }

    // Update by internal user ID so the displayed employee ID can also be edited.
    @PutMapping("/api/internal/admin/users/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void editEmployee(HttpServletRequest request, @PathVariable("userId") int userId,
            @RequestHeader(name = "X-API-Key", required = false) String apiKey,
            @RequestBody EmployeeEdit employee) {
        requireAdmin(request, apiKey, employee.adminUserId());
        try {
            if (!users.editEmployee(userId, employee.firstName(), employee.lastName(), employee.employeeId())) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Employee not found");
            }
        } catch (UserService.DuplicateEmployeeException error) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, error.getMessage());
        } catch (IllegalArgumentException error) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, error.getMessage());
        }
    }

    // Require a loopback request and the shared integration key before serving internal endpoints.
    private void requireLocalIntegration(HttpServletRequest request, String apiKey) {
        if (!"127.0.0.1".equals(request.getRemoteAddr())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Local requests only");
        }
        if (expectedKey.length == 0 || apiKey == null || !MessageDigest.isEqual(
                expectedKey, apiKey.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid admin integration key");
        }
    }

    // Verify the forwarded user ID still belongs to an active administrator in MySQL.
    private void requireAdmin(HttpServletRequest request, String apiKey, Integer adminUserId) {
        requireLocalIntegration(request, apiKey);
        Integer activeAdmin = jdbc.queryForObject("""
            SELECT COUNT(*)
            FROM users u
            JOIN user_permissions up ON up.user_id = u.user_id
            JOIN permissions p ON p.permission_id = up.permission_id
            WHERE u.user_id = ? AND u.is_active = 1 AND p.permission_name = 'Administrator'
            """, Integer.class, adminUserId);
        if (activeAdmin == null || activeAdmin == 0) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Active administrator required");
        }
    }
}
