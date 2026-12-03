
package com.biometric.biometric_web;

import java.util.List;
import java.nio.charset.StandardCharsets;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LogAccessPasswordService {

    private final JdbcTemplate jdbcTemplate;

    private final BCryptPasswordEncoder passwordEncoder =
        new BCryptPasswordEncoder(12);

    public LogAccessPasswordService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    // Existing password verification method
    public boolean verifyPassword(
            int authenticatedUserId,
            String password) {

        if (authenticatedUserId <= 0 ||
            password == null ||
            password.isBlank() ||
            password.getBytes(StandardCharsets.UTF_8).length > 72) {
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

    // Desktop requests identify administrators by employee_id, not their display name.
    public boolean verifyEmployeePassword(String employeeId, String password) {
        if (employeeId == null || employeeId.isBlank() || password == null || password.isBlank()
                || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            return false;
        }
        List<Integer> ids = jdbcTemplate.queryForList(
            "SELECT user_id FROM users WHERE employee_id = ?", Integer.class, employeeId.trim());
        return ids.size() == 1 && verifyPassword(ids.get(0), password);
    }

    public static void validateNewPassword(String password) {
        if (password == null || password.isBlank() || password.length() < 12
                || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalArgumentException(
                "New password must contain at least 12 characters and at most 72 UTF-8 bytes");
        }
    }

    // A normal password change for the same administrator, not a reset of someone else's password.
    @Transactional
    public void changePassword(String employeeId, String currentPassword, String newPassword) {
        validateNewPassword(newPassword);
        if (employeeId == null || employeeId.isBlank() || currentPassword == null
                || currentPassword.isBlank()
                || currentPassword.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalArgumentException("Invalid administrator credentials");
        }

        List<java.util.Map<String, Object>> credentials = jdbcTemplate.queryForList(
            """
            SELECT c.user_id, c.password_hash
            FROM log_access_credentials c
            JOIN users u ON u.user_id = c.user_id
            WHERE u.employee_id = ? AND u.is_active = 1
              AND EXISTS (
                  SELECT 1 FROM user_permissions up
                  JOIN permissions p ON p.permission_id = up.permission_id
                  WHERE up.user_id = u.user_id AND p.permission_name = 'Administrator'
              )
            FOR UPDATE
            """, employeeId.trim());

        if (credentials.size() != 1 || !passwordEncoder.matches(currentPassword,
                (String) credentials.get(0).get("password_hash"))) {
            throw new IllegalArgumentException("Invalid administrator credentials or current password");
        }
        String oldHash = (String) credentials.get(0).get("password_hash");
        if (passwordEncoder.matches(newPassword, oldHash)) {
            throw new IllegalArgumentException("Choose a different password from the current password");
        }
        int changed = jdbcTemplate.update(
            "UPDATE log_access_credentials SET password_hash = ? WHERE user_id = ?",
            passwordEncoder.encode(newPassword), credentials.get(0).get("user_id"));
        if (changed != 1) {
            throw new IllegalArgumentException("Password was not updated; try again");
        }
    }

    // Method requested by the integration team
    public boolean validate(
            int userID,
            String adminPassword) {

        return verifyPassword(userID, adminPassword);
    }
}
