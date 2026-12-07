
package com.biometric.biometric_web;

import java.util.List;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserService {

    private final JdbcTemplate jdbcTemplate;

    public UserService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    // New employees start active, without permissions, face enrollment, or admin credentials.
    @Transactional
    public void addUser(String firstName, String lastName, String email, String employeeId) {
        firstName = requiredText(firstName, "First name", 50);
        lastName = requiredText(lastName, "Last name", 50);
        email = requiredText(email, "Email", 100);
        employeeId = requiredText(employeeId, "Employee ID", 20);
        validateEmployeeId(employeeId);
        if (!email.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")) {
            throw new IllegalArgumentException("Enter a valid email address");
        }

        try {
            jdbcTemplate.update(
                """
                INSERT INTO users (first_name, last_name, email, employee_id, is_active)
                VALUES (?, ?, ?, ?, 1)
                """,
                firstName, lastName, email, employeeId
            );
        } catch (DuplicateKeyException error) {
            throw new DuplicateEmployeeException("Employee ID or email is already in use", error);
        }
    }

    // The internal user ID remains stable when the displayed employee ID changes.
    @Transactional
    public boolean editEmployee(int userId, String firstName, String lastName, String employeeId) {
        firstName = requiredText(firstName, "First name", 50);
        lastName = requiredText(lastName, "Last name", 50);
        if (employeeId != null) {
            employeeId = requiredText(employeeId, "Employee ID", 20);
            validateEmployeeId(employeeId);
        }

        // Lock the active employee row until this transaction finishes so the check and edit stay together.
        List<Integer> matches = jdbcTemplate.queryForList("""
            SELECT user_id FROM users WHERE user_id = ? AND is_active = 1 FOR UPDATE
            """, Integer.class, userId);
        if (matches.isEmpty()) {
            return false;
        }

        // A null employee ID means the caller is changing only the names. COALESCE preserves the stored ID.
        try {
            jdbcTemplate.update("""
                UPDATE users
                SET first_name = ?, last_name = ?, employee_id = COALESCE(?, employee_id)
                WHERE user_id = ?
                """, firstName, lastName, employeeId, userId);
        } catch (DuplicateKeyException error) {
            throw new DuplicateEmployeeException("Employee ID is already in use", error);
        }
        return true;
    }

    // The internal API can return a conflict while older callers still catch IllegalArgumentException.
    static final class DuplicateEmployeeException extends IllegalArgumentException {
        DuplicateEmployeeException(String message, DuplicateKeyException cause) {
            super(message, cause);
        }
    }

    private static String requiredText(String value, String label, int maxLength) {
        if (value == null || value.isBlank() || value.trim().length() > maxLength) {
            throw new IllegalArgumentException(label + " is required and must be at most "
                + maxLength + " characters");
        }
        return value.trim();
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
