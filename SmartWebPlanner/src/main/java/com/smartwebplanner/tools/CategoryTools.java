package com.smartwebplanner.tools;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.smartwebplanner.db.Db;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** The user's event categories, for the calendar UI (not agent tools). */
public final class CategoryTools {

    private static final Pattern COLOR = Pattern.compile("^#[0-9A-Fa-f]{6}$");
    private static final String[][] DEFAULTS = {
        {"Task", "#b9bfe6"}, {"Class", "#a9d8d3"}, {"Work", "#f7c9a9"}, {"Other", "#e6b9d8"},
    };

    private CategoryTools() {}

    /** {success, categories:[{category_id, name, color, event_count}]}; creates defaults for a new user. */
    public static JsonObject list(int userId) throws ToolError {
        Connection c = null;
        try {
            c = Db.connect();
            JsonArray categories = select(c, userId);
            if (categories.isEmpty()) {
                insertDefaults(c, userId);
                categories = select(c, userId);
            }
            JsonObject out = ToolResult.success();
            out.add("categories", categories);
            return out;
        } catch (SQLException e) {
            throw ToolError.database(e);
        } finally {
            Db.close(c);
        }
    }

    /**
     * Replace the whole category list in one transaction. Body:
     * {"categories":[{"id": "12" or a new client id, "name", "color"}, ...]}
     * Existing numeric ids are updated, other ids are inserted, and categories
     * left out are deleted after their events move to the first category.
     */
    public static JsonObject replaceAll(int userId, JsonObject body) throws ToolError {
        JsonElement listEl = body.get("categories");
        if (listEl == null || !listEl.isJsonArray()) throw ToolError.badRequest("categories must be a list.");
        JsonArray list = listEl.getAsJsonArray();
        if (list.isEmpty()) throw ToolError.badRequest("At least one category is required.");
        if (list.size() > 30) throw ToolError.badRequest("At most 30 categories.");

        List<String[]> wanted = new ArrayList<>(); // {clientId, name, color}
        Set<String> names = new HashSet<>();
        for (JsonElement el : list) {
            if (!el.isJsonObject()) throw ToolError.badRequest("Each category must be an object.");
            Args a = new Args(el.getAsJsonObject());
            String id = a.optStr("id", 40, "");
            String name = a.requiredStr("name", 30);
            String color = a.requiredStr("color", 7);
            if (!COLOR.matcher(color).matches()) throw ToolError.badRequest("Every category needs a colour like #a1b2c3.");
            if (!names.add(name.toLowerCase(Locale.ROOT))) throw ToolError.badRequest("Category names must be unique.");
            wanted.add(new String[] {id, name, color});
        }

        Connection c = null;
        PreparedStatement ps = null;
        ResultSet rs = null;
        try {
            c = Db.connect();
            c.setAutoCommit(false);

            Set<Integer> existing = new HashSet<>();
            ps = c.prepareStatement("SELECT category_id FROM categories WHERE user_id = ?");
            ps.setInt(1, userId);
            rs = ps.executeQuery();
            while (rs.next()) existing.add(rs.getInt(1));
            Db.close(rs, ps);

            // Temporary names first, so swapping two names can't hit the unique key.
            ps = c.prepareStatement("UPDATE categories SET name = CONCAT('~', category_id) WHERE user_id = ?");
            ps.setInt(1, userId);
            ps.executeUpdate();
            Db.close(ps);

            Map<String, Integer> resolved = new HashMap<>();
            Set<Integer> kept = new HashSet<>();
            for (String[] w : wanted) {
                Integer id = parseId(w[0]);
                if (id != null && existing.contains(id)) {
                    ps = c.prepareStatement("UPDATE categories SET name = ?, color = ? WHERE category_id = ? AND user_id = ?");
                    ps.setString(1, w[1]);
                    ps.setString(2, w[2]);
                    ps.setInt(3, id);
                    ps.setInt(4, userId);
                    ps.executeUpdate();
                    Db.close(ps);
                } else {
                    ps = c.prepareStatement("INSERT INTO categories (user_id, name, color) VALUES (?, ?, ?)",
                        Statement.RETURN_GENERATED_KEYS);
                    ps.setInt(1, userId);
                    ps.setString(2, w[1]);
                    ps.setString(3, w[2]);
                    ps.executeUpdate();
                    rs = ps.getGeneratedKeys();
                    rs.next();
                    id = rs.getInt(1);
                    Db.close(rs, ps);
                }
                resolved.put(w[0], id);
                kept.add(id);
            }

            int fallback = resolved.get(wanted.get(0)[0]);
            for (int removed : existing) {
                if (kept.contains(removed)) continue;
                ps = c.prepareStatement("UPDATE events SET category_id = ? WHERE category_id = ? AND user_id = ?");
                ps.setInt(1, fallback);
                ps.setInt(2, removed);
                ps.setInt(3, userId);
                ps.executeUpdate();
                Db.close(ps);
                ps = c.prepareStatement("DELETE FROM categories WHERE category_id = ? AND user_id = ?");
                ps.setInt(1, removed);
                ps.setInt(2, userId);
                ps.executeUpdate();
                Db.close(ps);
            }

            c.commit();
            JsonObject out = ToolResult.success();
            out.add("categories", select(c, userId));
            return out;
        } catch (SQLException e) {
            rollback(c);
            throw ToolError.database(e);
        } finally {
            Db.close(rs, ps, c);
        }
    }

    private static JsonArray select(Connection c, int userId) throws SQLException {
        PreparedStatement ps = null;
        ResultSet rs = null;
        try {
            ps = c.prepareStatement(
                "SELECT c.category_id, c.name, c.color, COUNT(e.event_id) AS event_count "
                    + "FROM categories c LEFT JOIN events e ON e.category_id = c.category_id "
                    + "WHERE c.user_id = ? GROUP BY c.category_id, c.name, c.color ORDER BY c.category_id");
            ps.setInt(1, userId);
            rs = ps.executeQuery();
            JsonArray arr = new JsonArray();
            while (rs.next()) {
                JsonObject o = new JsonObject();
                o.addProperty("category_id", rs.getInt("category_id"));
                o.addProperty("name", rs.getString("name"));
                o.addProperty("color", rs.getString("color"));
                o.addProperty("event_count", rs.getInt("event_count"));
                arr.add(o);
            }
            return arr;
        } finally {
            Db.close(rs, ps);
        }
    }

    private static void insertDefaults(Connection c, int userId) throws SQLException {
        PreparedStatement ps = null;
        try {
            ps = c.prepareStatement("INSERT INTO categories (user_id, name, color) VALUES (?, ?, ?)");
            for (String[] d : DEFAULTS) {
                ps.setInt(1, userId);
                ps.setString(2, d[0]);
                ps.setString(3, d[1]);
                ps.executeUpdate();
            }
        } finally {
            Db.close(ps);
        }
    }

    private static Integer parseId(String s) {
        try {
            return Integer.valueOf(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static void rollback(Connection c) {
        if (c == null) return;
        try {
            c.rollback();
        } catch (SQLException e) {
            System.err.println("[db] rollback failed: " + e);
        }
    }
}
