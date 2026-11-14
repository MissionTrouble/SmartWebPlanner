package com.smartwebplanner.web;

import com.smartwebplanner.tools.CategoryTools;
import com.smartwebplanner.tools.ToolError;
import com.smartwebplanner.tools.ToolResult;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;

/**
 * GET /api/categories -> the user's categories with event counts
 * PUT /api/categories {"categories":[...]} -> replace the whole list
 */
@WebServlet("/api/categories")
public class CategoriesServlet extends ApiServlet {

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        Integer userId = requireUser(req, resp);
        if (userId == null) return;
        try {
            send(resp, 200, CategoryTools.list(userId));
        } catch (ToolError e) {
            send(resp, ToolResult.error(e.status(), e.getMessage()));
        }
    }

    @Override
    protected void doPut(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        Integer userId = requireUser(req, resp);
        if (userId == null) return;
        try {
            send(resp, 200, CategoryTools.replaceAll(userId, readInput(req)));
        } catch (ToolError e) {
            send(resp, ToolResult.error(e.status(), e.getMessage()));
        }
    }
}
