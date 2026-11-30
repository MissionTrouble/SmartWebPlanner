/*
 * Event data layer, backed by the servlet API (/api/events, MySQL).
 * Every mutation emits "change" so views refresh themselves.
 *
 * Methods reject with a ValidationError (user-facing message) for bad input,
 * or any other Error if the network or server fails; callers should catch.
 *
 * Event shape used by the UI:
 *   {
 *     id:       string  (events.event_id),
 *     title:    string,
 *     type:     string  (a category id from CategoryStore),
 *     start:    "YYYY-MM-DDTHH:MM"  (local time),
 *     end:      "YYYY-MM-DDTHH:MM",
 *     priority: "" | "low" | "medium" | "high",
 *     notes:    string,
 *     locked:   boolean  (locked entries can't be dragged on the calendar)
 *   }
 */
import { assertValid, validateEvent } from "../model/validate.js";
import { toLocalISO } from "../util/dates.js";
import { Emitter } from "../util/emitter.js";
import { api } from "../util/api.js";

/** Server JSON -> UI event shape. */
function fromServer(e) {
  return {
    id: String(e.event_id),
    title: e.title,
    type: String(e.category_id),
    start: e.start,
    end: e.end,
    priority: e.priority ?? "",
    notes: e.notes ?? "",
    locked: !!e.locked,
    recurrenceId: e.recurrence_id ?? null,
  };
}

/** UI event -> request body. The calendar lets entries overlap. */
function toServer(e) {
  const body = {
    id: e.id,
    title: e.title,
    category_id: e.type,
    start: e.start,
    end: e.end,
    priority: e.priority ?? "",
    notes: e.notes ?? "",
    locked: !!e.locked,
    allow_overlap: true,
  };
  
  if (!e.id && e.frequency){
      body.frequency = e.frequency;
      body.repeat_until = e.repeatUntil;
  }

  // Editing a recurring entry: apply the change to every occurrence.
  if (e.id && e.applyToSeries) body.apply_to_series = true;

  return body; 
}

class EventStoreImpl extends Emitter {
  /** Events that overlap the range [rangeStart, rangeEnd). */
  async list(rangeStart, rangeEnd) {
    const query = new URLSearchParams({ start: toLocalISO(rangeStart), end: toLocalISO(rangeEnd) });
    const data = await api(`events?${query}`);
    return data.events.map(fromServer);
  }

  async save(event) {
    assertValid(validateEvent(event));
    const data = await api("events", { method: event.id ? "PUT" : "POST", body: toServer(event) });
    this.emit("change");
    return fromServer(data.event);
  }

  /** Delete one entry, or with { series: true } every entry in its recurring series. */
  async remove(id, { series = false } = {}) {
    const query = new URLSearchParams({ id });
    if (series) query.set("series", "true");
    await api(`events?${query}`, { method: "DELETE" });
    this.emit("change");
  }

  /** Number of events whose type is one of `typeIds`. */
  async countByType(typeIds) {
    const data = await api("categories");
    return data.categories
      .filter(c => typeIds.includes(String(c.category_id)))
      .reduce((sum, c) => sum + c.event_count, 0);
  }

  /**
   * Called by CategoryStore.replaceAll() after categories are saved. The
   * server already moved the events (PUT /api/categories), so just refresh.
   */
  async reassignType() {
    this.emit("change");
  }
}

export const EventStore = new EventStoreImpl();
