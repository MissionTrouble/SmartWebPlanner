package com.smartwebplanner.web;

import com.google.gson.JsonObject;
import com.smartwebplanner.agent.AgentException;
import com.smartwebplanner.agent.PlannerAgent;
import com.smartwebplanner.tools.Args;
import com.smartwebplanner.tools.ToolError;
import com.smartwebplanner.tools.ToolResult;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;

/**
 * POST /api/agent  goal=...  (form field or JSON)
 *
 * Sends the goal to Gemini with the tool definitions, executes the tool calls
 * it returns (each one written to agent_log), and responds with the model's
 * reply and every step it took.
 */
@WebServlet("/api/agent")
public class AgentServlet extends ApiServlet {

    private final PlannerAgent agent = new PlannerAgent();

    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        Integer userId = requireUser(req, resp);
        if (userId == null) return;

        String goal;
        try {
            goal = new Args(readInput(req)).requiredStr("goal", 1000);
        } catch (ToolError e) {
            send(resp, ToolResult.error(e.status(), e.getMessage()));
            return;
        }

        try {
            JsonObject result = agent.run(userId, goal);
            result.addProperty("goal", goal);
            send(resp, 200, result);
        } catch (AgentException e) {
            System.err.println("[agent] " + e.getMessage());
            send(resp, ToolResult.error(e.status(), e.getMessage()));
        }
    }
}
