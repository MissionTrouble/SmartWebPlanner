/*
 * "Ask AI" dialog: sends a goal to the AgentServlet (POST /api/agent) and
 * shows the model's reply plus every tool call it made. Refreshes the
 * calendar when the agent created something.
 */
import { EventStore } from "../store/events.js";
import { api } from "../util/api.js";

const WRITE_TOOLS = ["create_event", "create_tasks", "update_event", "update_task", "delete_event", "delete_task"];

/** The tool ran and changed something (not failed, not waiting for confirmation). */
const changedData = s => s.success && !s.output?.pending && WRITE_TOOLS.includes(s.tool);

export function createAgentDialog() {
  const dialog = document.getElementById("agent-dialog");
  const form = document.getElementById("agent-form");
  const goal = document.getElementById("agent-goal");
  const askBtn = document.getElementById("agent-ask-btn");
  const status = document.getElementById("agent-status");
  const result = document.getElementById("agent-result");
  const reply = document.getElementById("agent-reply");
  const steps = document.getElementById("agent-steps");

  function open() {
    status.hidden = true;
    dialog.showModal();
    goal.focus();
  }

  // Example goals fill the box.
  dialog.querySelectorAll("[data-example]").forEach(btn =>
    btn.addEventListener("click", () => {
      goal.value = btn.dataset.example;
      goal.focus();
    }));

  // Enter sends, Shift+Enter adds a new line.
  goal.addEventListener("keydown", e => {
    if (e.key === "Enter" && !e.shiftKey) {
      e.preventDefault();
      form.requestSubmit();
    }
  });

  document.getElementById("agent-close-btn").addEventListener("click", () => dialog.close());

  form.addEventListener("submit", async e => {
    e.preventDefault();
    const text = goal.value.trim();
    if (!text) return;

    askBtn.disabled = true;
    result.hidden = true;
    showStatus("Thinking… (the agent may call several tools)", false);
    try {
      const data = await api("agent", { method: "POST", body: { goal: text } });
      status.hidden = true;
      render(data);
      if (data.steps.some(changedData)) EventStore.emit("change");
    } catch (err) {
      console.error(err);
      showStatus(err.message || "The agent couldn't finish. Please try again.", true);
    } finally {
      askBtn.disabled = false;
    }
  });

  function showStatus(message, isError) {
    status.textContent = message;
    status.classList.toggle("form-error", isError);
    status.hidden = false;
  }

  function render(data) {
    reply.textContent = data.reply;
    steps.innerHTML = "";
    for (const step of data.steps) {
      const pending = !!step.output?.pending;
      const li = document.createElement("li");
      li.className = "agent-step" + (pending ? " pending" : step.success ? "" : " failed");

      const details = document.createElement("details");
      const summary = document.createElement("summary");
      const name = document.createElement("code");
      name.textContent = step.tool;
      summary.append(pending ? "? " : step.success ? "✓ " : "✗ ", name, " " + describe(step));

      const io = document.createElement("pre");
      io.textContent = "input:  " + JSON.stringify(step.input, null, 2)
        + "\noutput: " + JSON.stringify(step.output, null, 2);
      details.append(summary, io);
      li.append(details);
      if (pending) li.append(confirmBox(step.output));
      steps.append(li);
    }
    document.getElementById("agent-steps-head").hidden = data.steps.length === 0;
    result.hidden = false;
  }

  /**
   * Confirm / Cancel for an irreversible action the agent proposed. The
   * server holds the action; only these buttons can run or discard it.
   */
  function confirmBox(out) {
    const box = document.createElement("div");
    box.className = "agent-confirm";
    const text = document.createElement("p");
    text.textContent = out.description;
    const confirmBtn = document.createElement("button");
    confirmBtn.type = "button";
    confirmBtn.className = "stamp";
    confirmBtn.textContent = "Confirm";
    const cancelBtn = document.createElement("button");
    cancelBtn.type = "button";
    cancelBtn.className = "tab";
    cancelBtn.textContent = "Cancel";
    const outcome = document.createElement("p");
    outcome.className = "agent-confirm-outcome";
    outcome.hidden = true;

    async function decide(action) {
      confirmBtn.disabled = cancelBtn.disabled = true;
      try {
        const res = await api(`agent/${action}`, { method: "POST", body: { confirmation_id: out.confirmation_id } });
        outcome.textContent = action === "confirm"
          ? `Done${res.deleted != null ? `: ${res.deleted} deleted` : res.updated ? `: ${res.updated} updated` : ""}.`
          : "Cancelled. Nothing was changed.";
        outcome.classList.remove("form-error");
        confirmBtn.hidden = cancelBtn.hidden = true;
        if (action === "confirm") EventStore.emit("change");
      } catch (err) {
        console.error(err);
        outcome.textContent = err.message || "Couldn't complete that. Please try again.";
        outcome.classList.add("form-error");
        confirmBtn.disabled = cancelBtn.disabled = false;
      }
      outcome.hidden = false;
    }
    confirmBtn.addEventListener("click", () => decide("confirm"));
    cancelBtn.addEventListener("click", () => decide("cancel"));

    const actions = document.createElement("div");
    actions.className = "agent-confirm-actions";
    actions.append(cancelBtn, confirmBtn);
    box.append(text, actions, outcome);
    return box;
  }

  /** One-line summary of a tool call's result. */
  function describe(step) {
    const out = step.output || {};
    if (out.pending) return "— waiting for your confirmation";
    if (!step.success) return "— " + (out.error || "failed");
    if (out.previous && out.event) return `— updated “${out.event.title}” ${out.event.start.replace("T", " ")}–${out.event.end.slice(11)}${out.updated > 1 ? ` (${out.updated} entries)` : ""}`;
    if (out.previous && out.task) return `— updated task “${out.task.title}”${out.updated > 1 ? ` (${out.updated} tasks)` : ""}`;
    if (Array.isArray(out.categories)) return `— ${out.categories.length} categories`;
    if (Array.isArray(out.events) && !out.event) return `— found ${out.events.length} entries`;
    if (out.event && Array.isArray(out.events)) return `— added “${out.event.title}” ${out.frequency}, ${out.events.length} entries from ${out.event.start.replace("T", " ")} until ${out.repeat_until}`;
    if (out.event) return `— added “${out.event.title}” ${out.event.start.replace("T", " ")}–${out.event.end.slice(11)}`;
    if (out.task) return `— added task “${out.task.title}”`;
    if (Array.isArray(out.free)) return `— ${out.free.length} free slots, ${out.busy.length} busy`;
    if (out.recurrence_id != null && Array.isArray(out.tasks)) return `— created ${out.tasks.length} recurring tasks`;
    if (typeof out.count === "number") return `— found ${out.count}`;
    return "";
  }

  return { open };
}
