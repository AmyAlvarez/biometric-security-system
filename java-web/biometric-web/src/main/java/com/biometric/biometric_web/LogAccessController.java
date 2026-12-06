
package com.biometric.biometric_web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class LogAccessController {

    private final AccessLogService accessLogService;
    private final JdbcTemplate jdbcTemplate;

    public LogAccessController(
            AccessLogService accessLogService,
            JdbcTemplate jdbcTemplate) {

        this.accessLogService = accessLogService;
        this.jdbcTemplate = jdbcTemplate;
    }

    // Display the additional password page
    @GetMapping("/logs/verify")
    public String showLogVerification() {
        return "logs-verify";
    }

    // Display logs only after both verification steps
    @GetMapping("/logs")
    public String showLogs(
            HttpServletRequest request,
            Model model) {

        // Get the existing website session.
        // Do not create a new session here.
        HttpSession session = request.getSession(false);

        if (session == null) {
            return "redirect:/logs/verify";
        }

        // These session values will be set by the
        // future secure facial-login and password flows.
        Object faceUserId = session.getAttribute(
            "faceAuthenticatedUserId"
        );

        Object logsVerifiedUserId = session.getAttribute(
            "logsPasswordVerifiedUserId"
        );

        // Both verification steps must refer
        // to the same employee.
        if (!(faceUserId instanceof Integer) ||
            !(logsVerifiedUserId instanceof Integer) ||
            !faceUserId.equals(logsVerifiedUserId)) {

            return "redirect:/logs/verify";
        }

        // Verify the employee is still active
        // and has Administrator permission.
        String permissionSql = """
            SELECT COUNT(*)
            FROM users u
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

        Integer authorized = jdbcTemplate.queryForObject(
            permissionSql,
            Integer.class,
            faceUserId
        );

        if (authorized == null || authorized == 0) {
            return "redirect:/logs/verify";
        }

        // Retrieve actual records from MySQL.
        model.addAttribute(
            "logs",
            accessLogService.getRecentLogs()
        );

        return "logs";
    }
}
