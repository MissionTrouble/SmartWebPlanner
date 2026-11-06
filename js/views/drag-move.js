/*
 * Drag-to-move for unlocked entries in a time grid.
 *
 * Works in "grid minutes": column index * 1440 + minutes into that day, so a
 * drag can cross days. The drag is tracked as a snapped minute delta, which is
 * applied to the event's real start/end when dropped (keeps its duration and
 * handles entries that span midnight). Only the DOM preview lives here;
 * saving is up to the caller.
 */
import { MINUTES_PER_DAY, formatTime, shiftLocalISO } from "../util/dates.js";

const DRAG_THRESHOLD_PX = 5;   // smaller movements still count as a click
const AUTOSCROLL_EDGE_PX = 40;
const AUTOSCROLL_STEP_PX = 12;

/**
 * @param {object}   opts
 * @param {Element}  opts.daysEl     container whose children are the day columns
 * @param {Element}  opts.scrollEl   scrollable ancestor (for auto-scroll)
 * @param {number}   opts.snapMinutes
 * @param {(id: string) => object|undefined} opts.getEvent
 * @param {(ev: object, deltaMinutes: number) => void} opts.onDrop
 *        Called after a drag ends (delta may be 0). Should save and/or re-render.
 * @param {() => void} opts.onCancel  Drag aborted (Escape); should re-render.
 * @param {() => void} [opts.onStart]
 */
export function enableDragMove({ daysEl, scrollEl, snapMinutes, getEvent, onDrop, onCancel, onStart }) {
  let drag = null;

  /** Pointer position -> grid minute, clamped to the grid. */
  function gridMinuteAt(x, y) {
    const cols = daysEl.children;
    const rect = daysEl.getBoundingClientRect();
    const fx = Math.min(Math.max((x - rect.left) / rect.width, 0), 0.9999);
    const day = Math.floor(fx * cols.length);
    const colRect = cols[day].getBoundingClientRect();
    const fy = Math.min(Math.max((y - colRect.top) / colRect.height, 0), 0.9999);
    return day * MINUTES_PER_DAY + fy * MINUTES_PER_DAY;
  }

  function pieceGridStart(el) {
    const day = Array.prototype.indexOf.call(daysEl.children, el.parentElement);
    return day * MINUTES_PER_DAY + Number(el.style.getPropertyValue("--start"));
  }

  daysEl.addEventListener("pointerdown", e => {
    if (e.button !== 0 || drag) return;
    const el = e.target.closest(".event");
    const ev = el && getEvent(el.dataset.id);
    if (!ev || ev.locked) return;
    drag = {
      el, ev,
      pointerId: e.pointerId,
      startX: e.clientX,
      startY: e.clientY,
      grabMinute: gridMinuteAt(e.clientX, e.clientY),
      pieceStart: pieceGridStart(el),
      delta: 0,
      active: false,
    };
  });

  daysEl.addEventListener("pointermove", e => {
    if (!drag || e.pointerId !== drag.pointerId) return;
    if (!drag.active) {
      if (Math.hypot(e.clientX - drag.startX, e.clientY - drag.startY) < DRAG_THRESHOLD_PX) return;
      begin();
    }
    autoScroll(e.clientY);
    update(e.clientX, e.clientY);
  });

  daysEl.addEventListener("pointerup", e => {
    if (!drag || e.pointerId !== drag.pointerId) return;
    if (!drag.active) { drag = null; return; } // plain click; let it through
    const { ev, delta } = drag;
    end();
    swallowNextClick();
    onDrop(ev, delta);
  });

  daysEl.addEventListener("pointercancel", cancel);
  daysEl.addEventListener("lostpointercapture", cancel);
  document.addEventListener("keydown", e => {
    if (e.key === "Escape" && drag?.active) cancel();
  });

  function begin() {
    drag.active = true;
    daysEl.setPointerCapture(drag.pointerId);
    document.body.classList.add("is-dragging");
    drag.el.classList.add("dragging");
    // Full width while dragging; the real layout comes back on re-render.
    drag.el.style.setProperty("--col", 0);
    drag.el.style.setProperty("--cols", 1);
    // Other pieces of the same entry (it spans midnight) fade out.
    for (const other of daysEl.querySelectorAll(`.event[data-id="${CSS.escape(drag.ev.id)}"]`)) {
      if (other !== drag.el) other.classList.add("drag-ghost");
    }
    onStart?.();
  }

  function update(x, y) {
    const raw = gridMinuteAt(x, y) - drag.grabMinute;
    let delta = Math.round(raw / snapMinutes) * snapMinutes;
    // Keep the dragged piece's top inside the grid.
    const gridEnd = daysEl.children.length * MINUTES_PER_DAY - snapMinutes;
    const target = Math.min(Math.max(drag.pieceStart + delta, 0), gridEnd);
    delta = target - drag.pieceStart;
    if (delta === drag.delta) return;
    drag.delta = delta;

    const col = daysEl.children[Math.floor(target / MINUTES_PER_DAY)];
    if (drag.el.parentElement !== col) col.appendChild(drag.el);
    drag.el.style.setProperty("--start", target % MINUTES_PER_DAY);

    const time = drag.el.querySelector(".time");
    if (time) {
      const start = new Date(shiftLocalISO(drag.ev.start, delta));
      const end = new Date(shiftLocalISO(drag.ev.end, delta));
      time.textContent = `${formatTime(start)} – ${formatTime(end)}`;
    }
  }

  function autoScroll(y) {
    const rect = scrollEl.getBoundingClientRect();
    if (y < rect.top + AUTOSCROLL_EDGE_PX) scrollEl.scrollTop -= AUTOSCROLL_STEP_PX;
    else if (y > rect.bottom - AUTOSCROLL_EDGE_PX) scrollEl.scrollTop += AUTOSCROLL_STEP_PX;
  }

  function end() {
    const { pointerId } = drag;
    drag = null; // clear first so lostpointercapture doesn't cancel
    document.body.classList.remove("is-dragging");
    if (daysEl.hasPointerCapture(pointerId)) daysEl.releasePointerCapture(pointerId);
  }

  function cancel() {
    if (!drag) return;
    const wasActive = drag.active;
    end();
    if (wasActive) onCancel();
  }

  // The pointerup that ends a drag is followed by a click; don't let it
  // open the edit dialog or create a new entry.
  function swallowNextClick() {
    const stop = e => { e.stopPropagation(); e.preventDefault(); };
    window.addEventListener("click", stop, { capture: true, once: true });
    setTimeout(() => window.removeEventListener("click", stop, { capture: true }), 0);
  }
}
