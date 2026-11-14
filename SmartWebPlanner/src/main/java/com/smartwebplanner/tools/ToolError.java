package com.smartwebplanner.tools;

import java.sql.SQLException;

/**
 * A tool call that failed. The message is shown to the user (or the model),
 * and status is the HTTP status the REST endpoint responds with.
 */
public class ToolError extends Exception {

    private final int status;

    public ToolError(int status, String message) {
        super(message);
        this.status = status;
    }

    public int status() {
        return status;
    }

    public static ToolError badRequest(String message) {
        return new ToolError(400, message);
    }

    /** Log the real cause server-side; give the client a generic message. */
    public static ToolError database(SQLException e) {
        System.err.println("[db] " + e);
        return new ToolError(500, "Database error. Please try again.");
    }
}
