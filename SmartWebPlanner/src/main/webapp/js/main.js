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
import { api } from "./util/api.js";


initThemeToggle();

/* ---------- Session ---------- */
// Wired before anything that loads data, so logging out works even if loading fails.

const logoutBtn = document.getElementById("logout-btn");
api("session")
  .then(data => { if (data.user) logoutBtn.title = `Logged in as ${data.user.username}`; })
  .catch(() => {}); // tooltip only; nothing to show if it fails

logoutBtn.addEventListener("click", async () => {
  logoutBtn.disabled = true;
  try {
    await api("logout", { method: "POST" });
  } catch (err) {
    console.error(err); // go to the login page anyway
  }
  location.href = "login.html";
});

await CategoryStore.load();

const eventDialog = createEventDialog();
const categoryDialog = createCategoryDialog();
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

/* ---------- Keyboard shortcuts ---------- */

document.addEventListener("keydown", e => {
  if (document.querySelector("dialog[open]") || e.target.matches("input, textarea, select")) return;
  if (e.key === "ArrowLeft") viewState.shiftWeeks(-1);
  if (e.key === "ArrowRight") viewState.shiftWeeks(1);
  if (e.key === "t") viewState.showWeekOf(new Date());
});
