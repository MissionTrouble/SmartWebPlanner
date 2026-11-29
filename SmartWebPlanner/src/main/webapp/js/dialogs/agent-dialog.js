/*
 * "Ask AI" dialog: sends a goal to the AgentServlet (POST /api/agent) and
 * shows the model's reply plus every tool call it made. Refreshes the
 * calendar when the agent created something.
 */
import { EventStore } from "../store/events.js";
import { api } from "../util/api.js";

const WRITE_TOOLS = ["create_event", "create_tasks"];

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
      if (data.steps.some(s => s.success && WRITE_TOOLS.includes(s.tool))) EventStore.emit("change");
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
      const li = document.createElement("li");
      li.className = "agent-step" + (step.success ? "" : " failed");

      const details = document.createElement("details");
      const summary = document.createElement("summary");
      const name = document.createElement("code");
      name.textContent = step.tool;
      summary.append(step.success ? "✓ " : "✗ ", name, " " + describe(step));

      const io = document.createElement("pre");
      io.textContent = "input:  " + JSON.stringify(step.input, null, 2)
        + "\noutput: " + JSON.stringify(step.output, null, 2);
      details.append(summary, io);
      li.append(details);
      steps.append(li);
    }
    document.getElementById("agent-steps-head").hidden = data.steps.length === 0;
    result.hidden = false;
  }

  /** One-line summary of a tool call's result. */
  function describe(step) {
    const out = step.output || {};
    if (!step.success) return "— " + (out.error || "failed");
    if (out.event) return `— added “${out.event.title}” ${out.event.start.replace("T", " ")}–${out.event.end.slice(11)}`;
    if (out.task) return `— added task “${out.task.title}”`;
    if (Array.isArray(out.free)) return `— ${out.free.length} free slots, ${out.busy.length} busy`;
    if (out.recurrence_id !== null && Array.isArray(out.tasks)) return `- created ${out.tasks.length} recurring tasks`;
    if (typeof out.count === "number") return `— found ${out.count}`;
    return "";
  }

  return { open };
}
