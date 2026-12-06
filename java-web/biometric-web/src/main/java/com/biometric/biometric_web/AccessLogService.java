
package com.biometric.biometric_web;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class AccessLogService {

    private final JdbcTemplate jdbcTemplate;

    public AccessLogService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    // Returns the 100 most recent access logs.
    public List<Map<String, Object>> getRecentLogs() {

        String sql = """
            SELECT
                al.log_id,
                al.user_id,
                COALESCE(
                    CONCAT(u.first_name, ' ', u.last_name),
                    'Unknown User'
                ) AS employee_name,
                u.employee_id,
                al.access_result,
                al.reason,
                al.attempted_at
            FROM access_logs al
            LEFT JOIN users u
                ON al.user_id = u.user_id
            ORDER BY
                al.attempted_at DESC,
                al.log_id DESC
            LIMIT 100
            """;

        return jdbcTemplate.queryForList(sql);
    }

    // Adds a log reported by the integration software.
    //
    // employeeID: numeric users.user_id, or 0 if unknown
    // timeStamp: ISO local date/time, such as
    //            2026-12-02T22:30:00
    // accessLevel: "1" = GRANTED, "0" = DENIED
    public void addLog(
            int employeeID,
            String timeStamp,
            String accessLevel) {

        String result;

        if ("1".equals(accessLevel)) {
            result = "GRANTED";
        } else if ("0".equals(accessLevel)) {
            result = "DENIED";
        } else {
            throw new IllegalArgumentException(
                "accessLevel must be 1 or 0"
            );
        }

        LocalDateTime attemptedAt;

        try {
            attemptedAt = LocalDateTime.parse(timeStamp);
        } catch (DateTimeParseException | NullPointerException e) {
            throw new IllegalArgumentException(
                "timeStamp must be ISO format, such as " +
                "2026-12-02T22:30:00"
            );
        }

        if (employeeID < 0) {
            throw new IllegalArgumentException(
                "employeeID cannot be negative"
            );
        }

        // An unknown face can be logged as user_id NULL.
        Integer databaseUserId =
            employeeID == 0 ? null : employeeID;

        // A GRANTED event must identify an employee.
        if (databaseUserId == null &&
            "GRANTED".equals(result)) {

            throw new IllegalArgumentException(
                "Cannot grant access to an unknown employee"
            );
        }

        // Make sure the employee exists in MySQL.
        if (databaseUserId != null) {

            Integer count = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM users
                WHERE user_id = ?
                """,
                Integer.class,
                databaseUserId
            );

            if (count == null || count == 0) {
                throw new IllegalArgumentException(
                    "Employee does not exist in the database"
                );
            }
        }

        // Store the reported result in MySQL.
        jdbcTemplate.update(
            """
            INSERT INTO access_logs
                (
                    user_id,
                    access_result,
                    reason,
                    attempted_at
                )
            VALUES (?, ?, ?, ?)
            """,
            databaseUserId,
            result,
            "Reported by integration software",
            Timestamp.valueOf(attemptedAt)
        );
    }
}
