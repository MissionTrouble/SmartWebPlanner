/*
 * Entry point: loads shared data and wires the components together.
 * Components talk through the stores and viewState (which emit "change"),
 * not through each other.
 */
import { CategoryStore } from "./store/categories.js";
import { viewState } from "./state.js";
import { createWeekView } from "./views/week-view.js";
import { createLegend } from "./views/legend.js";
import { createEventDialog } from "./dialogs/event-dialog.js";
import { createCategoryDialog } from "./dialogs/category-dialog.js";
import { initThemeToggle } from "./theme.js";
import { createAgentDialog } from "./dialogs/agent-dialog.js";
import { createTaskDialog } from "./dialogs/task-dialog.js"; 

initThemeToggle();

await CategoryStore.load();

const eventDialog = createEventDialog();
const categoryDialog = createCategoryDialog();
const taskDialog = createTaskDialog(); 
createLegend();
createWeekView({
  onSelectSlot: eventDialog.open,
  onSelectEvent: eventDialog.open,
});

/* ---------- Toolbar ---------- */

document.getElementById("prev-week").addEventListener("click", () => viewState.shiftWeeks(-1));
document.getElementById("next-week").addEventListener("click", () => viewState.shiftWeeks(1));
document.getElementById("today-btn").addEventListener("click", () => viewState.showWeekOf(new Date()));
document.getElementById("new-event-btn").addEventListener("click", () => eventDialog.open(null));
document.getElementById("edit-categories-btn").addEventListener("click", categoryDialog.open);
document.getElementById("agent-btn").addEventListener("click", createAgentDialog().open);
document.getElementById("new-task-btn").addEventListener("click", taskDialog.open);

/* ---------- Keyboard shortcuts ---------- */

document.addEventListener("keydown", e => {
  if (document.querySelector("dialog[open]") || e.target.matches("input, textarea, select")) return;
  if (e.key === "ArrowLeft") viewState.shiftWeeks(-1);
  if (e.key === "ArrowRight") viewState.shiftWeeks(1);
  if (e.key === "t") viewState.showWeekOf(new Date());
});
