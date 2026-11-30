package com.smartwebplanner.agent;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.smartwebplanner.tools.ToolResult;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * The plan / act / observe loop, built on GeminiClient and ToolExecutor.
 *
 *   plan:    send the goal (and everything so far) plus the tool definitions to Gemini
 *   act:     run every function call it returns through ToolExecutor (logged in agent_log)
 *   observe: send the tool results back so the model can re-plan
 *
 * Repeats until the model answers in plain text or MAX_ROUNDS is reached.
 * A failed tool call (e.g. a time conflict) is returned to the model as an
 * error result, so it can retry with different arguments.
 */
public final class PlannerAgent {

    /** Upper bound on plan/act/observe rounds for one goal. */
    static final int MAX_ROUNDS = 14;

    private static final DateTimeFormatter NOW_FORMAT =
        DateTimeFormatter.ofPattern("EEEE yyyy-MM-dd'T'HH:mm", Locale.US);

    private final GeminiClient gemini = new GeminiClient();

    /**
     * Run the agent for one goal.
     * Returns {success, reply, steps:[{round, tool, input, output, success}], rounds, model}.
     */
    public JsonObject run(int userId, String goal) throws AgentException {
        JsonArray contents = new JsonArray();
        contents.add(userText(goal));
        JsonArray steps = new JsonArray();

        for (int round = 1; round <= MAX_ROUNDS; round++) {
            // Plan
            JsonObject modelTurn = ask(contents);
            contents.add(modelTurn);

            JsonArray responseParts = new JsonArray();
            StringBuilder text = new StringBuilder();
            for (JsonElement p : modelTurn.getAsJsonArray("parts")) {
                JsonObject part = p.getAsJsonObject();
                if (part.has("text") && !part.has("thought")) text.append(part.get("text").getAsString());
                if (!part.has("functionCall")) continue;

                // Act
                JsonObject call = part.getAsJsonObject("functionCall");
                String name = call.has("name") ? call.get("name").getAsString() : "";
                JsonObject input = call.has("args") && call.get("args").isJsonObject()
                    ? call.getAsJsonObject("args") : new JsonObject();
                ToolResult result = ToolExecutor.execute(userId, name, input);

                JsonObject step = new JsonObject();
                step.addProperty("round", round);
                step.addProperty("tool", name);
                step.add("input", input);
                step.add("output", result.body());
                step.addProperty("success", result.ok());
                steps.add(step);

                // Observe: the result goes back to the model next round.
                JsonObject functionResponse = new JsonObject();
                if (call.has("id")) functionResponse.add("id", call.get("id"));
                functionResponse.addProperty("name", name);
                functionResponse.add("response", result.body());
                JsonObject responsePart = new JsonObject();
                responsePart.add("functionResponse", functionResponse);
                responseParts.add(responsePart);
            }

            if (responseParts.isEmpty()) {
                // No tool calls: the model is done and this is its answer.
                String reply = text.toString().trim();
                if (!hasWords(reply)) reply = summarize(contents, steps);
                return finish(reply, steps, round, false);
            }
            JsonObject toolTurn = new JsonObject();
            toolTurn.addProperty("role", "user");
            toolTurn.add("parts", responseParts);
            contents.add(toolTurn);
        }
        return finish("I stopped after " + MAX_ROUNDS + " rounds of tool calls without finishing. "
            + "Here is what I did so far.", steps, MAX_ROUNDS, true);
    }

    /**
     * The model finished without a real answer (small models sometimes reply
     * "_" or nothing after tool calls). Ask once more for a plain-text summary
     * with tools disabled; if that is still empty, describe the steps ourselves.
     */
    private String summarize(JsonArray contents, JsonArray steps) {
        try {
            contents.add(userText("Now answer me in plain text: summarize what you found and what you did."));
            JsonObject turn = gemini.generateContent(systemPrompt(), contents, ToolExecutor.declarations(), false);
            StringBuilder text = new StringBuilder();
            for (JsonElement p : turn.getAsJsonArray("parts")) {
                JsonObject part = p.getAsJsonObject();
                if (part.has("text") && !part.has("thought")) text.append(part.get("text").getAsString());
            }
            if (hasWords(text.toString())) return text.toString().trim();
        } catch (IOException | RuntimeException e) {
            System.err.println("[agent] summary request failed: " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return describeSteps(steps);
    }

    /** Last-resort reply built from the tool results. */
    private static String describeSteps(JsonArray steps) {
        if (steps.isEmpty()) return "I couldn't come up with an answer. Try rephrasing your request.";
        StringBuilder sb = new StringBuilder("Here is what I did:");
        for (JsonElement el : steps) {
            JsonObject step = el.getAsJsonObject();
            JsonObject out = step.getAsJsonObject("output");
            sb.append("\n• ").append(step.get("tool").getAsString()).append(": ");
            if (out.has("pending")) {
                sb.append("waiting for your confirmation (").append(out.get("description").getAsString()).append(")");
            } else if (!step.get("success").getAsBoolean()) {
                sb.append("failed (").append(out.has("error") ? out.get("error").getAsString() : "error").append(")");
            } else if (out.has("event") && out.has("events")) {
                sb.append("added \"").append(out.getAsJsonObject("event").get("title").getAsString()).append("\" ")
                    .append(out.get("frequency").getAsString()).append(", ")
                    .append(out.getAsJsonArray("events").size()).append(" entries until ")
                    .append(out.get("repeat_until").getAsString());
            } else if (out.has("event")) {
                JsonObject ev = out.getAsJsonObject("event");
                sb.append("added \"").append(ev.get("title").getAsString()).append("\" ")
                    .append(ev.get("start").getAsString().replace('T', ' ')).append("–")
                    .append(ev.get("end").getAsString().substring(11));
            } else if (out.has("deleted")) {
                sb.append("deleted ").append(out.get("deleted").getAsInt()).append(" item(s)");
            } else if (out.has("event") && out.has("previous")) {
                sb.append("updated \"").append(out.getAsJsonObject("event").get("title").getAsString()).append("\"");
            } else if (out.has("task") && out.has("previous")) {
                sb.append("updated task \"").append(out.getAsJsonObject("task").get("title").getAsString()).append("\"");
            } else if (out.has("task")) {
                sb.append("added task \"").append(out.getAsJsonObject("task").get("title").getAsString()).append("\"");
            } else if (out.has("free")) {
                sb.append("found ").append(out.getAsJsonArray("free").size()).append(" free time slots");
            } else if (out.has("recurrence_id") && out.has("tasks")){
                sb.append("created ").append(out.getAsJsonArray("tasks").size()).append(" recurring tasks"); 
            } else if (out.has("tasks")) {
                sb.append("found ").append(out.getAsJsonArray("tasks").size()).append(" tasks");
            } else if (out.has("events")) {
                sb.append("found ").append(out.getAsJsonArray("events").size()).append(" calendar entries");
            } else if (out.has("categories")) {
                sb.append("found ").append(out.getAsJsonArray("categories").size()).append(" categories");
            } else {
                sb.append("done");
            }
        }
        return sb.toString();
    }

    /** True if the text has at least one letter or digit (so "_" or "" doesn't count). */
    private static boolean hasWords(String s) {
        return s != null && s.chars().anyMatch(Character::isLetterOrDigit);
    }

    /** One Gemini call, with its exceptions turned into AgentException. */
    private JsonObject ask(JsonArray contents) throws AgentException {
        try {
            return gemini.generateContent(systemPrompt(), contents, ToolExecutor.declarations());
        } catch (IllegalStateException e) {
            throw new AgentException(500, e.getMessage());
        } catch (IOException e) {
            throw new AgentException(502, e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AgentException(502, "Interrupted while calling Gemini.");
        }
    }

    private static JsonObject userText(String text) {
        JsonObject part = new JsonObject();
        part.addProperty("text", text);
        JsonArray parts = new JsonArray();
        parts.add(part);
        JsonObject content = new JsonObject();
        content.addProperty("role", "user");
        content.add("parts", parts);
        return content;
    }

    private static JsonObject finish(String reply, JsonArray steps, int rounds, boolean stopped) {
        JsonObject out = ToolResult.success();
        out.addProperty("reply", reply.isEmpty() ? "(The model returned no text.)" : reply);
        out.addProperty("rounds", rounds);
        out.addProperty("stoppedEarly", stopped);
        out.addProperty("model", GeminiClient.model());
        out.add("steps", steps);
        return out;
    }

    private static String systemPrompt() {
        return """
            You are the planning assistant in Smart Web Planner, a calendar for college students.
            The current local date and time is %s. All times are local, in the format YYYY-MM-DDTHH:MM.

            Use the tools to act on the student's real data:
            - Look before you schedule: call get_tasks for their work and get_availability for free time.
            - When creating a task with create_tasks and no duration was given, estimate estimate_minutes.
            - Schedule work blocks with create_event inside free slots, before the task's deadline.
              Link blocks to tasks with task_id.
            - If a tool returns success=false, read the error, fix the arguments and try again,
              or explain the problem to the student if you can't fix it. If the same tool keeps
              failing with the same error (e.g. "Database error"), stop retrying it and tell the student.
            - Tasks are to-dos with a deadline (homework, projects, exams to study for).
              Events are blocks of time on the calendar. Classes, lectures, labs and work shifts
              are events: create them with create_event and category "Class" (or "Work"),
              even if the student calls them tasks.
            - For a class that repeats, use one create_event call with frequency "weekly",
              days listing every weekday it meets (e.g. "mon,wed,fri"), and repeat_until.
              Never make separate calls per weekday or per occurrence.
              Check the step result: the entry count should match the number of meetings.
            - "Next week" means the Monday-to-Sunday week after the current one.
            - To change something that already exists, find its id first (get_events for calendar
              entries, get_tasks for tasks), then call update_event or update_task with only the
              fields that change. Never create a duplicate instead of updating.
            - When the student says they finished a task, set its status to "done" with update_task.
            - Use get_categories when you need to know which categories exist.
            - Locked entries are fixed commitments: never move them unless the student asked to
              move that specific entry.
            - Only delete (delete_event, delete_task) when the student asked to remove something.
              Finished work is marked done, not deleted. To replace entries (e.g. redo a class
              schedule), delete the old ones and then create the new ones once they're confirmed.
            - Some actions are irreversible (every delete, and changing a whole recurring series). Those tools return
              pending=true instead of doing it: the student must press Confirm in the app. Do not
              call the tool again and do not say it is done; tell the student what will change and
              that it is waiting for their confirmation.
            - For recurring tasks (e.g. a weekly assignment), use create_tasks with frequency, deadline, and repeat_until.
            - Supported frequencies are daily, weekly, biweekly, and monthly.
            - The deadline is the first occurrence's deadline.
            - The repeat_until date is inclusive.
            - Biweekly means once every two weeks.
            - If the user request recurrence without specifying an end date, ask for an
              end date before creating the tasks.
            - Do not invent an end date. 
            - Do not create more than 366 occurrences in a series.
            - Use one create_tasks call for an entire recurring series rather than
              separate calls for every occurrence. 
            - Each occurrence has its own task ID and completion status.
            - Use the individual task IDs when scheduling calendar events.
            - Do not confuse creating tasks with scheduling calendar events.
            - Only report successful creation after the tool confirms success.
            When you are finished, reply with a short plain-text summary of what you did.
            The summary must match the tool results exactly: give the real dates that were
            created, and say plainly which requests failed or were not done.
            """.formatted(LocalDateTime.now().format(NOW_FORMAT));
    }
}
