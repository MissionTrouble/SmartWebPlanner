package com.smartwebplanner.tools;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.smartwebplanner.db.Db;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.LocalDateTime;
import java.util.Set;

/** Task data access: the get_tasks and create_tasks agent tools. */
public final class TaskTools {

    private static final Set<String> STATUS_FILTERS = Set.of("open", "todo", "in_progress", "done", "all");
    private static final String COLUMNS =
        "task_id, title, deadline, estimate_minutes, priority, status, notes";

    private TaskTools() {}

    /** get_tasks: the user's tasks ordered by deadline. Optional status filter (default "open"). */
    public static JsonObject getTasks(int userId, Args args) throws ToolError {
        // Validate before touching the database.
        String status = args.optEnum("status", STATUS_FILTERS, "open");

        String sql = "SELECT " + COLUMNS + " FROM tasks WHERE user_id = ?";
        boolean filterByStatus = !status.equals("open") && !status.equals("all");
        if (status.equals("open")) sql += " AND status <> 'done'";
        if (filterByStatus) sql += " AND status = ?";
        sql += " ORDER BY deadline IS NULL, deadline, task_id";

        Connection c = null;
        PreparedStatement ps = null;
        ResultSet rs = null;
        try {
            c = Db.connect();
            ps = c.prepareStatement(sql);
            ps.setInt(1, userId);
            if (filterByStatus) ps.setString(2, status);
            rs = ps.executeQuery();
            JsonArray tasks = new JsonArray();
            while (rs.next()) tasks.add(toJson(rs));

            JsonObject out = ToolResult.success();
            out.addProperty("count", tasks.size());
            out.add("tasks", tasks);
            return out;
        } catch (SQLException e) {
            throw ToolError.database(e);
        } finally {
            Db.close(rs, ps, c);
        }
    }

    /** create_tasks: add one task (title required; deadline, estimate, priority, notes optional). */
    public static JsonObject createTask(int userId, Args args) throws ToolError {
        String title = args.requiredStr("title", 100);
        LocalDateTime deadline = args.optTime("deadline");
        Integer estimate = args.optInt("estimate_minutes", 1, 6000);
        String priority = args.optEnum("priority", Args.PRIORITIES, "");
        String notes = args.optStr("notes", 500, "");

        Connection c = null;
        PreparedStatement insert = null;
        PreparedStatement select = null;
        ResultSet keys = null;
        ResultSet rs = null;
        try {
            c = Db.connect();
            insert = c.prepareStatement(
                "INSERT INTO tasks (user_id, title, deadline, estimate_minutes, priority, notes) "
                    + "VALUES (?, ?, ?, ?, ?, ?)",
                Statement.RETURN_GENERATED_KEYS);
            insert.setInt(1, userId);
            insert.setString(2, title);
            if (deadline == null) insert.setNull(3, Types.TIMESTAMP); else insert.setObject(3, deadline);
            if (estimate == null) insert.setNull(4, Types.INTEGER); else insert.setInt(4, estimate);
            insert.setString(5, priority);
            insert.setString(6, notes);
            insert.executeUpdate();

            keys = insert.getGeneratedKeys();
            if (!keys.next()) throw new SQLException("No id returned for new task");
            int taskId = keys.getInt(1);

            select = c.prepareStatement("SELECT " + COLUMNS + " FROM tasks WHERE task_id = ?");
            select.setInt(1, taskId);
            rs = select.executeQuery();
            rs.next();

            JsonObject out = ToolResult.success();
            out.add("task", toJson(rs));
            return out;
        } catch (SQLException e) {
            throw ToolError.database(e);
        } finally {
            Db.close(rs, select, keys, insert, c);
        }
    }

    private static JsonObject toJson(ResultSet rs) throws SQLException {
        JsonObject t = new JsonObject();
        t.addProperty("task_id", rs.getInt("task_id"));
        t.addProperty("title", rs.getString("title"));
        t.addProperty("deadline", Args.format(rs.getObject("deadline", LocalDateTime.class)));
        int est = rs.getInt("estimate_minutes");
        t.addProperty("estimate_minutes", rs.wasNull() ? null : est);
        t.addProperty("priority", rs.getString("priority"));
        t.addProperty("status", rs.getString("status"));
        t.addProperty("notes", rs.getString("notes"));
        return t;
    }
}
