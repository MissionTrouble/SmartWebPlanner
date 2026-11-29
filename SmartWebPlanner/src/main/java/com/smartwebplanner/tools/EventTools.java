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
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * Calendar event data access.
 *   Agent tools: get_availability, create_event (time block with conflict check)
 *   Calendar UI: listEvents, updateEvent, deleteEvent
 */
public final class EventTools {

    private static final String SELECT_EVENTS =
        "SELECT e.event_id, e.title, e.start_time, e.end_time, e.priority, e.notes, e.locked, "
            + "e.task_id, e.category_id, e.recurrence_id, c.name AS category, c.color "
            + "FROM events e JOIN categories c ON c.category_id = e.category_id ";

    private EventTools() {}

    /** Calendar UI: events overlapping [start, end). Defaults to the next 7 days. */
    public static JsonObject listEvents(int userId, Args args) throws ToolError {
        LocalDateTime start = args.optTime("start");
        LocalDateTime end = args.optTime("end");
        if (start == null) start = LocalDate.now().atStartOfDay();
        if (end == null) end = start.plusDays(7);
        if (!end.isAfter(start)) throw ToolError.badRequest("end must be after start.");
        if (Duration.between(start, end).toDays() > 62) {
            throw ToolError.badRequest("The range can be at most 62 days.");
        }

        Connection c = null;
        PreparedStatement ps = null;
        ResultSet rs = null;
        try {
            c = Db.connect();
            ps = c.prepareStatement(SELECT_EVENTS
                + "WHERE e.user_id = ? AND e.start_time < ? AND e.end_time > ? ORDER BY e.start_time");
            ps.setInt(1, userId);
            ps.setObject(2, end);
            ps.setObject(3, start);
            rs = ps.executeQuery();
            JsonArray events = new JsonArray();
            while (rs.next()) events.add(toJson(rs));

            JsonObject out = ToolResult.success();
            out.addProperty("start", Args.format(start));
            out.addProperty("end", Args.format(end));
            out.addProperty("count", events.size());
            out.add("events", events);
            return out;
        } catch (SQLException e) {
            throw ToolError.database(e);
        } finally {
            Db.close(rs, ps, c);
        }
    }

    /**
     * get_availability: the user's busy blocks and the free slots between them,
     * within waking hours (day_start_hour to day_end_hour, default 08-22).
     * Defaults to now through the next 7 days.
     */
    public static JsonObject getAvailability(int userId, Args args) throws ToolError {
        LocalDateTime start = args.optTime("start");
        LocalDateTime end = args.optTime("end");
        if (start == null) {
            // Now, rounded up to the next quarter hour.
            LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.MINUTES);
            start = now.plusMinutes((15 - now.getMinute() % 15) % 15);
        }
        if (end == null) end = start.toLocalDate().plusDays(7).atStartOfDay();
        if (!end.isAfter(start)) throw ToolError.badRequest("end must be after start.");
        if (Duration.between(start, end).toDays() > 14) {
            throw ToolError.badRequest("The range can be at most 14 days.");
        }
        int minMinutes = args.optInt("min_minutes", 15, 1440, 30);
        int dayStart = args.optInt("day_start_hour", 0, 23, 8);
        int dayEnd = args.optInt("day_end_hour", 1, 24, 22);
        if (dayEnd <= dayStart) throw ToolError.badRequest("day_end_hour must be after day_start_hour.");

        List<LocalDateTime[]> busyTimes = new ArrayList<>();
        JsonArray busy = new JsonArray();
        Connection c = null;
        PreparedStatement ps = null;
        ResultSet rs = null;
        try {
            c = Db.connect();
            ps = c.prepareStatement(
                "SELECT title, start_time, end_time FROM events "
                    + "WHERE user_id = ? AND start_time < ? AND end_time > ? ORDER BY start_time");
            ps.setInt(1, userId);
            ps.setObject(2, end);
            ps.setObject(3, start);
            rs = ps.executeQuery();
            while (rs.next()) {
                LocalDateTime s = rs.getObject("start_time", LocalDateTime.class);
                LocalDateTime e = rs.getObject("end_time", LocalDateTime.class);
                busyTimes.add(new LocalDateTime[] {s, e});
                JsonObject b = new JsonObject();
                b.addProperty("title", rs.getString("title"));
                b.addProperty("start", Args.format(s));
                b.addProperty("end", Args.format(e));
                busy.add(b);
            }
        } catch (SQLException e) {
            throw ToolError.database(e);
        } finally {
            Db.close(rs, ps, c);
        }

        // Walk each day's waking window and collect the gaps between busy blocks.
        JsonArray free = new JsonArray();
        for (LocalDate day = start.toLocalDate(); !day.atStartOfDay().isAfter(end); day = day.plusDays(1)) {
            LocalDateTime windowStart = max(day.atStartOfDay().plusHours(dayStart), start);
            LocalDateTime windowEnd = min(day.atStartOfDay().plusHours(dayEnd), end);
            if (!windowEnd.isAfter(windowStart)) continue;

            LocalDateTime cursor = windowStart;
            for (LocalDateTime[] b : busyTimes) {
                if (!b[0].isBefore(windowEnd) || !b[1].isAfter(cursor)) continue;
                addSlot(free, cursor, min(b[0], windowEnd), minMinutes);
                cursor = max(cursor, b[1]);
                if (!cursor.isBefore(windowEnd)) break;
            }
            addSlot(free, cursor, windowEnd, minMinutes);
        }

        JsonObject out = ToolResult.success();
        out.addProperty("start", Args.format(start));
        out.addProperty("end", Args.format(end));
        out.addProperty("count", free.size());
        out.add("free", free);
        out.add("busy", busy);
        return out;
    }

    /** create_event: put a time block on the calendar; rejects overlaps unless allow_overlap. */
    public static JsonObject createEvent(int userId, Args args) throws ToolError {
        // Validate everything that doesn't need the database first.
        String title = args.requiredStr("title", 100);
        LocalDateTime start = args.requiredTime("start");
        LocalDateTime end = args.requiredTime("end");
        if (!end.isAfter(start)) throw ToolError.badRequest("end must be after start.");
        if (Duration.between(start, end).compareTo(Duration.ofHours(24)) > 0) {
            throw ToolError.badRequest("An event can be at most 24 hours long.");
        }
        Integer categoryId = args.optInt("category_id", 1, Integer.MAX_VALUE);
        String categoryName = args.optStr("category", 30, "Task");
        Integer taskId = args.optInt("task_id", 1, Integer.MAX_VALUE);
        String priority = args.optEnum("priority", Args.PRIORITIES, "");
        String notes = args.optStr("notes", 500, "");
        boolean locked = args.optBool("locked");
        boolean allowOverlap = args.optBool("allow_overlap");
        
        String frequency = args.optEnum("frequency", Recurrence.FREQUENCIES, null);
        String repeatUntilValue = args.str("repeat_until");
        LocalDate repeatUntil = null;
        List<LocalDateTime> occurrences;
        
        if(frequency != null){
            repeatUntil = Recurrence.parseEndDate(start, repeatUntilValue);
            occurrences = Recurrence.generate(start, frequency, repeatUntil);
        } else {
            if (repeatUntilValue != null){
                throw ToolError.badRequest("repeat_until requires a recurrence frequency");
            }
            
            occurrences = List.of(start);
        }
        
        Duration duration = Duration.between(start, end); 

        Connection c = null;
        PreparedStatement ps = null;
        ResultSet rs = null;
        try {
            c = Db.connect();
            c.setAutoCommit(false);

            // 1. The category must belong to this user.
            if (categoryId != null) {
                ps = c.prepareStatement("SELECT category_id FROM categories WHERE category_id = ? AND user_id = ?");
                ps.setInt(1, categoryId);
            } else {
                ps = c.prepareStatement(
                    "SELECT category_id FROM categories WHERE LOWER(name) = LOWER(?) AND user_id = ?");
                ps.setString(1, categoryName);
            }
            ps.setInt(2, userId);
            rs = ps.executeQuery();
            if (!rs.next()) {
                throw ToolError.badRequest("Unknown category. Available: " + categoryNames(c, userId) + ".");
            }
            int resolvedCategory = rs.getInt(1);
            Db.close(rs, ps);

            // 2. So must the task, if one is given.
            if (taskId != null) {
                ps = c.prepareStatement("SELECT 1 FROM tasks WHERE task_id = ? AND user_id = ?");
                ps.setInt(1, taskId);
                ps.setInt(2, userId);
                rs = ps.executeQuery();
                if (!rs.next()) throw ToolError.badRequest("No task with task_id " + taskId + ".");
                Db.close(rs, ps);
            }

            
            // 3. Create recurrence rule, if applicable
            Integer recurrenceId = null; 
            
            if (frequency != null){
                ps = c.prepareStatement(
                    "INSERT INTO recurring_events "
                    + "(user_id, frequency, first_start, repeat_until)"
                    + "VALUES (?, ?, ?, ?)", 
                    Statement.RETURN_GENERATED_KEYS); 
                
                ps.setInt(1, userId);
                ps.setString(2, frequency);
                ps.setObject(3, start);
                ps.setObject(4, repeatUntil);
                
                ps.executeUpdate(); 
                
                rs = ps.getGeneratedKeys();
                
                if (!rs.next()){
                    throw new SQLException("No recurrence ID returned.");
                }
                
                recurrenceId = rs.getInt(1);
                
                Db.close(rs, ps);
            }
            
            // 4. Create every occurrence
            JsonArray createdEvents = new JsonArray();
            
            for (LocalDateTime occurrenceStart : occurrences){
                LocalDateTime occurrenceEnd = occurrenceStart.plus(duration);
                
                // Conflict check: any existing event that overlaps, unless allowed
                if (!allowOverlap) {
                ps = c.prepareStatement(
                    "SELECT title, start_time, end_time FROM events "
                        + "WHERE user_id = ? AND start_time < ? AND end_time > ? ORDER BY start_time");
                ps.setInt(1, userId);
                ps.setObject(2, occurrenceEnd);
                ps.setObject(3, occurrenceStart);
                rs = ps.executeQuery();
                List<String> conflicts = new ArrayList<>();
                while (rs.next()) {
                    conflicts.add(rs.getString("title") + " ("
                        + Args.format(rs.getObject("start_time", LocalDateTime.class)) + " to "
                        + Args.format(rs.getObject("end_time", LocalDateTime.class)) + ")");
                }
                Db.close(rs, ps);
                if (!conflicts.isEmpty()) {
                    throw new ToolError(409, "Time conflict with: " + String.join("; ", conflicts) + ".");
                    }
                }
                
                // 4. Insert.
                ps = c.prepareStatement(
                    "INSERT INTO events (user_id, category_id, task_id, title, start_time, end_time, "
                        + "priority, notes, locked, recurrence_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    Statement.RETURN_GENERATED_KEYS);
                ps.setInt(1, userId);
                ps.setInt(2, resolvedCategory);
                if (taskId == null) ps.setNull(3, Types.INTEGER); else ps.setInt(3, taskId);
                ps.setString(4, title);
                ps.setObject(5, occurrenceStart);
                ps.setObject(6, occurrenceEnd);
                ps.setString(7, priority);
                ps.setString(8, notes);
                ps.setBoolean(9, locked);
                if (recurrenceId == null) ps.setNull(10, Types.INTEGER); else ps.setInt(10, recurrenceId);
                ps.executeUpdate();
                rs = ps.getGeneratedKeys();
                if (!rs.next()) throw new SQLException("No id returned for new event");
                int eventId = rs.getInt(1);
                Db.close(rs, ps);

                ps = c.prepareStatement(SELECT_EVENTS + "WHERE e.event_id = ?");
                ps.setInt(1, eventId);
                rs = ps.executeQuery();
                if (!rs.next()) throw new SQLException("Could not retrieve created event.");
                createdEvents.add(toJson(rs));
                Db.close(rs, ps);
            }
            
            // 5. Build response
            JsonObject out = ToolResult.success();
            out.add("event", createdEvents.get(0));
            
            if (frequency != null){
                out.addProperty("recurrence_id", recurrenceId);
                out.addProperty("frequency", frequency);
                out.addProperty("repeat_until", repeatUntil.toString());
                out.addProperty("count", createdEvents.size());
                out.add("events", createdEvents);
            }
            
            c.commit();
            return out;           
        } catch (SQLException | ToolError | RuntimeException e) {
            if (c != null){
                try{
                    c.rollback();
                } catch (SQLException rollbackError){
                    e.addSuppressed(rollbackError);
                }
            }
            
            if (e instanceof SQLException sqlError){
                throw ToolError.database(sqlError); 
            }
            
            if (e instanceof ToolError toolError){
                throw toolError;
            }
            
            throw (RuntimeException) e;
        } finally {
            Db.close(rs, ps, c);
        }
        
       
    }

    /**
     * Calendar UI: edit an existing event (dialog save or drag). Overlaps are
     * allowed like in the UI; task_id is left unchanged.
     */
    public static JsonObject updateEvent(int userId, Args args) throws ToolError {
        Integer eventId = args.optInt("id", 1, Integer.MAX_VALUE);
        if (eventId == null) throw ToolError.badRequest("id is required.");
        String title = args.requiredStr("title", 100);
        LocalDateTime start = args.requiredTime("start");
        LocalDateTime end = args.requiredTime("end");
        if (!end.isAfter(start)) throw ToolError.badRequest("end must be after start.");
        Integer categoryId = args.optInt("category_id", 1, Integer.MAX_VALUE);
        if (categoryId == null) throw ToolError.badRequest("category_id is required.");
        String priority = args.optEnum("priority", Args.PRIORITIES, "");
        String notes = args.optStr("notes", 500, "");
        boolean locked = args.optBool("locked");

        Connection c = null;
        PreparedStatement ps = null;
        ResultSet rs = null;
        try {
            c = Db.connect();
            ps = c.prepareStatement("SELECT 1 FROM categories WHERE category_id = ? AND user_id = ?");
            ps.setInt(1, categoryId);
            ps.setInt(2, userId);
            rs = ps.executeQuery();
            if (!rs.next()) throw ToolError.badRequest("Unknown category.");
            Db.close(rs, ps);

            ps = c.prepareStatement(
                "UPDATE events SET category_id = ?, title = ?, start_time = ?, end_time = ?, "
                    + "priority = ?, notes = ?, locked = ? WHERE event_id = ? AND user_id = ?");
            ps.setInt(1, categoryId);
            ps.setString(2, title);
            ps.setObject(3, start);
            ps.setObject(4, end);
            ps.setString(5, priority);
            ps.setString(6, notes);
            ps.setBoolean(7, locked);
            ps.setInt(8, eventId);
            ps.setInt(9, userId);
            if (ps.executeUpdate() == 0) throw new ToolError(404, "That entry no longer exists.");
            Db.close(ps);

            ps = c.prepareStatement(SELECT_EVENTS + "WHERE e.event_id = ?");
            ps.setInt(1, eventId);
            rs = ps.executeQuery();
            rs.next();
            JsonObject out = ToolResult.success();
            out.add("event", toJson(rs));
            return out;
        } catch (SQLException e) {
            throw ToolError.database(e);
        } finally {
            Db.close(rs, ps, c);
        }
    }

    /** Calendar UI: delete one of the user's events. Deleting a missing event is not an error. */
    public static JsonObject deleteEvent(int userId, Args args) throws ToolError {
        Integer eventId = args.optInt("id", 1, Integer.MAX_VALUE);
        if (eventId == null) throw ToolError.badRequest("id is required.");

        Connection c = null;
        PreparedStatement ps = null;
        try {
            c = Db.connect();
            ps = c.prepareStatement("DELETE FROM events WHERE event_id = ? AND user_id = ?");
            ps.setInt(1, eventId);
            ps.setInt(2, userId);
            JsonObject out = ToolResult.success();
            out.addProperty("deleted", ps.executeUpdate());
            return out;
        } catch (SQLException e) {
            throw ToolError.database(e);
        } finally {
            Db.close(ps, c);
        }
    }

    private static void addSlot(JsonArray free, LocalDateTime from, LocalDateTime to, int minMinutes) {
        long minutes = Duration.between(from, to).toMinutes();
        if (minutes < minMinutes) return;
        JsonObject slot = new JsonObject();
        slot.addProperty("start", Args.format(from));
        slot.addProperty("end", Args.format(to));
        slot.addProperty("minutes", minutes);
        free.add(slot);
    }

    private static LocalDateTime max(LocalDateTime a, LocalDateTime b) {
        return a.isAfter(b) ? a : b;
    }

    private static LocalDateTime min(LocalDateTime a, LocalDateTime b) {
        return a.isBefore(b) ? a : b;
    }

    private static String categoryNames(Connection c, int userId) throws SQLException {
        PreparedStatement ps = null;
        ResultSet rs = null;
        try {
            ps = c.prepareStatement("SELECT name FROM categories WHERE user_id = ? ORDER BY category_id");
            ps.setInt(1, userId);
            rs = ps.executeQuery();
            List<String> names = new ArrayList<>();
            while (rs.next()) names.add(rs.getString(1));
            return String.join(", ", names);
        } finally {
            Db.close(rs, ps);
        }
    }

    private static JsonObject toJson(ResultSet rs) throws SQLException {
        JsonObject e = new JsonObject();
        e.addProperty("event_id", rs.getInt("event_id"));
        e.addProperty("title", rs.getString("title"));
        e.addProperty("start", Args.format(rs.getObject("start_time", LocalDateTime.class)));
        e.addProperty("end", Args.format(rs.getObject("end_time", LocalDateTime.class)));
        e.addProperty("category", rs.getString("category"));
        e.addProperty("category_id", rs.getInt("category_id"));
        e.addProperty("color", rs.getString("color"));
        e.addProperty("priority", rs.getString("priority"));
        e.addProperty("notes", rs.getString("notes"));
        e.addProperty("locked", rs.getBoolean("locked"));
        int taskId = rs.getInt("task_id");
        e.addProperty("task_id", rs.wasNull() ? null : taskId);
        int recurrenceID = rs.getInt("recurrence_id");
        e.addProperty("recurrence_id", rs.wasNull() ? null : recurrenceID);
        return e;
    }
}
