
package com.biometric.biometric_web;

import java.io.Console;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.Arrays;

import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

public class LogPasswordSetup {

    public static void main(String[] args) {

        Console console = System.console();

        if (console == null) {
            System.err.println(
                "Run this tool directly from a terminal."
            );
            return;
        }

        String host = System.getenv("DB_HOST");
        String port = System.getenv("DB_PORT");
        String database = System.getenv("DB_NAME");
        String dbUser = System.getenv("DB_USER");
        String dbPassword = System.getenv("DB_PASSWORD");

        if (host == null || database == null ||
            dbUser == null || dbPassword == null) {

            System.err.println(
                "Database environment settings are missing."
            );
            return;
        }

        if (port == null || port.isBlank()) {
            port = "3306";
        }

        String employeeId = console.readLine(
            "Administrator Employee ID: "
        );
        if (employeeId == null || employeeId.isBlank()) {
            System.err.println("Administrator employee ID is required.");
            return;
        }
        employeeId = employeeId.trim();

        char[] password = console.readPassword(
            "Create Access Logs password: "
        );

        char[] confirmation = console.readPassword(
            "Confirm password: "
        );

        if (password == null || confirmation == null) {
            System.err.println("Password input cancelled.");
            if (password != null) Arrays.fill(password, '\0');
            if (confirmation != null) Arrays.fill(confirmation, '\0');
            return;
        }

        try {
            LogAccessPasswordService.validateNewPassword(new String(password));
            if (!Arrays.equals(password, confirmation)) {
                throw new IllegalArgumentException("Passwords must match.");
            }
        } catch (IllegalArgumentException error) {
            System.err.println(error.getMessage());
            Arrays.fill(password, '\0');
            Arrays.fill(confirmation, '\0');
            return;
        }

        String hash = new BCryptPasswordEncoder(12)
            .encode(new String(password));

        Arrays.fill(password, '\0');
        Arrays.fill(confirmation, '\0');

        String url = "jdbc:mysql://" + host + ":" +
            port + "/" + database;

        String findAdmin = """
            SELECT u.user_id
            FROM users u
            WHERE u.employee_id = ?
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

        String savePassword = """
            INSERT INTO log_access_credentials
                (user_id, password_hash)
            VALUES (?, ?)
            ON DUPLICATE KEY UPDATE
                password_hash = ?
            """;

        try (Connection connection =
                 DriverManager.getConnection(
                     url, dbUser, dbPassword
                 )) {

            Integer userId = null;

            try (PreparedStatement statement =
                     connection.prepareStatement(findAdmin)) {

                statement.setString(1, employeeId);

                try (ResultSet result =
                         statement.executeQuery()) {

                    if (result.next()) {
                        userId = result.getInt("user_id");
                    }
                }
            }

            if (userId == null) {
                System.err.println(
                    "Active Administrator employee not found."
                );
                return;
            }

            try (PreparedStatement statement =
                     connection.prepareStatement(savePassword)) {

                statement.setInt(1, userId);
                statement.setString(2, hash);
                statement.setString(3, hash);

                statement.executeUpdate();
            }

            System.out.println(
                "Access Logs password saved securely."
            );

        } catch (Exception error) {
            System.err.println(
                "Password setup failed. Check the database connection."
            );
        }
    }
}

