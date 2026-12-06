
package com.biometric.biometric_web;

import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class LockStatusService {

    private final JdbcTemplate jdbcTemplate;

    public LockStatusService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    // Returns all reported device lock states as a String.
    public String getLockStates() {

        List<String> states = jdbcTemplate.query(
            """
            SELECT device_id, lock_state
            FROM device_lock_status
            ORDER BY device_id
            """,
            (rs, rowNum) ->
                rs.getString("device_id") + "=" +
                rs.getString("lock_state")
        );

        if (states.isEmpty()) {
            return "NO_LOCK_STATES_REPORTED";
        }

        return String.join(";", states);
    }

    // Saves the lock state reported by a device.
    // Device 1 maps to controller-01, device 2 to controller-02.
    public void saveLockState(int deviceId, String state) {

        if (deviceId <= 0) {
            throw new IllegalArgumentException(
                "Device ID must be greater than zero"
            );
        }

        if (!"LOCKED".equals(state) &&
            !"UNLOCKED".equals(state) &&
            !"UNKNOWN".equals(state)) {

            throw new IllegalArgumentException(
                "State must be LOCKED, UNLOCKED, or UNKNOWN"
            );
        }

        String databaseDeviceId =
            String.format("controller-%02d", deviceId);

        jdbcTemplate.update(
            """
            INSERT INTO device_lock_status
                (device_id, lock_state, reported_at)
            VALUES (?, ?, CURRENT_TIMESTAMP)
            ON DUPLICATE KEY UPDATE
                lock_state = ?,
                reported_at = CURRENT_TIMESTAMP
            """,
            databaseDeviceId,
            state,
            state
        );
    }
}
