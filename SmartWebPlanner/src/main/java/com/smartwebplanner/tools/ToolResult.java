package com.smartwebplanner.tools;

import com.google.gson.JsonObject;

/** Result of a tool call: HTTP status plus the JSON body (always has "success"). */
public record ToolResult(int status, JsonObject body) {

    public boolean ok() {
        return status < 400;
    }

    /** A new {"success": true} object to add result fields to. */
    public static JsonObject success() {
        JsonObject o = new JsonObject();
        o.addProperty("success", true);
        return o;
    }

    public static ToolResult error(int status, String message) {
        JsonObject o = new JsonObject();
        o.addProperty("success", false);
        o.addProperty("error", message);
        return new ToolResult(status, o);
    }
}
