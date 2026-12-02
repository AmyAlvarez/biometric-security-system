
package com.biometric.biometric_web;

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

    // Retrieve the latest authentication records from MySQL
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
}
