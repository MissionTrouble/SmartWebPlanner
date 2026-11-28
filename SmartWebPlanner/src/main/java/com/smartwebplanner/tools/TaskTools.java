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

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/** Task data access: the get_tasks and create_tasks agent tools. */
public final class TaskTools {

    private static final Set<String> STATUS_FILTERS = Set.of("open", "todo", "in_progress", "done", "all");
    private static final String COLUMNS =
        "task_id, title, deadline, estimate_minutes, priority, status, notes, recurrence_id";
    private static final Set<String> FREQUENCIES = Set.of("daily", "weekly", "biweekly", "monthly"); 
    private static final int MAX_OCCURENCES = 366; 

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
        String frequency = args.optEnum("frequency", FREQUENCIES, null); 
        String repeatUntil = args.str("repeat_until"); 
        
        if (frequency != null){
            return createRecurringTask(
                userId,
                title,
                deadline,
                estimate,
                priority,
                notes,
                frequency,
                repeatUntil
            );
        }
        
        if (repeatUntil != null){
            throw ToolError.badRequest("repeat_until requires a recurrence frequency");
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
    
    private static List<LocalDateTime> generateDeadlines(
            LocalDateTime firstDeadline, 
            String frequency,
            LocalDate repeatUntil) throws ToolError{
        
        List<LocalDateTime> deadlines = new ArrayList<>(); 
        
        for (int i = 0; ; i++){
            LocalDateTime current = switch(frequency){
                case "daily" -> firstDeadline.plusDays(i);
                case "weekly" -> firstDeadline.plusWeeks(i);
                case "biweekly" -> firstDeadline.plusWeeks(2L * i); 
                case "monthly" -> firstDeadline.plusMonths(i);
                default -> throw ToolError.badRequest("Invalid recurrence frequency.");
            };
            
            if (current.toLocalDate().isAfter(repeatUntil)){
                break;
            }
            
            if (deadlines.size() >= MAX_OCCURENCES){
                throw ToolError.badRequest("A recurring task cannot exceed " + MAX_OCCURENCES + " occurences.");
            }
            
            deadlines.add(current); 
        }
        
        return deadlines;
    }
    
    private static JsonObject createRecurringTask(
            int userId,
            String title,
            LocalDateTime deadline,
            Integer estimate,
            String priority,
            String notes,
            String frequency,
            String repeatUntilValue) throws ToolError{
        
        // Validate recurrence parameters
        if (deadline == null){
            throw ToolError.badRequest("Recurring tasks require a deadline.");
        }
        
        if (repeatUntilValue == null){
            throw ToolError.badRequest("Recurring tasks require a repeat_until date.");
        }
        
        LocalDate repeatUntil;
        
        try{
            repeatUntil = LocalDate.parse(repeatUntilValue);
        } catch (DateTimeParseException e) {
            throw ToolError.badRequest("repeat_untill must use YYYY-MM-DD format.");
        }
        
        if (repeatUntil.isBefore(deadline.toLocalDate())){
            throw ToolError.badRequest("repeat_until cannot be before the first deadline.");
        }
        
        List<LocalDateTime> deadlines = generateDeadlines(deadline, frequency, repeatUntil);
        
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
                    ps.setObject(3, deadline);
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
