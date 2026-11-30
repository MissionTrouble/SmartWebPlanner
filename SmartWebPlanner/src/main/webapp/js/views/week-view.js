/*
 * Weekly calendar view.
 * Renders a Monday–Sunday time grid and places events from EventStore on it.
 * Re-renders itself whenever the events, categories or shown week change.
 *
 * Positioning is done in CSS from per-element custom properties (--start,
 * --dur, --col, --cols), so changing --hour-height needs no JS.
 * Unlocked entries can be dragged to a new time/day (see drag-move.js).
 */
import { EventStore } from "../store/events.js";
import { CategoryStore } from "../store/categories.js";
import { viewState } from "../state.js";
import { piecesByDay, layoutDay } from "./layout.js";
import { enableDragMove } from "./drag-move.js";
import {
  MINUTES_PER_DAY, pad, addDays, sameDay, minutesSinceMidnight, toDateStr,
  formatTime, formatMinutes, isoWeek, formatWeekRange, shiftLocalISO,
} from "../util/dates.js";
import { userMessage } from "../util/errors.js";

const DAY_NAMES = ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"];
const DAY_COUNT = DAY_NAMES.length;
const SNAP_MINUTES = 15;
const DEFAULT_SCROLL_HOUR = 7;

/**
 * @param {object} handlers
 * @param {(slot: {start: string, end: string}) => void} handlers.onSelectSlot
 *        Empty grid space was clicked.
 * @param {(event: object) => void} handlers.onSelectEvent
 *        An existing event was clicked.
 */
export function createWeekView({ onSelectSlot, onSelectEvent }) {
  const headerEl = document.getElementById("calendar-header");
  const bodyEl = document.getElementById("calendar-body");
  const gutterEl = document.getElementById("time-gutter");
  const daysEl = document.getElementById("days");
  const weekLabelEl = document.getElementById("week-label");
  const weekRangeEl = document.getElementById("week-range");
  const errorEl = document.getElementById("calendar-error");

  let shownEvents = new Map(); // id -> event currently on screen

  // One message line, shared by load and move failures. A successful load
  // only clears its own kind of message.
  let errorKind = null;
  function showError(kind, msg) {
    errorKind = kind;
    errorEl.textContent = msg;
    errorEl.hidden = false;
  }
  function clearError(kind) {
    if (kind && kind !== errorKind) return;
    errorKind = null;
    errorEl.hidden = true;
  }

  /* ---------- Static grid (built once) ---------- */

  for (let h = 0; h < 24; h++) {
    const label = document.createElement("div");
    label.className = "time-label";
    label.textContent = `${pad(h)}:00`;
    gutterEl.appendChild(label);
  }

  /* ---------- Per-week rendering ---------- */

  function renderHeader(weekStart) {
    headerEl.innerHTML = "<div></div>"; // corner above the time gutter
    const today = new Date();
    for (let i = 0; i < DAY_COUNT; i++) {
      const d = addDays(weekStart, i);
      const cell = document.createElement("div");
      cell.className = "day-header" + (sameDay(d, today) ? " today" : "");
      cell.innerHTML = `<span class="date">${pad(d.getDate())}</span><span class="dow">${DAY_NAMES[i]}</span>`;
      headerEl.appendChild(cell);
    }
    weekLabelEl.textContent = `Week ${isoWeek(weekStart)}`;
    weekRangeEl.textContent = formatWeekRange(weekStart);
  }

  function renderColumns(weekStart) {
    daysEl.innerHTML = "";
    const today = new Date();
    for (let i = 0; i < DAY_COUNT; i++) {
      const d = addDays(weekStart, i);
      const col = document.createElement("div");
      col.className = "day-column" + (sameDay(d, today) ? " today" : "");
      col.dataset.date = toDateStr(d);
      daysEl.appendChild(col);
    }
  }

  function renderEvents(weekStart, events) {
    shownEvents = new Map(events.map(ev => [ev.id, ev]));
    const columns = daysEl.children;
    piecesByDay(events, weekStart, DAY_COUNT).forEach((pieces, dayIndex) => {
      for (const p of layoutDay(pieces)) {
        const { ev } = p;
        const el = document.createElement("div");
        el.className = "event" +
          (ev.priority === "high" ? " priority-high" : "") +
          (ev.locked ? "" : " movable");
        el.dataset.id = ev.id;
        el.style.setProperty("--c", CategoryStore.color(ev.type));
        el.style.setProperty("--start", p.startMin);
        el.style.setProperty("--dur", p.endMin - p.startMin);
        el.style.setProperty("--col", p.col);
        el.style.setProperty("--cols", p.colCount);

        const title = document.createElement("div");
        title.className = "title";
        title.textContent = ev.title;
        const time = document.createElement("div");
        time.className = "time";
        time.textContent = `${formatTime(new Date(ev.start))} – ${formatTime(new Date(ev.end))}`;
        el.append(title, time);
        el.title = `${ev.title}\n${time.textContent}${ev.notes ? "\n" + ev.notes : ""}`;

        columns[dayIndex].appendChild(el);
      }
    });
  }

  function renderNowLine() {
    daysEl.querySelectorAll(".now-line").forEach(n => n.remove());
    const now = new Date();
    const col = daysEl.querySelector(`[data-date="${toDateStr(now)}"]`);
    if (!col) return;
    const line = document.createElement("div");
    line.className = "now-line";
    line.style.setProperty("--start", minutesSinceMidnight(now));
    col.appendChild(line);
  }

  // Fetch first, then rebuild, so the grid never sits empty while waiting.
  // A newer render supersedes an older one whose data arrives late.
  let renderToken = 0;
  async function render() {
    const token = ++renderToken;
    const weekStart = viewState.weekStart;
    let events;
    try {
      events = await EventStore.list(weekStart, addDays(weekStart, DAY_COUNT));
      if (token !== renderToken) return;
      clearError("load");
    } catch (err) {
      if (token !== renderToken) return;
      showError("load", userMessage(err, "load entries for this week"));
      events = []; // still draw the week header and an empty grid
    }
    renderHeader(weekStart);
    renderColumns(weekStart);
    renderEvents(weekStart, events);
    renderNowLine();
  }

  // Several changes in one tick (e.g. reassign events + save categories)
  // collapse into a single render.
  let renderQueued = false;
  function scheduleRender() {
    if (renderQueued) return;
    renderQueued = true;
    queueMicrotask(() => {
      renderQueued = false;
      render();
    });
  }

  /* ---------- Input ---------- */

  daysEl.addEventListener("click", e => {
    const eventEl = e.target.closest(".event");
    if (eventEl) {
      onSelectEvent(shownEvents.get(eventEl.dataset.id));
      return;
    }
    const col = e.target.closest(".day-column");
    if (!col) return;

    // Convert click position into a snapped start time on that day.
    const rect = col.getBoundingClientRect();
    const minutes = (e.clientY - rect.top) / rect.height * MINUTES_PER_DAY;
    const snapped = Math.floor(minutes / SNAP_MINUTES) * SNAP_MINUTES;
    const startMin = Math.min(snapped, 23 * 60);
    const endMin = Math.min(startMin + 60, MINUTES_PER_DAY - SNAP_MINUTES);
    const date = col.dataset.date;
    onSelectSlot({
      start: `${date}T${formatMinutes(startMin)}`,
      end: `${date}T${formatMinutes(endMin)}`,
    });
  });

  enableDragMove({
    daysEl,
    scrollEl: bodyEl,
    snapMinutes: SNAP_MINUTES,
    getEvent: id => shownEvents.get(id),
    onStart: () => clearError("move"),
    onCancel: scheduleRender,
    onDrop: async (ev, delta) => {
      if (!delta) return scheduleRender(); // dropped where it started
      try {
        // Saving emits "change", which re-renders.
        await EventStore.save({
          ...ev,
          start: shiftLocalISO(ev.start, delta),
          end: shiftLocalISO(ev.end, delta),
        });
      } catch (err) {
        showError("move", userMessage(err, "move this entry"));
        scheduleRender(); // snap back
      }
    },
  });

  /* ---------- Wiring ---------- */

  viewState.on("change", scheduleRender);
  EventStore.on("change", scheduleRender);
  CategoryStore.on("change", scheduleRender);
  setInterval(renderNowLine, 60 * 1000);

  bodyEl.scrollTop = DEFAULT_SCROLL_HOUR * gutterEl.offsetHeight / 24;
  render();

  return { refresh: scheduleRender };
}
