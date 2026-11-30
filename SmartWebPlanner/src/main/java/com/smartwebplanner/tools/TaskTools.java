package com.smartwebplanner.tools;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.smartwebplanner.db.Db;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.Statement;
import java.sql.Types;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Task data access: the get_tasks, create_tasks, update_task and delete_task agent tools. */
public final class TaskTools {

    private static final Set<String> STATUS_FILTERS = Set.of("open", "todo", "in_progress", "done", "all");
    private static final String COLUMNS =
        "task_id, title, deadline, estimate_minutes, priority, status, notes, recurrence_id";
    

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
        String frequency = args.optEnum("frequency", Recurrence.FREQUENCIES, null);
        String repeatUntil = args.str("repeat_until");
        Set<DayOfWeek> days = Recurrence.parseDays(args.optStr("days", 100, null));

        if (frequency != null){
            return createRecurringTask(
                userId,
                title,
                deadline,
                estimate,
                priority,
                notes,
                frequency,
                repeatUntil,
                days
            );
        }
        
        if (repeatUntil != null || days != null){
            throw ToolError.badRequest("repeat_until and days require a recurrence frequency");
        }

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
    
    
    private static JsonObject createRecurringTask(
            int userId,
            String title,
            LocalDateTime deadline,
            Integer estimate,
            String priority,
            String notes,
            String frequency,
            String repeatUntilValue,
            Set<DayOfWeek> days) throws ToolError{
        
        // Validate recurrence parameters
        LocalDate repeatUntil = Recurrence.parseEndDate(deadline, repeatUntilValue);
        
        List<LocalDateTime> deadlines = Recurrence.generate(deadline, frequency, repeatUntil, days);
        
        String recurrenceSql = 
                "INSERT INTO recurring_tasks "
                + "(user_id, frequency, first_deadline, repeat_until) "
                + "VALUES (?, ?, ?, ?)"; 
        
        String taskSql = 
                "INSERT INTO tasks "
                + "(user_id, title, deadline, estimate_minutes, "
                + "priority, notes, recurrence_id) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?)";
        
        try (Connection c = Db.connect()){
            c.setAutoCommit(false);
            
            try{
                int recurrenceId;
                
                // Insert recurrence rule
                try (PreparedStatement ps = c.prepareStatement(recurrenceSql, Statement.RETURN_GENERATED_KEYS)){
                    ps.setInt(1, userId);
                    ps.setString(2, frequency);
                    ps.setObject(3, deadlines.get(0)); // with days, may be later than deadline
                    ps.setObject(4, repeatUntil);
                    
                    ps.executeUpdate(); 
                    
                    try (ResultSet keys = ps.getGeneratedKeys()){
                        if (!keys.next()){
                            throw new SQLException("No recurrence ID returned.");
                        }
                        
                        recurrenceId = keys.getInt(1);
                    }
                }
                JsonArray tasks = new JsonArray(); 
                
                // Create each individual occurence
                try (PreparedStatement ps = c.prepareStatement(taskSql, Statement.RETURN_GENERATED_KEYS)){
                    for (LocalDateTime occurrence : deadlines){
                        ps.setInt(1, userId);
                        ps.setString(2, title);
                        ps.setObject(3, occurrence);
                        
                        if (estimate == null){
                            ps.setNull(4, Types.INTEGER);
                        } else {
                            ps.setInt(4, estimate);
                        }
                        
                        ps.setString(5, priority);
                        ps.setString(6, notes);
                        ps.setInt(7, recurrenceId);
                        
                        ps.executeUpdate();
                        
                        try (ResultSet keys = ps.getGeneratedKeys()){
                            if (!keys.next()){
                                throw new SQLException("No task ID returned.");
                            }
                            
                            JsonObject task = new JsonObject(); 
                            
                            task.addProperty("task_id", keys.getInt(1));
                            task.addProperty("title", title);
                            task.addProperty("deadline", Args.format(occurrence));
                            task.addProperty("estimate_minutes", estimate);
                            task.addProperty("priority", priority);
                            task.addProperty("status","todo"); 
                            task.addProperty("notes", notes);
                            task.addProperty("recurrence_id", recurrenceId);
                            
                            tasks.add(task);
                        }
                    }
                }
                
                JsonObject out = ToolResult.success();
                
                out.addProperty("recurrence_id", recurrenceId);
                out.addProperty("frequency", frequency); 
                out.addProperty("repeat_until", repeatUntil.toString());
                out.addProperty("count", tasks.size());
                out.add("tasks", tasks);
                
                c.commit();
                
                return out;
            } catch (SQLException | RuntimeException e){
                try{
                    c.rollback();
                } catch (SQLException rollbackError){
                    e.addSuppressed(rollbackError);
                }
                
                throw e;
            }
        } catch (SQLException e){
            throw ToolError.database(e);
        }
    }

    private static final Set<String> STATUSES = Set.of("todo", "in_progress", "done");

    /**
     * update_task (agent tool): change only the fields given.
     * status and deadline always apply to this task alone. With
     * apply_to_series on a recurring task, title, estimate_minutes, priority
     * and notes apply to every task in the series; that case is irreversible
     * and needs the user's confirmation first (see describeSeriesUpdate).
     * The response includes "previous": the task before the change.
     */
    public static JsonObject updateTask(int userId, Args args) throws ToolError {
        int taskId = EventTools.requiredId(args, "task_id");
        Map<String, Object> own = new LinkedHashMap<>();    // this task only
        Map<String, Object> shared = new LinkedHashMap<>(); // whole series when apply_to_series
        String status = args.optEnum("status", STATUSES, null);
        if (status != null) own.put("status", status);
        LocalDateTime deadline = args.optTime("deadline");
        if (deadline != null) own.put("deadline", deadline);
        String title = args.optStr("title", 100, null);
        if (title != null) shared.put("title", title);
        Integer estimate = args.optInt("estimate_minutes", 1, 6000);
        if (estimate != null) shared.put("estimate_minutes", estimate);
        String priority = args.optEnum("priority", Args.PRIORITIES, null);
        if (priority != null) shared.put("priority", priority);
        String notes = args.optStr("notes", 500, null);
        if (notes != null) shared.put("notes", notes);
        if (own.isEmpty() && shared.isEmpty()) {
            throw ToolError.badRequest("Nothing to change: give at least one of title, deadline, "
                + "estimate_minutes, priority, status, notes.");
        }

        try (Connection c = Db.connect()) {
            c.setAutoCommit(false);
            try {
                JsonObject previous = loadTask(c, userId, taskId);
                boolean wholeSeries = args.optBool("apply_to_series") && !previous.get("recurrence_id").isJsonNull();

                int updated = 0;
                if (wholeSeries && !shared.isEmpty()) {
                    updated = update(c, shared, "recurrence_id = ? AND user_id = ?",
                        previous.get("recurrence_id").getAsInt(), userId);
                } else {
                    own.putAll(shared);
                }
                if (!own.isEmpty()) {
                    int n = update(c, own, "task_id = ? AND user_id = ?", taskId, userId);
                    updated = Math.max(updated, n);
                }

                JsonObject out = ToolResult.success();
                out.add("task", loadTask(c, userId, taskId));
                out.add("previous", previous);
                out.addProperty("updated", updated);
                c.commit();
                return out;
            } catch (SQLException | ToolError | RuntimeException e) {
                c.rollback();
                throw e;
            }
        } catch (SQLIntegrityConstraintViolationException e) {
            // uq_task_occurrence: two tasks of one series with the same deadline.
            throw new ToolError(409, "Another task in this series already has that deadline.");
        } catch (SQLException e) {
            throw ToolError.database(e);
        }
    }

    /** update_task's confirmation check: changing a whole series is irreversible. */
    public static String describeSeriesUpdate(int userId, Args args) throws ToolError {
        if (!args.optBool("apply_to_series")) return null;
        List<String> changes = new ArrayList<>();
        if (args.str("title") != null) changes.add("rename to \"" + args.str("title") + "\"");
        if (args.str("estimate_minutes") != null) changes.add("estimate " + args.str("estimate_minutes") + " min");
        if (args.str("priority") != null) changes.add("priority " + args.str("priority"));
        if (args.str("notes") != null) changes.add("notes \"" + args.str("notes") + "\"");
        if (changes.isEmpty()) return null; // only status/deadline: they never apply to the series

        int taskId = EventTools.requiredId(args, "task_id");
        JsonObject task;
        try (Connection c = Db.connect()) {
            task = loadTask(c, userId, taskId);
        } catch (SQLException e) {
            throw ToolError.database(e);
        }
        if (task.get("recurrence_id").isJsonNull()) return null; // not a series: a normal, reversible edit
        int count = EventTools.countWhere("SELECT COUNT(*) FROM tasks WHERE recurrence_id = ? AND user_id = ?",
            task.get("recurrence_id").getAsInt(), userId);
        return "Change all " + count + " tasks of the series \"" + task.get("title").getAsString() + "\": "
            + String.join(", ", changes) + ". Changes made to individual tasks are overwritten.";
    }

    /**
     * delete_task (agent tool): delete one task, or with apply_to_series every
     * task of its recurring series (and the series rule). Calendar blocks
     * scheduled for the tasks stay, unlinked (events.task_id ON DELETE SET
     * NULL). Always confirmed by the user first (see describeDelete).
     */
    public static JsonObject deleteTask(int userId, Args args) throws ToolError {
        int taskId = EventTools.requiredId(args, "task_id");
        try (Connection c = Db.connect()) {
            c.setAutoCommit(false);
            try {
                JsonObject previous = loadTask(c, userId, taskId);
                boolean wholeSeries = args.optBool("apply_to_series") && !previous.get("recurrence_id").isJsonNull();
                int deleted;
                if (wholeSeries) {
                    int recurrenceId = previous.get("recurrence_id").getAsInt();
                    deleted = delete(c, "DELETE FROM tasks WHERE recurrence_id = ? AND user_id = ?", recurrenceId, userId);
                    delete(c, "DELETE FROM recurring_tasks WHERE recurrence_id = ? AND user_id = ?", recurrenceId, userId);
                } else {
                    deleted = delete(c, "DELETE FROM tasks WHERE task_id = ? AND user_id = ?", taskId, userId);
                }
                c.commit();
                JsonObject out = ToolResult.success();
                out.addProperty("deleted", deleted);
                out.add("previous", previous);
                return out;
            } catch (SQLException | ToolError | RuntimeException e) {
                c.rollback();
                throw e;
            }
        } catch (SQLException e) {
            throw ToolError.database(e);
        }
    }

    /** delete_task's confirmation check: deleting is always irreversible. */
    public static String describeDelete(int userId, Args args) throws ToolError {
        int taskId = EventTools.requiredId(args, "task_id");
        JsonObject task;
        try (Connection c = Db.connect()) {
            task = loadTask(c, userId, taskId);
        } catch (SQLException e) {
            throw ToolError.database(e);
        }
        String title = task.get("title").getAsString();
        boolean wholeSeries = args.optBool("apply_to_series") && !task.get("recurrence_id").isJsonNull();

        String what;
        int linked;
        if (wholeSeries) {
            int recurrenceId = task.get("recurrence_id").getAsInt();
            int count = EventTools.countWhere("SELECT COUNT(*) FROM tasks WHERE recurrence_id = ? AND user_id = ?",
                recurrenceId, userId);
            what = "Delete all " + count + " tasks of the series \"" + title + "\".";
            linked = EventTools.countWhere("SELECT COUNT(*) FROM events e JOIN tasks t ON t.task_id = e.task_id "
                + "WHERE t.recurrence_id = ? AND e.user_id = ?", recurrenceId, userId);
        } else {
            JsonElement deadline = task.get("deadline");
            what = "Delete the task \"" + title + "\""
                + (deadline.isJsonNull() ? "" : " (due " + deadline.getAsString().replace('T', ' ') + ")") + ".";
            linked = EventTools.countWhere("SELECT COUNT(*) FROM events WHERE task_id = ? AND user_id = ?", taskId, userId);
        }
        if (linked > 0) {
            what += " " + linked + " calendar block" + (linked == 1 ? "" : "s")
                + " scheduled for it will stay on the calendar, no longer linked to a task.";
        }
        return what;
    }

    private static int delete(Connection c, String sql, int a, int b) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, a);
            ps.setInt(2, b);
            return ps.executeUpdate();
        }
    }

    private static JsonObject loadTask(Connection c, int userId, int taskId) throws SQLException, ToolError {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT " + COLUMNS + " FROM tasks WHERE task_id = ? AND user_id = ?")) {
            ps.setInt(1, taskId);
            ps.setInt(2, userId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) throw new ToolError(404, "No task with task_id " + taskId + ".");
                return toJson(rs);
            }
        }
    }

    /** UPDATE tasks SET <fields> WHERE <where> with two int parameters. Column names come from code, never input. */
    private static int update(Connection c, Map<String, Object> fields, String where, int a, int b) throws SQLException {
        String set = String.join(", ", fields.keySet().stream().map(k -> k + " = ?").toList());
        try (PreparedStatement ps = c.prepareStatement("UPDATE tasks SET " + set + " WHERE " + where)) {
            int i = 1;
            for (Object v : fields.values()) ps.setObject(i++, v);
            ps.setInt(i++, a);
            ps.setInt(i, b);
            return ps.executeUpdate();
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
        int recurrenceId = rs.getInt("recurrence_id");
        t.addProperty("recurrence_id", rs.wasNull() ? null : recurrenceId);
        return t;
    }
}
