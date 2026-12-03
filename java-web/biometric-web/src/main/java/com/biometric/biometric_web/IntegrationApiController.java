
package com.biometric.biometric_web;

import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/integration")
public class IntegrationApiController {

    private final AccessLogService accessLogService;
    private final LockStatusService lockStatusService;
    private final UserService userService;
    private final LogAccessPasswordService passwordService;
    private final DeviceApiKeyService apiKeyService;

    public IntegrationApiController(
            AccessLogService accessLogService,
            LockStatusService lockStatusService,
            UserService userService,
            LogAccessPasswordService passwordService,
            DeviceApiKeyService apiKeyService) {

        this.accessLogService = accessLogService;
        this.lockStatusService = lockStatusService;
        this.userService = userService;
        this.passwordService = passwordService;
        this.apiKeyService = apiKeyService;
    }

    // Data formats sent by the integration software

    public record LogRequest(
        int employeeID,
        String timeStamp,
        String accessLevel
    ) {}

    public record LockRequest(
        int deviceId,
        String state
    ) {}

    public record EmployeeIdRequest(
        String oldID,
        String newID,
        String adminPassword
    ) {}

    public record EmployeeNameRequest(
        String oldName,
        String newName,
        String adminPassword
    ) {}

    // Verify the integration device API key.
    private void requireDevice(String apiKey) {
        apiKeyService.verify(apiKey);
    }

    // Require an existing face-authenticated Administrator
    // session AND that employee's additional password.
    private void requireAdmin(
            HttpServletRequest request,
            String adminPassword) {

        HttpSession session = request.getSession(false);

        if (session == null) {
            throw new ResponseStatusException(
                HttpStatus.FORBIDDEN,
                "Facial authentication required"
            );
        }

        Object identity = session.getAttribute(
            "faceAuthenticatedUserId"
        );

        if (!(identity instanceof Integer userId) ||
            !passwordService.validate(
                userId,
                adminPassword
            )) {

            throw new ResponseStatusException(
                HttpStatus.FORBIDDEN,
                "Administrator verification required"
            );
        }
    }

    // 1. Get all employees and their IDs
    @GetMapping("/users")
    public String[] getUsers(
            @RequestHeader(
                value = "X-API-Key",
                required = false
            ) String apiKey) {

        requireDevice(apiKey);

        return userService.getUsers();
    }

    // 2. Get every reported lock state
    @GetMapping("/lock-states")
    public String getLockStates(
            @RequestHeader(
                value = "X-API-Key",
                required = false
            ) String apiKey) {

        requireDevice(apiKey);

        return lockStatusService.getLockStates();
    }

    // 3. Save an actual integration access event
    @PostMapping("/access-log")
    public Map<String, Object> addLog(
            @RequestHeader(
                value = "X-API-Key",
                required = false
            ) String apiKey,

            @RequestBody LogRequest log) {

        requireDevice(apiKey);

        accessLogService.addLog(
            log.employeeID(),
            log.timeStamp(),
            log.accessLevel()
        );

        return Map.of("saved", true);
    }

    // 4. Save a reported hardware lock state
    @PutMapping("/lock-state")
    public Map<String, Object> saveLockState(
            @RequestHeader(
                value = "X-API-Key",
                required = false
            ) String apiKey,

            @RequestBody LockRequest lock) {

        requireDevice(apiKey);

        lockStatusService.saveLockState(
            lock.deviceId(),
            lock.state()
        );

        return Map.of("saved", true);
    }

    // 5. Update an employee ID
    @PutMapping("/users/employee-id")
    public Map<String, Object> updateUserID(
            @RequestHeader(
                value = "X-API-Key",
                required = false
            ) String apiKey,

            @RequestBody EmployeeIdRequest update,
            HttpServletRequest request) {

        requireDevice(apiKey);

        requireAdmin(
            request,
            update.adminPassword()
        );

        userService.updateUserID(
            update.oldID(),
            update.newID()
        );

        return Map.of("updated", true);
    }

    // 6. Update an employee name
    @PutMapping("/users/name")
    public Map<String, Object> updateUser(
            @RequestHeader(
                value = "X-API-Key",
                required = false
            ) String apiKey,

            @RequestBody EmployeeNameRequest update,
            HttpServletRequest request) {

        requireDevice(apiKey);

        requireAdmin(
            request,
            update.adminPassword()
        );

        userService.updateUser(
            update.oldName(),
            update.newName()
        );

        return Map.of("updated", true);
    }

    // Return 400 for invalid method inputs.
    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> invalidInput(
            IllegalArgumentException error) {

        return Map.of(
            "error",
            error.getMessage() == null
                ? "Invalid input"
                : error.getMessage()
        );
    }
}
