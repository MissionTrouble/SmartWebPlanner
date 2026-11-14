package com.smartwebplanner.tools;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/**
 * One agent tool: a name and description the LLM sees, a JSON schema for its
 * arguments, and the code that runs it for a logged-in user.
 */
public record Tool(String name, String description, JsonObject parameters, Handler handler) {

    @FunctionalInterface
    public interface Handler {
        /** Returns the success body; throws ToolError on any failure. */
        JsonObject run(int userId, Args args) throws ToolError;
    }

    /** This tool as a Gemini functionDeclaration. */
    public JsonObject declaration() {
        JsonObject d = new JsonObject();
        d.addProperty("name", name);
        d.addProperty("description", description);
        d.add("parameters", parameters);
        return d;
    }

    /** Small builder for the parameters schema (an OpenAPI-style object). */
    public static final class Schema {
        private final JsonObject properties = new JsonObject();
        private final JsonArray required = new JsonArray();

        public Schema prop(String name, String type, String description) {
            JsonObject p = new JsonObject();
            p.addProperty("type", type);
            p.addProperty("description", description);
            properties.add(name, p);
            return this;
        }

        public Schema enumProp(String name, String description, String... values) {
            JsonObject p = new JsonObject();
            p.addProperty("type", "string");
            p.addProperty("description", description);
            JsonArray e = new JsonArray();
            for (String v : values) e.add(v);
            p.add("enum", e);
            properties.add(name, p);
            return this;
        }

        public Schema required(String... names) {
            for (String n : names) required.add(n);
            return this;
        }

        public JsonObject build() {
            JsonObject s = new JsonObject();
            s.addProperty("type", "object");
            s.add("properties", properties);
            if (!required.isEmpty()) s.add("required", required);
            return s;
        }
    }
}
