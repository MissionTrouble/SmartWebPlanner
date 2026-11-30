/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.smartwebplanner.agent;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.smartwebplanner.tools.AgentLog;
import com.smartwebplanner.tools.Args;
import com.smartwebplanner.tools.CategoryTools;
import com.smartwebplanner.tools.EventTools;
import com.smartwebplanner.tools.TaskTools;
import com.smartwebplanner.tools.Tool;
import com.smartwebplanner.tools.ToolError;
import com.smartwebplanner.tools.ToolResult;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The tools the agent can request: their definitions (sent to Gemini), the
 * check that a requested tool is supported, and execution against the
 * database. Every execution is written to agent_log, whether the call came
 * from the agent or from a REST endpoint.
 *
 */
public class ToolExecutor {

    public static final Tool GET_TASKS = new Tool(
        "get_tasks",
        "Retrieve the authenticated student's tasks, including deadlines, priorities "
            + "and time estimates, ordered by deadline.",
        new Tool.Schema()
            .enumProp("status", "Which tasks to return. 'open' (default) means not done.",
                "open", "todo", "in_progress", "done", "all")
            .build(),
        TaskTools::getTasks);

    public static final Tool CREATE_TASKS = new Tool(
        "create_tasks",
        "Create one task or a recurring series of tasks "
            + "in the student's task list. If the student didn't say how long it "
            + "takes, estimate estimate_minutes yourself. "
            + "For recurring tasks, provide a deadline, frequency, "
            + "and repeat_until date.",
        new Tool.Schema()
            .prop("title", "string", "Short task name, at most 100 characters.")
            .prop("deadline", "string", "When it is due, local time, format YYYY-MM-DDTHH:MM. Optional."
            + "For recurring tasks, this is the first deadline and is required.")
            .prop("estimate_minutes", "integer", "Estimated minutes needed to finish the task (1-6000).")
            .enumProp("priority", "Task priority.", "low", "medium", "high")
            .prop("notes", "string", "Optional notes, at most 500 characters.")
            .enumProp("frequency", "Optional recurrence frequency. Omit for ordinary tasks.",
                    "daily", "weekly", "biweekly", "monthly")
            .prop("days", "string", "With weekly or biweekly: every weekday it is due on, "
                    + "comma-separated, e.g. \"mon,wed,fri\".")
            .prop("repeat_until", "string", "Inclusive recurrence end date in YYYY-MM-DD format. "
            + "Required when frequency is provided. Maximum 366 occurrences.")
            .required("title")
            .build(),
        TaskTools::createTask);

    public static final Tool GET_AVAILABILITY = new Tool(
        "get_availability",
        "Find the student's free time: returns busy calendar blocks (classes, work, scheduled "
            + "tasks) and the free slots between them, between 08:00 and 22:00 by default. "
            + "Defaults to now through the next 7 days.",
        new Tool.Schema()
            .prop("start", "string", "Range start, local time, YYYY-MM-DDTHH:MM. Default: now.")
            .prop("end", "string", "Range end, local time, YYYY-MM-DDTHH:MM. Default: 7 days ahead.")
            .prop("min_minutes", "integer", "Only return free slots at least this long (default 30).")
            .prop("day_start_hour", "integer", "Earliest hour to consider each day (default 8).")
            .prop("day_end_hour", "integer", "Latest hour to consider each day (default 22).")
            .build(),
        EventTools::getAvailability);

    public static final Tool CREATE_EVENT = new Tool(
        "create_event",
        "Put a time block on the student's calendar, once or as a recurring series "
            + "(classes, work shifts, other fixed weekly commitments). Fails if any occurrence "
            + "overlaps an existing event, so pick a free slot from get_availability. "
            + "Set task_id to schedule work on a task.",
        new Tool.Schema()
            .prop("title", "string", "Event title, at most 100 characters.")
            .prop("start", "string", "Start of the (first) occurrence, local time, YYYY-MM-DDTHH:MM.")
            .prop("end", "string", "End of the (first) occurrence, local time, YYYY-MM-DDTHH:MM. Must be after start.")
            .prop("category", "string", "Category name, e.g. Task, Class, Work, Other. Default: Task.")
            .prop("task_id", "integer", "Id of the task this block is for (from get_tasks). Optional.")
            .enumProp("priority", "Event priority.", "low", "medium", "high")
            .prop("notes", "string", "Optional notes, at most 500 characters.")
            .enumProp("frequency", "Repeat the event. Omit for a one-time event.",
                "daily", "weekly", "biweekly", "monthly")
            .prop("days", "string", "With weekly or biweekly: every weekday the event happens on, "
                + "comma-separated, e.g. \"mon,wed,fri\" or \"tue,thu\". One call covers all the days; "
                + "start/end give the time of day and the first date to begin from.")
            .prop("repeat_until", "string", "Inclusive last date of the series, YYYY-MM-DD. "
                + "Required when frequency is given. Maximum 366 occurrences.")
            .required("title", "start", "end")
            .build(),
        EventTools::createEvent);

    public static final Tool GET_EVENTS = new Tool(
        "get_events",
        "List the student's calendar entries in a date range, with their event_id, category, "
            + "task_id, recurrence_id (set if part of a recurring series), notes and locked flag. "
            + "Use it to find the event_id before update_event. Defaults to the next 7 days.",
        new Tool.Schema()
            .prop("start", "string", "Range start, local time, YYYY-MM-DDTHH:MM. Default: today 00:00.")
            .prop("end", "string", "Range end, local time, YYYY-MM-DDTHH:MM. Default: 7 days after start. "
                + "At most 62 days after start.")
            .build(),
        EventTools::listEvents);

    public static final Tool GET_CATEGORIES = new Tool(
        "get_categories",
        "List the student's calendar categories (name, category_id, colour, number of entries). "
            + "Use the exact names with create_event and update_event.",
        new Tool.Schema().build(),
        (userId, args) -> CategoryTools.list(userId));

    public static final Tool UPDATE_EVENT = new Tool(
        "update_event",
        "Change an existing calendar entry. Only the fields you give change. Giving a new start "
            + "without an end keeps the entry's length. Locked entries can't be moved unless you also "
            + "pass locked=false, which you may only do when the student asked to move that entry. "
            + "With apply_to_series=true on a recurring entry, every entry in the series changes "
            + "(each one shifted by the same amount); that waits for the student to confirm.",
        new Tool.Schema()
            .prop("event_id", "integer", "Id of the entry to change (from get_events).")
            .prop("title", "string", "New title, at most 100 characters.")
            .prop("start", "string", "New start, local time, YYYY-MM-DDTHH:MM.")
            .prop("end", "string", "New end, local time, YYYY-MM-DDTHH:MM.")
            .prop("category", "string", "New category name (see get_categories).")
            .enumProp("priority", "New priority.", "low", "medium", "high")
            .prop("notes", "string", "New notes (replaces the old notes), at most 500 characters.")
            .prop("locked", "boolean", "Lock (true) or unlock (false) the entry.")
            .prop("apply_to_series", "boolean", "Change every entry in this entry's recurring series. Default false.")
            .required("event_id")
            .build(),
        EventTools::patchEvent,
        EventTools::describeSeriesUpdate);

    public static final Tool UPDATE_TASK = new Tool(
        "update_task",
        "Change an existing task. Only the fields you give change. Use status \"done\" when the "
            + "student says they finished something. status and deadline always apply to this one task. "
            + "With apply_to_series=true on a recurring task, title, estimate_minutes, priority and notes "
            + "change for every task in the series; that waits for the student to confirm.",
        new Tool.Schema()
            .prop("task_id", "integer", "Id of the task to change (from get_tasks).")
            .prop("title", "string", "New title, at most 100 characters.")
            .prop("deadline", "string", "New deadline, local time, YYYY-MM-DDTHH:MM.")
            .prop("estimate_minutes", "integer", "New estimate in minutes (1-6000).")
            .enumProp("priority", "New priority.", "low", "medium", "high")
            .enumProp("status", "New status.", "todo", "in_progress", "done")
            .prop("notes", "string", "New notes (replaces the old notes), at most 500 characters.")
            .prop("apply_to_series", "boolean", "Apply title/estimate/priority/notes to the whole recurring series. Default false.")
            .required("task_id")
            .build(),
        TaskTools::updateTask,
        TaskTools::describeSeriesUpdate);

    public static final Tool DELETE_EVENT = new Tool(
        "delete_event",
        "Delete a calendar entry, or with apply_to_series=true every entry in its recurring series. "
            + "Always waits for the student to confirm. Only use it when the student asked to remove it.",
        new Tool.Schema()
            .prop("event_id", "integer", "Id of the entry to delete (from get_events).")
            .prop("apply_to_series", "boolean", "Delete every entry in this entry's recurring series. Default false.")
            .required("event_id")
            .build(),
        EventTools::deleteEventTool,
        EventTools::describeDelete);

    public static final Tool DELETE_TASK = new Tool(
        "delete_task",
        "Delete a task, or with apply_to_series=true every task in its recurring series. Calendar "
            + "blocks scheduled for it stay on the calendar. Always waits for the student to confirm. "
            + "Only use it when the student asked to remove it; for finished work use update_task "
            + "with status \"done\" instead.",
        new Tool.Schema()
            .prop("task_id", "integer", "Id of the task to delete (from get_tasks).")
            .prop("apply_to_series", "boolean", "Delete every task in this task's recurring series. Default false.")
            .required("task_id")
            .build(),
        TaskTools::deleteTask,
        TaskTools::describeDelete);

    private static final Map<String, Tool> TOOLS = new LinkedHashMap<>();
    static {
        for (Tool t : new Tool[] {GET_TASKS, CREATE_TASKS, UPDATE_TASK, DELETE_TASK, GET_AVAILABILITY,
                GET_EVENTS, GET_CATEGORIES, CREATE_EVENT, UPDATE_EVENT, DELETE_EVENT}) {
            TOOLS.put(t.name(), t);
        }
    }

    public static boolean isSupportedTool(String toolName){
        return toolName != null && TOOLS.containsKey(toolName);
    }

    /** All tools as Gemini functionDeclarations. */
    public static JsonArray declarations(){
        JsonArray declarations = new JsonArray();
        for (Tool tool : TOOLS.values()){
            declarations.add(tool.declaration());
        }
        return declarations;
    }

    /**
     * Run a tool for a logged-in user and record the call in agent_log.
     * Never throws: failures come back as {"success": false, "error": ...}
     * with a 4xx/5xx status, so the agent can show them to the model.
     *
     * An irreversible call (the tool's confirmation check returns a
     * description) is not run: it is stored as a pending action and the
     * result is 202 {"success": false, "pending": true, "confirmation_id",
     * "description", "message"}. Only {@link #confirm} (the user, from the UI)
     * can run it.
     */
    public static ToolResult execute(int userId, String toolName, JsonObject input){
        ToolResult result;
        Tool tool = toolName == null ? null : TOOLS.get(toolName);
        if (tool == null){
            result = ToolResult.error(404, "Unknown tool: " + toolName);
        } else {
            try {
                String description = tool.confirmationFor(userId, new Args(input));
                result = description == null
                    ? run(userId, tool, input)
                    : pending(PendingActions.add(userId, toolName, input, description));
            } catch (ToolError e){
                result = ToolResult.error(e.status(), e.getMessage());
            } catch (RuntimeException e){
                e.printStackTrace();
                result = ToolResult.error(500, "Internal error running " + toolName + ".");
            }
        }
        AgentLog.write(userId, toolName, String.valueOf(input), result.body().toString(), result.ok());
        return result;
    }

    /**
     * The user confirmed a pending action: run it now, skipping the
     * confirmation check, and log it as "<tool> (confirmed)".
     */
    public static ToolResult confirm(int userId, String confirmationId){
        PendingActions.Pending p = PendingActions.take(userId, confirmationId);
        if (p == null){
            return ToolResult.error(404, "That action has expired or was already handled. Ask the planner again.");
        }
        ToolResult result;
        try {
            result = run(userId, TOOLS.get(p.toolName()), p.input());
        } catch (ToolError e){
            result = ToolResult.error(e.status(), e.getMessage());
        } catch (RuntimeException e){
            e.printStackTrace();
            result = ToolResult.error(500, "Internal error running " + p.toolName() + ".");
        }
        AgentLog.write(userId, p.toolName() + " (confirmed)", String.valueOf(p.input()),
            result.body().toString(), result.ok());
        return result;
    }

    /** The user declined a pending action: forget it. */
    public static ToolResult cancel(int userId, String confirmationId){
        PendingActions.Pending p = PendingActions.take(userId, confirmationId);
        if (p != null){
            AgentLog.write(userId, p.toolName() + " (cancelled)", String.valueOf(p.input()), null, true);
        }
        JsonObject out = ToolResult.success();
        out.addProperty("cancelled", p != null);
        return new ToolResult(200, out);
    }

    private static ToolResult run(int userId, Tool tool, JsonObject input) throws ToolError {
        return new ToolResult(200, tool.handler().run(userId, new Args(input)));
    }

    private static ToolResult pending(PendingActions.Pending p){
        JsonObject out = new JsonObject();
        out.addProperty("success", false);
        out.addProperty("pending", true);
        out.addProperty("confirmation_id", p.id());
        out.addProperty("description", p.description());
        out.addProperty("message", "Not done yet: this is irreversible, so it waits for the student to "
            + "confirm it in the app. Do not call it again. Tell the student what will happen "
            + "and that they need to press Confirm.");
        return new ToolResult(202, out);
    }
}
