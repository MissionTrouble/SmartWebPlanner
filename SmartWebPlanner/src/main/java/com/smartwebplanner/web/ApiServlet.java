package com.smartwebplanner.web;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.smartwebplanner.agent.ToolExecutor;
import com.smartwebplanner.tools.Args;
import com.smartwebplanner.tools.Tool;
import com.smartwebplanner.tools.ToolError;
import com.smartwebplanner.tools.ToolResult;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import java.io.IOException;
import java.util.Map;

/** Shared helpers for the JSON API servlets. */
public abstract class ApiServlet extends HttpServlet {

    public static final String SESSION_USER_ID = "userId";
    public static final String SESSION_USERNAME = "username";

    /**
     * The logged-in user's id, or null after sending a 401 response. Every
     * tool endpoint calls this first: the agent acts as an authenticated user.
     */
    protected static Integer requireUser(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        HttpSession session = req.getSession(false);
        Object id = session == null ? null : session.getAttribute(SESSION_USER_ID);
        if (id instanceof Integer userId) return userId;
        send(resp, ToolResult.error(401, "Not logged in."));
        return null;
    }

    /**
     * Request input as a JSON object: the body for application/json requests,
     * otherwise the form or query parameters.
     */
    protected static JsonObject readInput(HttpServletRequest req) throws IOException, ToolError {
        String type = req.getContentType();
        if (type != null && type.toLowerCase().startsWith("application/json")) {
            try {
                JsonElement body = JsonParser.parseReader(req.getReader());
                if (body.isJsonNull()) return new JsonObject();
                if (!body.isJsonObject()) throw ToolError.badRequest("Request body must be a JSON object.");
                return body.getAsJsonObject();
            } catch (JsonParseException e) {
                throw ToolError.badRequest("Request body is not valid JSON.");
            }
        }
        JsonObject o = new JsonObject();
        for (Map.Entry<String, String[]> p : req.getParameterMap().entrySet()) {
            o.addProperty(p.getKey(), p.getValue()[0]);
        }
        return o;
    }

    /** Agent tool endpoint: check the session, read the input, run the tool (logged), send the result. */
    protected static void runTool(HttpServletRequest req, HttpServletResponse resp, Tool tool) throws IOException {
        Integer userId = requireUser(req, resp);
        if (userId == null) return;
        JsonObject input;
        try {
            input = readInput(req);
        } catch (ToolError e) {
            send(resp, ToolResult.error(e.status(), e.getMessage()));
            return;
        }
        send(resp, ToolExecutor.execute(userId, tool.name(), input));
    }

    /** UI-only endpoint (not an agent tool, so not logged): same session check and error handling. */
    protected static void runUiAction(HttpServletRequest req, HttpServletResponse resp, Tool.Handler action)
            throws IOException {
        Integer userId = requireUser(req, resp);
        if (userId == null) return;
        try {
            send(resp, 200, action.run(userId, new Args(readInput(req))));
        } catch (ToolError e) {
            send(resp, ToolResult.error(e.status(), e.getMessage()));
        }
    }

    protected static void send(HttpServletResponse resp, ToolResult result) throws IOException {
        send(resp, result.status(), result.body());
    }

    protected static void send(HttpServletResponse resp, int status, JsonObject body) throws IOException {
        resp.setStatus(status);
        resp.setContentType("application/json");
        resp.setCharacterEncoding("UTF-8");
        resp.setHeader("Cache-Control", "no-store");
        resp.getWriter().write(body.toString());
    }
}
