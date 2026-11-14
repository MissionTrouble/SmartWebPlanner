package com.smartwebplanner.tools;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Set;

/**
 * Validated access to a tool's input arguments.
 *
 * The same arguments arrive from HTML forms (every value a string), from JSON
 * requests, and from the LLM (numbers may be 2.0 instead of 2), so every
 * getter accepts both string and native JSON values. Each getter throws a
 * 400 ToolError with a readable message when the value is invalid.
 */
public final class Args {

    /** Times are local, minute precision, matching the frontend: 2026-11-13T09:30 */
    public static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm");

    public static final Set<String> PRIORITIES = Set.of("", "low", "medium", "high");

    private final JsonObject json;

    public Args(JsonObject json) {
        this.json = json == null ? new JsonObject() : json;
    }

    public JsonObject json() {
        return json;
    }

    /** Trimmed string value, or null when missing or empty. */
    public String str(String key) throws ToolError {
        JsonElement e = json.get(key);
        if (e == null || e.isJsonNull()) return null;
        if (!e.isJsonPrimitive()) throw ToolError.badRequest(key + " must be a single value.");
        String s = e.getAsString().trim();
        return s.isEmpty() ? null : s;
    }

    public String requiredStr(String key, int maxLength) throws ToolError {
        String s = str(key);
        if (s == null) throw ToolError.badRequest(key + " is required.");
        return checkLength(key, s, maxLength);
    }

    public String optStr(String key, int maxLength, String fallback) throws ToolError {
        String s = str(key);
        return s == null ? fallback : checkLength(key, s, maxLength);
    }

    public String optEnum(String key, Set<String> allowed, String fallback) throws ToolError {
        String s = str(key);
        if (s == null) return fallback;
        s = s.toLowerCase();
        if (!allowed.contains(s)) {
            String options = String.join(", ", allowed.stream().filter(v -> !v.isEmpty()).sorted().toList());
            throw ToolError.badRequest(key + " must be one of " + options + ".");
        }
        return s;
    }

    public Integer optInt(String key, int min, int max) throws ToolError {
        String s = str(key);
        if (s == null) return null;
        double d;
        try {
            d = Double.parseDouble(s);
        } catch (NumberFormatException ex) {
            throw ToolError.badRequest(key + " must be a whole number.");
        }
        if (d != Math.rint(d)) throw ToolError.badRequest(key + " must be a whole number.");
        if (d < min || d > max) throw ToolError.badRequest(key + " must be between " + min + " and " + max + ".");
        return (int) d;
    }

    public int optInt(String key, int min, int max, int fallback) throws ToolError {
        Integer v = optInt(key, min, max);
        return v == null ? fallback : v;
    }

    public boolean optBool(String key) throws ToolError {
        JsonElement e = json.get(key);
        if (e == null || e.isJsonNull()) return false;
        if (e.isJsonPrimitive() && ((JsonPrimitive) e).isBoolean()) return e.getAsBoolean();
        String s = str(key);
        if (s == null || s.equalsIgnoreCase("false") || s.equals("0") || s.equalsIgnoreCase("off")) return false;
        if (s.equalsIgnoreCase("true") || s.equals("1") || s.equalsIgnoreCase("on")) return true;
        throw ToolError.badRequest(key + " must be true or false.");
    }

    public LocalDateTime requiredTime(String key) throws ToolError {
        LocalDateTime t = optTime(key);
        if (t == null) throw ToolError.badRequest(key + " is required (format YYYY-MM-DDTHH:MM).");
        return t;
    }

    public LocalDateTime optTime(String key) throws ToolError {
        String s = str(key);
        if (s == null) return null;
        try {
            // Accept an optional ":ss" so values like 2026-11-13T09:30:00 work too.
            return LocalDateTime.parse(s).withSecond(0).withNano(0);
        } catch (DateTimeParseException ex) {
            throw ToolError.badRequest(key + " must be a date and time like 2026-11-13T09:30.");
        }
    }

    public static String format(LocalDateTime t) {
        return t == null ? null : t.format(TIME);
    }

    private static String checkLength(String key, String s, int maxLength) throws ToolError {
        if (s.length() > maxLength) {
            throw ToolError.badRequest(key + " must be at most " + maxLength + " characters.");
        }
        return s;
    }
}
