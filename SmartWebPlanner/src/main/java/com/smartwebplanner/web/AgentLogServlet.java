package com.smartwebplanner.web;

import com.google.gson.JsonObject;
import com.smartwebplanner.tools.AgentLog;
import com.smartwebplanner.tools.ToolError;
import com.smartwebplanner.tools.ToolResult;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;

/** GET /api/agent-log -> the logged-in user's 50 most recent tool calls. */
@WebServlet("/api/agent-log")
public class AgentLogServlet extends ApiServlet {

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        Integer userId = requireUser(req, resp);
        if (userId == null) return;
        try {
            JsonObject out = ToolResult.success();
            out.add("log", AgentLog.recent(userId, 50));
            send(resp, 200, out);
        } catch (ToolError e) {
            send(resp, ToolResult.error(e.status(), e.getMessage()));
        }
    }
}
