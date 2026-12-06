
package com.biometric.biometric_web;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/device")
public class LockStatusController {

    private final JdbcTemplate jdbcTemplate;
    private final DeviceApiKeyService apiKeyService;

    public LockStatusController(
            JdbcTemplate jdbcTemplate,
            DeviceApiKeyService apiKeyService) {

        this.jdbcTemplate = jdbcTemplate;
        this.apiKeyService = apiKeyService;
    }

    // JSON received from the Java hardware controller
    public record LockStatusUpdate(
        String device_id,
        String lock_state
    ) {}

    private void validateDeviceId(String deviceId) {
        if (deviceId == null ||
            !deviceId.matches("[A-Za-z0-9_-]{1,50}")) {

            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "Invalid device ID"
            );
        }
    }

    // PULL: Read the last reported lock status
    @GetMapping("/lock-status")
    public Map<String, Object> getLockStatus(
            @RequestHeader(
                value = "X-API-Key",
                required = false
            ) String apiKey,

            @RequestParam(
                name = "device_id",
                defaultValue = "controller-01"
            ) String deviceId) {

        apiKeyService.verify(apiKey);
        validateDeviceId(deviceId);

        List<Map<String, Object>> rows =
            jdbcTemplate.queryForList(
                """
                SELECT lock_state, reported_at
                FROM device_lock_status
                WHERE device_id = ?
                """,
                deviceId
            );

        Map<String, Object> response =
            new LinkedHashMap<>();

        response.put("device_id", deviceId);

        if (rows.isEmpty()) {
            response.put("lock_state", "UNKNOWN");
            response.put("last_reported_at", null);
            response.put(
                "message",
                "No hardware status has been reported yet"
            );
        } else {
            Map<String, Object> row = rows.get(0);

            response.put(
                "lock_state",
                row.get("lock_state")
            );

            response.put(
                "last_reported_at",
                row.get("reported_at").toString()
            );

            response.put(
                "message",
                "Last reported hardware state; may be outdated"
            );
        }

        return response;
    }

    // PUSH: Receive actual hardware status from Java
    @PutMapping("/lock-status")
    public Map<String, Object> updateLockStatus(
            @RequestHeader(
                value = "X-API-Key",
                required = false
            ) String apiKey,

            @RequestBody LockStatusUpdate update) {

        apiKeyService.verify(apiKey);

        if (update == null) {
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "Request body is required"
            );
        }

        String deviceId = update.device_id();
        String lockState = update.lock_state();

        validateDeviceId(deviceId);

        if (!"LOCKED".equals(lockState) &&
            !"UNLOCKED".equals(lockState) &&
            !"UNKNOWN".equals(lockState)) {

            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "Invalid lock state"
            );
        }

        // Insert the first report or update an existing one.
        jdbcTemplate.update(
            """
            INSERT INTO device_lock_status
                (device_id, lock_state, reported_at)
            VALUES (?, ?, CURRENT_TIMESTAMP)
            ON DUPLICATE KEY UPDATE
                lock_state = ?,
                reported_at = CURRENT_TIMESTAMP
            """,
            deviceId,
            lockState,
            lockState
        );

        return getLockStatus(apiKey, deviceId);
    }
}
