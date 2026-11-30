package com.smartwebplanner.tools;

import com.google.gson.JsonArray;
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
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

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
        Set<DayOfWeek> days = Recurrence.parseDays(args.optStr("days", 100, null));
        LocalDate repeatUntil = null;
        List<LocalDateTime> occurrences;

        if(frequency != null){
            repeatUntil = Recurrence.parseEndDate(start, repeatUntilValue);
            occurrences = Recurrence.generate(start, frequency, repeatUntil, days);
        } else {
            if (repeatUntilValue != null || days != null){
                throw ToolError.badRequest("repeat_until and days require a recurrence frequency");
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
                ps.setObject(3, occurrences.get(0)); // with days, may be later than start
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
     *
     * With apply_to_series=true and an event that belongs to a recurring
     * series, every occurrence gets the new title, category, priority, notes
     * and locked flag, and is shifted by the same amount this occurrence's
     * start moved, with this occurrence's new duration.
     */
    public static JsonObject updateEvent(int userId, Args args) throws ToolError {
        Integer eventId = args.optInt("id", 1, Integer.MAX_VALUE);
        if (eventId == null) throw ToolError.badRequest("id is required.");
        String title = args.requiredStr("title", 100);
        LocalDateTime start = args.requiredTime("start");
        LocalDateTime end = args.requiredTime("end");
        if (!end.isAfter(start)) throw ToolError.badRequest("end must be after start.");
        if (Duration.between(start, end).compareTo(Duration.ofHours(24)) > 0) {
            throw ToolError.badRequest("An event can be at most 24 hours long.");
        }
        Integer categoryId = args.optInt("category_id", 1, Integer.MAX_VALUE);
        if (categoryId == null) throw ToolError.badRequest("category_id is required.");
        String priority = args.optEnum("priority", Args.PRIORITIES, "");
        String notes = args.optStr("notes", 500, "");
        boolean locked = args.optBool("locked");
        boolean wholeSeries = args.optBool("apply_to_series");

        try (Connection c = Db.connect()) {
            c.setAutoCommit(false);
            try {
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT 1 FROM categories WHERE category_id = ? AND user_id = ?")) {
                    ps.setInt(1, categoryId);
                    ps.setInt(2, userId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw ToolError.badRequest("Unknown category.");
                    }
                }

                // The event as it is now: its series and where it starts.
                LocalDateTime oldStart;
                Integer recurrenceId;
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT start_time, recurrence_id FROM events WHERE event_id = ? AND user_id = ? FOR UPDATE")) {
                    ps.setInt(1, eventId);
                    ps.setInt(2, userId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new ToolError(404, "That entry no longer exists.");
                        oldStart = rs.getObject("start_time", LocalDateTime.class);
                        int r = rs.getInt("recurrence_id");
                        recurrenceId = rs.wasNull() ? null : r;
                    }
                }

                int updated;
                if (wholeSeries && recurrenceId != null) {
                    updated = updateSeries(c, userId, recurrenceId, title, categoryId, priority, notes, locked,
                        Duration.between(oldStart, start).toMinutes(), Duration.between(start, end).toMinutes());
                } else {
                    try (PreparedStatement ps = c.prepareStatement(
                            "UPDATE events SET category_id = ?, title = ?, start_time = ?, end_time = ?, "
                                + "priority = ?, notes = ?, locked = ? WHERE event_id = ? AND user_id = ?")) {
                        ps.setInt(1, categoryId);
                        ps.setString(2, title);
                        ps.setObject(3, start);
                        ps.setObject(4, end);
                        ps.setString(5, priority);
                        ps.setString(6, notes);
                        ps.setBoolean(7, locked);
                        ps.setInt(8, eventId);
                        ps.setInt(9, userId);
                        updated = ps.executeUpdate();
                    }
                }

                JsonObject out = ToolResult.success();
                try (PreparedStatement ps = c.prepareStatement(SELECT_EVENTS + "WHERE e.event_id = ?")) {
                    ps.setInt(1, eventId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new SQLException("Could not retrieve updated event.");
                        out.add("event", toJson(rs));
                    }
                }
                out.addProperty("updated", updated);
                c.commit();
                return out;
            } catch (SQLException | ToolError | RuntimeException e) {
                c.rollback();
                throw e;
            }
        } catch (SQLIntegrityConstraintViolationException e) {
            // uq_event_occurrence: two occurrences of a series at the same start time.
            throw new ToolError(409, "Another entry in this series already starts at that time.");
        } catch (SQLException e) {
            throw ToolError.database(e);
        }
    }

    /**
     * Apply an edit to every occurrence of a series: same fields, starts moved
     * by shiftMinutes, each lasting durationMinutes. Returns the rows updated.
     */
    private static int updateSeries(Connection c, int userId, int recurrenceId, String title, int categoryId,
            String priority, String notes, boolean locked, long shiftMinutes, long durationMinutes)
            throws SQLException {
        // end_time is assigned before start_time so it reads the original
        // start_time in both MySQL (left-to-right) and MariaDB. Rows are
        // updated in the direction of the shift so no row ever lands on a
        // start time another occurrence still holds (uq_event_occurrence).
        int updated;
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE events SET category_id = ?, title = ?, priority = ?, notes = ?, locked = ?, "
                    + "end_time = start_time + INTERVAL ? MINUTE, "
                    + "start_time = start_time + INTERVAL ? MINUTE "
                    + "WHERE recurrence_id = ? AND user_id = ? "
                    + "ORDER BY start_time " + (shiftMinutes > 0 ? "DESC" : "ASC"))) {
            ps.setInt(1, categoryId);
            ps.setString(2, title);
            ps.setString(3, priority);
            ps.setString(4, notes);
            ps.setBoolean(5, locked);
            ps.setLong(6, shiftMinutes + durationMinutes);
            ps.setLong(7, shiftMinutes);
            ps.setInt(8, recurrenceId);
            ps.setInt(9, userId);
            updated = ps.executeUpdate();
        }

        // Keep the rule's first start (and end date, if the series moved past it) in step.
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE recurring_events r "
                    + "JOIN (SELECT MIN(start_time) AS first_start, MAX(start_time) AS last_start "
                    + "      FROM events WHERE recurrence_id = ?) s "
                    + "SET r.first_start = s.first_start, "
                    + "    r.repeat_until = GREATEST(r.repeat_until, DATE(s.last_start)) "
                    + "WHERE r.recurrence_id = ? AND r.user_id = ?")) {
            ps.setInt(1, recurrenceId);
            ps.setInt(2, recurrenceId);
            ps.setInt(3, userId);
            ps.executeUpdate();
        }
        return updated;
    }

    /**
     * Calendar UI: delete one of the user's events, or with series=true every
     * occurrence of its recurring series (and the series rule). Deleting a
     * missing event is not an error.
     */
    public static JsonObject deleteEvent(int userId, Args args) throws ToolError {
        Integer eventId = args.optInt("id", 1, Integer.MAX_VALUE);
        if (eventId == null) throw ToolError.badRequest("id is required.");
        boolean wholeSeries = args.optBool("series");

        try (Connection c = Db.connect()) {
            c.setAutoCommit(false);
            try {
                Integer recurrenceId = null;
                if (wholeSeries) {
                    try (PreparedStatement ps = c.prepareStatement(
                            "SELECT recurrence_id FROM events WHERE event_id = ? AND user_id = ?")) {
                        ps.setInt(1, eventId);
                        ps.setInt(2, userId);
                        try (ResultSet rs = ps.executeQuery()) {
                            if (rs.next()) {
                                int r = rs.getInt(1);
                                recurrenceId = rs.wasNull() ? null : r;
                            }
                        }
                    }
                }

                int deleted;
                if (recurrenceId != null) {
                    try (PreparedStatement ps = c.prepareStatement(
                            "DELETE FROM events WHERE recurrence_id = ? AND user_id = ?")) {
                        ps.setInt(1, recurrenceId);
                        ps.setInt(2, userId);
                        deleted = ps.executeUpdate();
                    }
                    try (PreparedStatement ps = c.prepareStatement(
                            "DELETE FROM recurring_events WHERE recurrence_id = ? AND user_id = ?")) {
                        ps.setInt(1, recurrenceId);
                        ps.setInt(2, userId);
                        ps.executeUpdate();
                    }
                } else {
                    try (PreparedStatement ps = c.prepareStatement(
                            "DELETE FROM events WHERE event_id = ? AND user_id = ?")) {
                        ps.setInt(1, eventId);
                        ps.setInt(2, userId);
                        deleted = ps.executeUpdate();
                    }
                }
                c.commit();
                JsonObject out = ToolResult.success();
                out.addProperty("deleted", deleted);
                return out;
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            }
        } catch (SQLException e) {
            throw ToolError.database(e);
        }
    }

    /**
     * update_event (agent tool): change only the fields given; everything
     * else keeps its current value. Moving the start without an end keeps the
     * duration. A category can be given by name or id. Locked entries can't
     * be moved unless the call also sets locked=false. With apply_to_series,
     * the change applies to every occurrence (see updateEvent); that case is
     * irreversible and needs the user's confirmation first (see
     * describeSeriesUpdate). The response includes "previous": the entry
     * before the change, so a single-entry edit can be undone.
     */
    public static JsonObject patchEvent(int userId, Args args) throws ToolError {
        int eventId = requiredId(args, "event_id");
        JsonObject cur = loadEvent(userId, eventId);
        LocalDateTime curStart = LocalDateTime.parse(cur.get("start").getAsString());
        LocalDateTime curEnd = LocalDateTime.parse(cur.get("end").getAsString());

        LocalDateTime start = args.optTime("start");
        LocalDateTime end = args.optTime("end");
        if (end == null) end = start == null ? curEnd : start.plus(Duration.between(curStart, curEnd));
        if (start == null) start = curStart;

        boolean locked = args.json().has("locked") ? args.optBool("locked") : cur.get("locked").getAsBoolean();
        boolean moved = !start.equals(curStart) || !end.equals(curEnd);
        if (moved && cur.get("locked").getAsBoolean() && locked) {
            throw new ToolError(409, "\"" + cur.get("title").getAsString() + "\" is locked, so it can't be moved. "
                + "Only if the student asked to move this entry, call again with locked=false.");
        }

        JsonObject merged = new JsonObject();
        merged.addProperty("id", eventId);
        merged.addProperty("title", args.optStr("title", 100, cur.get("title").getAsString()));
        merged.addProperty("start", Args.format(start));
        merged.addProperty("end", Args.format(end));
        merged.addProperty("category_id", resolveCategoryId(userId, args, cur.get("category_id").getAsInt()));
        merged.addProperty("priority", args.optEnum("priority", Args.PRIORITIES, cur.get("priority").getAsString()));
        merged.addProperty("notes", args.optStr("notes", 500, cur.get("notes").getAsString()));
        merged.addProperty("locked", locked);
        merged.addProperty("apply_to_series", args.optBool("apply_to_series"));

        JsonObject out = updateEvent(userId, new Args(merged));
        out.add("previous", cur);
        return out;
    }

    /** update_event's confirmation check: a whole-series edit is irreversible. */
    public static String describeSeriesUpdate(int userId, Args args) throws ToolError {
        if (!args.optBool("apply_to_series")) return null;
        JsonObject cur = loadEvent(userId, requiredId(args, "event_id"));
        if (cur.get("recurrence_id").isJsonNull()) return null; // not a series: a normal, reversible edit
        int count = countWhere("SELECT COUNT(*) FROM events WHERE recurrence_id = ? AND user_id = ?",
            cur.get("recurrence_id").getAsInt(), userId);

        List<String> changes = new ArrayList<>();
        String title = args.str("title");
        if (title != null) changes.add("rename to \"" + title + "\"");
        if (args.str("start") != null || args.str("end") != null) {
            changes.add("move (this entry: " + describeTime(args, cur) + "; every other entry shifts by the same amount)");
        }
        if (args.str("category") != null) changes.add("category " + args.str("category"));
        else if (args.str("category_id") != null) changes.add("category id " + args.str("category_id"));
        if (args.str("priority") != null) changes.add("priority " + args.str("priority"));
        if (args.str("notes") != null) changes.add("notes \"" + args.str("notes") + "\"");
        if (args.json().has("locked")) changes.add(args.optBool("locked") ? "lock" : "unlock");
        if (changes.isEmpty()) changes.add("no visible changes");

        return "Change all " + count + " entries of the series \"" + cur.get("title").getAsString() + "\": "
            + String.join(", ", changes) + ". Changes made to individual entries are overwritten.";
    }

    /**
     * delete_event (agent tool): delete one entry, or with apply_to_series
     * every entry of its recurring series. Always confirmed by the user first
     * (see describeDelete), so this only runs from a confirmation.
     */
    public static JsonObject deleteEventTool(int userId, Args args) throws ToolError {
        JsonObject cur = loadEvent(userId, requiredId(args, "event_id"));
        JsonObject input = new JsonObject();
        input.addProperty("id", cur.get("event_id").getAsInt());
        input.addProperty("series", args.optBool("apply_to_series"));
        JsonObject out = deleteEvent(userId, new Args(input));
        out.add("previous", cur);
        return out;
    }

    /** delete_event's confirmation check: deleting is always irreversible. */
    public static String describeDelete(int userId, Args args) throws ToolError {
        JsonObject cur = loadEvent(userId, requiredId(args, "event_id"));
        String title = cur.get("title").getAsString();
        if (args.optBool("apply_to_series") && !cur.get("recurrence_id").isJsonNull()) {
            int count = countWhere("SELECT COUNT(*) FROM events WHERE recurrence_id = ? AND user_id = ?",
                cur.get("recurrence_id").getAsInt(), userId);
            return "Delete all " + count + " entries of the series \"" + title + "\".";
        }
        return "Delete the entry \"" + title + "\" on " + cur.get("start").getAsString().replace('T', ' ')
            + "–" + cur.get("end").getAsString().substring(11) + ".";
    }

    private static String describeTime(Args args, JsonObject cur) throws ToolError {
        LocalDateTime curStart = LocalDateTime.parse(cur.get("start").getAsString());
        LocalDateTime curEnd = LocalDateTime.parse(cur.get("end").getAsString());
        LocalDateTime start = args.optTime("start");
        LocalDateTime end = args.optTime("end");
        if (end == null) end = start == null ? curEnd : start.plus(Duration.between(curStart, curEnd));
        if (start == null) start = curStart;
        return Args.format(curStart).replace('T', ' ') + " → " + Args.format(start).replace('T', ' ')
            + "–" + Args.format(end).substring(11);
    }

    /** One of the user's events as JSON (same shape as listEvents), or a 404 ToolError. */
    private static JsonObject loadEvent(int userId, int eventId) throws ToolError {
        try (Connection c = Db.connect();
             PreparedStatement ps = c.prepareStatement(SELECT_EVENTS + "WHERE e.event_id = ? AND e.user_id = ?")) {
            ps.setInt(1, eventId);
            ps.setInt(2, userId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) throw new ToolError(404, "No entry with event_id " + eventId + ".");
                return toJson(rs);
            }
        } catch (SQLException e) {
            throw ToolError.database(e);
        }
    }

    /** category_id if given, else the category named by "category", else fallback. Must be the user's. */
    private static int resolveCategoryId(int userId, Args args, int fallback) throws ToolError {
        Integer id = args.optInt("category_id", 1, Integer.MAX_VALUE);
        String name = args.optStr("category", 30, null);
        if (id == null && name == null) return fallback;
        try (Connection c = Db.connect();
             PreparedStatement ps = c.prepareStatement(id != null
                 ? "SELECT category_id FROM categories WHERE category_id = ? AND user_id = ?"
                 : "SELECT category_id FROM categories WHERE LOWER(name) = LOWER(?) AND user_id = ?")) {
            if (id != null) ps.setInt(1, id); else ps.setString(1, name);
            ps.setInt(2, userId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) throw ToolError.badRequest("Unknown category. Available: " + categoryNames(c, userId) + ".");
                return rs.getInt(1);
            }
        } catch (SQLException e) {
            throw ToolError.database(e);
        }
    }

    static int requiredId(Args args, String key) throws ToolError {
        Integer id = args.optInt(key, 1, Integer.MAX_VALUE);
        if (id == null) throw ToolError.badRequest(key + " is required.");
        return id;
    }

    /** Run a SELECT COUNT(*) with two int parameters. */
    static int countWhere(String sql, int a, int b) throws ToolError {
        try (Connection c = Db.connect(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, a);
            ps.setInt(2, b);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        } catch (SQLException e) {
            throw ToolError.database(e);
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
