
package com.biometric.biometric_web;

import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.jdbc.core.JdbcTemplate;

@Controller
public class DashboardController {

    private final JdbcTemplate jdbcTemplate;

    public DashboardController(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @GetMapping("/")
    public String showDashboard(Model model) {

        // Count registered employees
        Integer totalUsers = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM users",
            Integer.class
        );

        // Count active employees
        Integer activeUsers = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM users WHERE is_active = 1",
            Integer.class
        );

        // Count authentication logs
        Integer totalLogs = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM access_logs",
            Integer.class
        );

        // Retrieve employees and their assigned permissions
        String usersSql = """
            SELECT
                u.employee_id,
                CONCAT(u.first_name, ' ', u.last_name)
                    AS full_name,
                u.email,
                COALESCE(
                    (
                        SELECT GROUP_CONCAT(
                            p.permission_name
                            ORDER BY p.permission_name
                            SEPARATOR ', '
                        )
                        FROM user_permissions up
                        JOIN permissions p
                            ON up.permission_id = p.permission_id
                        WHERE up.user_id = u.user_id
                    ),
                    'No Access'
                ) AS access_level,
                CASE
                    WHEN u.is_active = 1 THEN 'Active'
                    ELSE 'Inactive'
                END AS status
            FROM users u
            ORDER BY u.user_id
            """;

        List<Map<String, Object>> users =
            jdbcTemplate.queryForList(usersSql);

        // Send the information to the HTML dashboard
        model.addAttribute("totalUsers", totalUsers);
        model.addAttribute("activeUsers", activeUsers);
        model.addAttribute("totalLogs", totalLogs);
        model.addAttribute("users", users);

        return "dashboard";
    }
}
