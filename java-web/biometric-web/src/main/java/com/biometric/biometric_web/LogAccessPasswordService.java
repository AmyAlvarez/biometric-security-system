
package com.biometric.biometric_web;

import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class LogAccessPasswordService {

    private final JdbcTemplate jdbcTemplate;

    private final BCryptPasswordEncoder passwordEncoder =
        new BCryptPasswordEncoder();

    public LogAccessPasswordService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    // Existing password verification method
    public boolean verifyPassword(
            int authenticatedUserId,
            String password) {

        if (authenticatedUserId <= 0 ||
            password == null ||
            password.isBlank()) {
            return false;
        }

        String sql = """
            SELECT c.password_hash
            FROM log_access_credentials c
            JOIN users u
                ON c.user_id = u.user_id
            WHERE u.user_id = ?
              AND u.is_active = 1
              AND EXISTS (
                  SELECT 1
                  FROM user_permissions up
                  JOIN permissions p
                      ON up.permission_id = p.permission_id
                  WHERE up.user_id = u.user_id
                    AND p.permission_name = 'Administrator'
              )
            """;

        List<String> hashes = jdbcTemplate.query(
            sql,
            (rs, rowNum) -> rs.getString("password_hash"),
            authenticatedUserId
        );

        if (hashes.isEmpty()) {
            return false;
        }

        return passwordEncoder.matches(
            password,
            hashes.get(0)
        );
    }

    // Method requested by the integration team
    public boolean validate(
            int userID,
            String adminPassword) {

        return verifyPassword(userID, adminPassword);
    }
}
