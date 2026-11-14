package com.smartwebplanner.web;

import com.smartwebplanner.agent.ToolExecutor;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;

/**
 * GET  /api/tasks?status=open             -> get_tasks
 * POST /api/tasks  title, deadline, ...   -> create_tasks
 */
@WebServlet("/api/tasks")
public class TasksServlet extends ApiServlet {

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        runTool(req, resp, ToolExecutor.GET_TASKS);
    }

    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        runTool(req, resp, ToolExecutor.CREATE_TASKS);
    }
}
