package com.smartwebplanner.web;

import com.smartwebplanner.agent.ToolExecutor;
import com.smartwebplanner.tools.EventTools;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;

/**
 * GET    /api/events?start=&end=            -> events in a range (calendar UI)
 * POST   /api/events  title, start, end ... -> create_event (agent tool, logged)
 * PUT    /api/events  id, title, ...        -> edit an entry (calendar UI)
 * DELETE /api/events?id=                    -> delete an entry (calendar UI)
 */
@WebServlet("/api/events")
public class EventsServlet extends ApiServlet {

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        runUiAction(req, resp, EventTools::listEvents);
    }

    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        runTool(req, resp, ToolExecutor.CREATE_EVENT);
    }

    @Override
    protected void doPut(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        runUiAction(req, resp, EventTools::updateEvent);
    }

    @Override
    protected void doDelete(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        runUiAction(req, resp, EventTools::deleteEvent);
    }
}
