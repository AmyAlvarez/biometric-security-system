
package com.biometric.biometric_web;

import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserService {

    private final JdbcTemplate jdbcTemplate;

    public UserService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    // Returns all employees and their IDs.
    public String[] getUsers() {

        List<String> users = jdbcTemplate.query(
            """
            SELECT user_id, employee_id,
                   first_name, last_name
            FROM users
            ORDER BY user_id
            """,
            (rs, rowNum) ->
                rs.getInt("user_id") + " | " +
                rs.getString("employee_id") + " | " +
                rs.getString("first_name") + " " +
                rs.getString("last_name")
        );

        return users.toArray(new String[0]);
    }

    // Updates the employee ID, such as EMP004.
    // Does not change the internal database user_id.
    @Transactional
    public void updateUserID(
            String oldID,
            String newID) {

        validateEmployeeId(oldID);
        validateEmployeeId(newID);

        List<Integer> matches = jdbcTemplate.queryForList(
            """
            SELECT user_id
            FROM users
            WHERE employee_id = ?
            FOR UPDATE
            """,
            Integer.class,
            oldID
        );

        if (matches.size() != 1) {
            throw new IllegalArgumentException(
                "Employee ID not found or ambiguous"
            );
        }

        jdbcTemplate.update(
            """
            UPDATE users
            SET employee_id = ?
            WHERE user_id = ?
            """,
            newID,
            matches.get(0)
        );
    }

    // Updates an employee's full name.
    @Transactional
    public void updateUser(
            String oldName,
            String newName) {

        if (oldName == null || oldName.isBlank() ||
            newName == null || newName.isBlank()) {

            throw new IllegalArgumentException(
                "Both names are required"
            );
        }

        String normalizedOldName =
            oldName.trim().replaceAll("\\s+", " ");

        String[] nameParts =
            newName.trim().split("\\s+", 2);

        if (nameParts.length != 2 ||
            nameParts[0].length() > 50 ||
            nameParts[1].length() > 50) {

            throw new IllegalArgumentException(
                "Enter a first and last name, " +
                "each no longer than 50 characters"
            );
        }

        List<Integer> matches = jdbcTemplate.queryForList(
            """
            SELECT user_id
            FROM users
            WHERE CONCAT(first_name, ' ', last_name) = ?
            FOR UPDATE
            """,
            Integer.class,
            normalizedOldName
        );

        if (matches.size() != 1) {
            throw new IllegalArgumentException(
                "Employee not found or name is ambiguous"
            );
        }

        jdbcTemplate.update(
            """
            UPDATE users
            SET first_name = ?,
                last_name = ?
            WHERE user_id = ?
            """,
            nameParts[0],
            nameParts[1],
            matches.get(0)
        );
    }

    private void validateEmployeeId(String employeeId) {

        if (employeeId == null ||
            !employeeId.matches("[A-Za-z0-9_-]{1,20}")) {

            throw new IllegalArgumentException(
                "Invalid employee ID"
            );
        }
    }
}
