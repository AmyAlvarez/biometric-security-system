
package com.biometric.biometric_web;

import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonProperty;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/device")
public class FaceAttemptController {

    private final JdbcTemplate jdbcTemplate;
    private final DeviceApiKeyService apiKeyService;

    public FaceAttemptController(
            JdbcTemplate jdbcTemplate,
            DeviceApiKeyService apiKeyService) {

        this.jdbcTemplate = jdbcTemplate;
        this.apiKeyService = apiKeyService;
    }

    // Information reported by the facial-recognition device.
    public record FaceAttemptRequest(
        @JsonProperty("recognition_status")
        String recognitionStatus,

        @JsonProperty("user_id")
        Integer userId
    ) {}

    @PostMapping("/face-attempt")
    public Map<String, Object> receiveFaceAttempt(
            @RequestHeader(
                value = "X-API-Key",
                required = false
            ) String apiKey,

            @RequestBody FaceAttemptRequest attempt) {

        // Only authorized integration devices can report events.
        apiKeyService.verify(apiKey);

        if (attempt == null ||
            attempt.recognitionStatus() == null) {

            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "Recognition status is required"
            );
        }

        String status = attempt.recognitionStatus();
        Integer userId = attempt.userId();

        // The camera must report MATCH or NO_MATCH.
        if (!status.equals("MATCH") &&
            !status.equals("NO_MATCH")) {

            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "Status must be MATCH or NO_MATCH"
            );
        }

        // Validate the reported identity.
        if (status.equals("MATCH") &&
            (userId == null || userId <= 0)) {

            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "MATCH requires a valid user_id"
            );
        }

        if (status.equals("NO_MATCH") && userId != null) {
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "NO_MATCH requires a null user_id"
            );
        }

        String result = "DENIED";
        String reason;
        Integer loggedUserId = null;

        if (status.equals("NO_MATCH")) {

            reason = "Face not recognized by camera";

        } else {

            // Look up the recognized employee.
            List<Map<String, Object>> users =
                jdbcTemplate.queryForList(
                    """
                    SELECT user_id, is_active
                    FROM users
                    WHERE user_id = ?
                    """,
                    userId
                );

            if (users.isEmpty()) {

                reason = "Reported user not registered";

            } else {

                Map<String, Object> user = users.get(0);
                loggedUserId = userId;

                Object activeValue = user.get("is_active");

                boolean active =
                    Boolean.TRUE.equals(activeValue) ||
                    (activeValue instanceof Number number &&
                     number.intValue() == 1);

                if (!active) {

                    reason = "Employee account is inactive";

                } else {

                    // Exact Basic Access permission check.
                    Integer count =
                        jdbcTemplate.queryForObject(
                            """
                            SELECT COUNT(*)
                            FROM user_permissions
                            WHERE user_id = ?
                              AND permission_id = 1
                            """,
                            Integer.class,
                            userId
                        );

                    if (count != null && count > 0) {

                        result = "GRANTED";
                        reason =
                            "Database authorization successful";

                    } else {

                        reason =
                            "Required permission not assigned";
                    }
                }
            }
        }

        // Record the backend's authorization decision.
        jdbcTemplate.update(
            """
            INSERT INTO access_logs
                (user_id, access_result, reason)
            VALUES (?, ?, ?)
            """,
            loggedUserId,
            result,
            reason
        );

        return Map.of(
            "authorization_result", result,
            "reason", reason,
            "event_recorded", true
        );
    }
}
