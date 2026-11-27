package com.smartwebplanner.auth;

import com.smartwebplanner.tools.ToolError;

import java.util.regex.Pattern;

/** What a new account's username and password must look like. */
public class CredentialRules {

    public static final int USERNAME_MIN = 3;
    public static final int USERNAME_MAX = 50;   // users.username VARCHAR(50)
    public static final int PASSWORD_MIN = 8;
    public static final int PASSWORD_MAX = 200;

    private static final Pattern USERNAME = Pattern.compile("^[A-Za-z0-9_.-]+$");

    public void checkUsername(String username) throws ToolError {
        if (username == null || username.length() < USERNAME_MIN || username.length() > USERNAME_MAX) {
            throw ToolError.badRequest(
                "Username must be " + USERNAME_MIN + " to " + USERNAME_MAX + " characters.");
        }
        if (!USERNAME.matcher(username).matches()) {
            throw ToolError.badRequest(
                "Username can only use letters, numbers, and the characters _ . -");
        }
    }

    public void checkPassword(String password) throws ToolError {
        if (password == null || password.length() < PASSWORD_MIN) {
            throw ToolError.badRequest("Password must be at least " + PASSWORD_MIN + " characters.");
        }
        if (password.length() > PASSWORD_MAX) {
            throw ToolError.badRequest("Password must be at most " + PASSWORD_MAX + " characters.");
        }
    }
}
