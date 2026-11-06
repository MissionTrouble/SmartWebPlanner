/*
 * Event data layer.
 *
 * For now events are kept in localStorage so the calendar works as a static
 * site. Once the Tomcat backend exists, replace the bodies of these methods
 * with fetch() calls to the servlets (e.g. GET /api/events?start=&end=).
 * Every mutation emits "change" so views refresh themselves.
 *
 * Methods reject with a ValidationError (user-facing message) for bad input,
 * or any other Error if storage / the network fails; callers should catch.
 *
 * Event shape (matches the JSON we expect the backend to return):
 *   {
 *     id:       string,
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
import { addDays, startOfWeek, toLocalISO } from "../util/dates.js";
import { Emitter } from "../util/emitter.js";
import { newId } from "../util/ids.js";

const KEY = "swp.events";

function readAll() {
  try {
    return JSON.parse(localStorage.getItem(KEY)) || null;
  } catch {
    return null;
  }
}

function writeAll(events) {
  localStorage.setItem(KEY, JSON.stringify(events));
}

// Seed a few demo events in the current week on first visit.
function seed() {
  const monday = startOfWeek(new Date());
  const at = (dayOffset, h, m = 0) => {
    const d = addDays(monday, dayOffset);
    d.setHours(h, m, 0, 0);
    return toLocalISO(d);
  };
  const demo = [
    { title: "CSCI 3021 Lecture", type: "class", start: at(1, 9, 30), end: at(1, 10, 45), locked: true },
    { title: "CSCI 3021 Lecture", type: "class", start: at(3, 9, 30), end: at(3, 10, 45), locked: true },
    { title: "Other Class",       type: "class", start: at(1, 13), end: at(1, 14, 30), locked: true },
    { title: "Other Class",       type: "class", start: at(3, 13), end: at(3, 14, 30), locked: true },
    { title: "Campus job",        type: "work",  start: at(1, 16), end: at(1, 20), locked: true },
    { title: "Campus job",        type: "work",  start: at(4, 9),  end: at(4, 13), locked: true },
    { title: "Project proposal",  type: "task",  start: at(0, 14), end: at(0, 16), priority: "high" },
    { title: "Read chapter 5",    type: "task",  start: at(2, 19), end: at(2, 20, 30), priority: "medium" },
    { title: "Do CS HW",          type: "task",  start: at(3, 13, 30), end: at(3, 15), priority: "high" },
    { title: "Gym",               type: "other", start: at(5, 11), end: at(5, 12) },
  ];
  const events = demo.map(e => ({ id: newId(), priority: "", notes: "", locked: false, ...e }));
  writeAll(events);
  return events;
}

class EventStoreImpl extends Emitter {
  /** Events that overlap the range [rangeStart, rangeEnd). */
  async list(rangeStart, rangeEnd) {
    const all = readAll() ?? seed();
    return all.filter(e => new Date(e.start) < rangeEnd && new Date(e.end) > rangeStart);
  }

  async save(event) {
    assertValid(validateEvent(event));
    const all = readAll() ?? [];
    if (event.id) {
      const i = all.findIndex(e => e.id === event.id);
      if (i >= 0) all[i] = event; else all.push(event);
    } else {
      event = { ...event, id: newId() };
      all.push(event);
    }
    writeAll(all);
    this.emit("change");
    return event;
  }

  async remove(id) {
    writeAll((readAll() ?? []).filter(e => e.id !== id));
    this.emit("change");
  }

  /** Number of events whose type is one of `typeIds`. */
  async countByType(typeIds) {
    return (readAll() ?? []).filter(e => typeIds.includes(e.type)).length;
  }

  /**
   * Move every event of a type in `fromIds` to category `toId`.
   * Only for CategoryStore.replaceAll(); the backend will do this itself as
   * part of saving categories, so UI code shouldn't call it directly.
   */
  async reassignType(fromIds, toId) {
    const all = readAll() ?? [];
    for (const e of all) if (fromIds.includes(e.type)) e.type = toId;
    writeAll(all);
    this.emit("change");
  }
}

export const EventStore = new EventStoreImpl();
