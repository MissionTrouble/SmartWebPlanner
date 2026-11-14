package com.smartwebplanner.tools;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.smartwebplanner.db.Db;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;

/** Reads and writes the agent_log table. */
public final class AgentLog {

    private AgentLog() {}

    /**
     * Record one tool call. A logging failure is reported on stderr but never
     * fails the tool call itself.
     */
    public static void write(int userId, String toolName, String input, String output, boolean success) {
        Connection c = null;
        PreparedStatement ps = null;
        try {
            c = Db.connect();
            ps = c.prepareStatement(
                "INSERT INTO agent_log (user_id, tool_name, input, output, success) VALUES (?, ?, ?, ?, ?)");
            ps.setInt(1, userId);
            ps.setString(2, truncate(toolName, 50));
            ps.setString(3, truncate(input, 60000));
            ps.setString(4, truncate(output, 60000));
            ps.setBoolean(5, success);
            ps.executeUpdate();
        } catch (SQLException e) {
            System.err.println("[agent_log] could not log " + toolName + ": " + e);
        } finally {
            Db.close(ps, c);
        }
    }

    /** The user's most recent log rows, newest first. */
    public static JsonArray recent(int userId, int limit) throws ToolError {
        Connection c = null;
        PreparedStatement ps = null;
        ResultSet rs = null;
        try {
            c = Db.connect();
            ps = c.prepareStatement(
                "SELECT log_id, tool_name, input, output, success, `timestamp` FROM agent_log "
                + "WHERE user_id = ? ORDER BY log_id DESC LIMIT ?");
            ps.setInt(1, userId);
            ps.setInt(2, limit);
            rs = ps.executeQuery();
            JsonArray rows = new JsonArray();
            while (rs.next()) {
                JsonObject row = new JsonObject();
                row.addProperty("log_id", rs.getLong("log_id"));
                row.addProperty("tool_name", rs.getString("tool_name"));
                row.addProperty("input", rs.getString("input"));
                row.addProperty("output", rs.getString("output"));
                row.addProperty("success", rs.getBoolean("success"));
                Timestamp ts = rs.getTimestamp("timestamp");
                row.addProperty("timestamp", ts == null ? null : Args.format(ts.toLocalDateTime()));
                rows.add(row);
            }
            return rows;
        } catch (SQLException e) {
            throw ToolError.database(e);
        } finally {
            Db.close(rs, ps, c);
        }
    }

    private static String truncate(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
