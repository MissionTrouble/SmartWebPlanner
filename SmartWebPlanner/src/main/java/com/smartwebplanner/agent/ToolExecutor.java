/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.smartwebplanner.agent;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.smartwebplanner.tools.AgentLog;
import com.smartwebplanner.tools.Args;
import com.smartwebplanner.tools.EventTools;
import com.smartwebplanner.tools.TaskTools;
import com.smartwebplanner.tools.Tool;
import com.smartwebplanner.tools.ToolError;
import com.smartwebplanner.tools.ToolResult;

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
        "Put a time block on the student's calendar. Fails if it overlaps an existing event, "
            + "so pick a free slot from get_availability. Set task_id to schedule work on a task.",
        new Tool.Schema()
            .prop("title", "string", "Event title, at most 100 characters.")
            .prop("start", "string", "Start, local time, YYYY-MM-DDTHH:MM.")
            .prop("end", "string", "End, local time, YYYY-MM-DDTHH:MM. Must be after start.")
            .prop("category", "string", "Category name, e.g. Task, Class, Work, Other. Default: Task.")
            .prop("task_id", "integer", "Id of the task this block is for (from get_tasks). Optional.")
            .enumProp("priority", "Event priority.", "low", "medium", "high")
            .prop("notes", "string", "Optional notes, at most 500 characters.")
            .required("title", "start", "end")
            .build(),
        EventTools::createEvent);

    private static final Tool[] TOOLS = {GET_TASKS, CREATE_TASKS, GET_AVAILABILITY, CREATE_EVENT};

    public static boolean isSupportedTool(String toolName){

        if (toolName == null){
            return false;
        }


        // Define valid tools agent can request
        switch (toolName){
            case "get_tasks":
            case "create_tasks":
            case "get_availability":
            case "create_event":
                return true;

            default:
                return false;
        }
    }

    /** All tools as Gemini functionDeclarations. */
    public static JsonArray declarations(){
        JsonArray declarations = new JsonArray();
        for (Tool tool : TOOLS){
            declarations.add(tool.declaration());
        }
        return declarations;
    }

    /**
     * Run a tool for a logged-in user and record the call in agent_log.
     * Never throws: failures come back as {"success": false, "error": ...}
     * with a 4xx/5xx status, so the agent can show them to the model.
     */
    public static ToolResult execute(int userId, String toolName, JsonObject input){
        ToolResult result;
        if (!isSupportedTool(toolName)){
            result = ToolResult.error(404, "Unknown tool: " + toolName);
        } else {
            try {
                JsonObject body = find(toolName).handler().run(userId, new Args(input));
                result = new ToolResult(200, body);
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

    private static Tool find(String toolName){
        for (Tool tool : TOOLS){
            if (tool.name().equals(toolName)) return tool;
        }
        throw new IllegalArgumentException(toolName);
    }
}
