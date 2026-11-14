package com.smartwebplanner.web;

import com.smartwebplanner.agent.ToolExecutor;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;

/** GET /api/availability?start=&end=&min_minutes= -> get_availability (free slots + busy blocks) */
@WebServlet("/api/availability")
public class AvailabilityServlet extends ApiServlet {

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        runTool(req, resp, ToolExecutor.GET_AVAILABILITY);
    }
}
