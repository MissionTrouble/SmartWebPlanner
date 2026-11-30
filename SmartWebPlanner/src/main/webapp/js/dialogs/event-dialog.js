/* Add / edit event dialog. */
import { EVENT_NOTES_MAX, EVENT_TITLE_MAX } from "../model/validate.js";
import { viewState } from "../state.js";
import { CategoryStore } from "../store/categories.js";
import { EventStore } from "../store/events.js";
import { addDays, toDateStr } from "../util/dates.js";
import { userMessage } from "../util/errors.js";

export function createEventDialog() {
  const dialog = document.getElementById("event-dialog");
  const form = document.getElementById("event-form");
  const f = {
    title: document.getElementById("f-title"),
    type: document.getElementById("f-type"),
    date: document.getElementById("f-date"),
    start: document.getElementById("f-start"),
    end: document.getElementById("f-end"),
    priority: document.getElementById("f-priority"),
    notes: document.getElementById("f-notes"),
    locked: document.getElementById("f-locked"),
    frequency: document.getElementById("f-frequency"),
    repeatUntil: document.getElementById("f-repeat-until"),
  };
  const recurrenceSection = document.getElementById("f-recurrence-section");
  const recurrenceFields = document.getElementById("f-recurrence-fields");
  const recurrencePreview = document.getElementById("f-recurrence-preview");
  const seriesScope = document.getElementById("f-series-scope");
  const applySeries = document.getElementById("f-apply-series");
  const dialogTitle = document.getElementById("dialog-title");
  const deleteBtn = document.getElementById("delete-btn");
  const formError = document.getElementById("form-error");

  // Limits come from the model so the form and the store can't disagree.
  f.title.maxLength = EVENT_TITLE_MAX;
  f.notes.maxLength = EVENT_NOTES_MAX;

  let editingId = null;
  let editingRecurring = false; // the entry being edited belongs to a series

  /** Edits and deletes apply to the whole series (checkbox shown and ticked). */
  const wholeSeries = () => editingRecurring && applySeries.checked;

  function updateRecurrenceFields(){
      const recurring = !editingId && f.frequency.value !== "";
      
      recurrenceFields.hidden = !recurring;
      f.repeatUntil.disabled = !recurring;
      f.repeatUntil.required = recurring;
      f.repeatUntil.min = f.date.value;
      
      if (!recurring){
          f.repeatUntil.value = "";
          recurrencePreview.textContent = "";
          return;
      }
      
      if (!f.repeatUntil.value){
          recurrencePreview.textContent = "Select an end date for this series.";
          return;
      }
      
      if (f.repeatUntil.value < f.date.value){
          recurrencePreview.textContent = "The end date cannot precede the first date.";
          return;
      }
      
      recurrencePreview.textContent = "Entries will repeat until the selected date.";
      
  }
  
  f.frequency.addEventListener("change", updateRecurrenceFields);
  f.date.addEventListener("input", updateRecurrenceFields);
  f.repeatUntil.addEventListener("input", updateRecurrenceFields);

  function setLocked(locked) {
    f.locked.setAttribute("aria-pressed", String(locked));
    f.locked.title = locked
      ? "Locked: can't be rescheduled (click to unlock)"
      : "Unlocked: can be rescheduled (click to lock)";
  }
  const isLocked = () => f.locked.getAttribute("aria-pressed") === "true";
  f.locked.addEventListener("click", () => setLocked(!isLocked()));

  /**
   * Open for an existing event (has an id), a partially filled new one
   * (e.g. just start/end from a grid click), or a blank one (null).
   */
  function open(ev) {
    editingId = ev?.id ?? null;
    editingRecurring = !!editingId && ev.recurrenceId != null;
    seriesScope.hidden = !editingRecurring;
    applySeries.checked = true;
    dialogTitle.textContent = editingId ? "Edit entry" : "New entry";
    deleteBtn.hidden = !editingId;
    formError.hidden = true;

    // Rebuilt on every open so it always matches the current categories.
    const categories = CategoryStore.all();
    f.type.innerHTML = "";
    for (const cat of categories) f.type.add(new Option(cat.name, cat.id));

    f.title.value = ev?.title ?? "";
    f.type.value = ev?.type ?? categories[0].id;
    if (!f.type.value) f.type.value = categories[0].id; // type no longer exists
    f.date.value = ev?.start?.slice(0, 10) ?? toDateStr(new Date());
    f.start.value = ev?.start?.slice(11, 16) ?? "09:00";
    f.end.value = ev?.end?.slice(11, 16) ?? "10:00";
    f.priority.value = ev?.priority ?? "";
    f.notes.value = ev?.notes ?? "";
    setLocked(ev?.locked ?? false);
    recurrenceSection.hidden = !!editingId;
    f.frequency.disabled = !!editingId;
    
    f.frequency.value = "";
    f.repeatUntil.value = "";
    
    updateRecurrenceFields();

    dialog.showModal();
    f.title.focus();
  }

  function showError(msg) {
    formError.textContent = msg;
    formError.hidden = false;
  }

  /** Run a store call with the buttons disabled, so it can't be sent twice. */
  async function busy(action) {
    const buttons = form.querySelectorAll("button");
    buttons.forEach(b => { b.disabled = true; });
    try {
      await action();
    } finally {
      buttons.forEach(b => { b.disabled = false; });
    }
  }

  form.addEventListener("submit", async e => {
    e.preventDefault();
    const start = `${f.date.value}T${f.start.value}`;
    // An end time before the start time means the entry runs past midnight
    // (e.g. 23:00–00:30), so it ends on the next day.
    const endDate = f.end.value < f.start.value
      ? toDateStr(addDays(new Date(`${f.date.value}T00:00`), 1))
      : f.date.value;
    await busy(async () => {
      try {
        await EventStore.save({
          id: editingId,
          title: f.title.value.trim(),
          type: f.type.value,
          start,
          end: `${endDate}T${f.end.value}`,
          priority: f.priority.value,
          notes: f.notes.value.trim(),
          locked: isLocked(),
          frequency: !editingId ? f.frequency.value : "",
          repeatUntil: !editingId ? f.repeatUntil.value : "",
          applyToSeries: wholeSeries(),
        });
      } catch (err) {
        return showError(userMessage(err, "save this entry"));
      }
      dialog.close();
      // Jump to the week the event was saved in, in case the date changed.
      viewState.showWeekOf(new Date(start));
    });
  });

  deleteBtn.addEventListener("click", async () => {
    const series = wholeSeries();
    const question = series ? "Delete every entry in this series?" : "Delete this entry?";
    if (!editingId || !confirm(question)) return;
    await busy(async () => {
      try {
        await EventStore.remove(editingId, { series });
      } catch (err) {
        return showError(userMessage(err, "delete this entry"));
      }
      dialog.close();
    });
  });

  document.getElementById("cancel-btn").addEventListener("click", () => dialog.close());

  return { open };
}
