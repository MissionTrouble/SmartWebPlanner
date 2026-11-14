/*
 * Validation rules for the data model. The stores enforce these before
 * writing, and the backend should apply the same rules server-side.
 * Each validator returns an error message, or null if the value is valid.
 */

export const EVENT_TITLE_MAX = 100;
export const EVENT_NOTES_MAX = 500;
export const CATEGORY_NAME_MAX = 30;
export const PRIORITIES = ["", "low", "medium", "high"];

const DATETIME_RE = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}$/;
const COLOR_RE = /^#[0-9a-f]{6}$/i;

/** Thrown by the stores when data fails validation; `message` is user-facing. */
export class ValidationError extends Error {
  name = "ValidationError";
}

export function validateEvent(ev) {
  if (!ev.title?.trim()) return "Title is required.";
  if (ev.title.length > EVENT_TITLE_MAX) return `Title must be at most ${EVENT_TITLE_MAX} characters.`;
  if (!ev.type) return "Type is required.";
  if (!DATETIME_RE.test(ev.start) || !DATETIME_RE.test(ev.end)) return "Start and end must be valid times.";
  // Same fixed-width format, so string order is time order.
  if (ev.end <= ev.start) return "End time must be after start time.";
  if (!PRIORITIES.includes(ev.priority ?? "")) return "Unknown priority.";
  if (ev.locked != null && typeof ev.locked !== "boolean") return "Locked must be true or false.";
  if ((ev.notes ?? "").length > EVENT_NOTES_MAX) return `Notes must be at most ${EVENT_NOTES_MAX} characters.`;
  return null;
}

export function validateCategories(categories) {
  if (!categories.length) return "At least one category is required.";
  if (categories.some(c => !c.name?.trim())) return "Every category needs a name.";
  if (categories.some(c => c.name.length > CATEGORY_NAME_MAX)) return `Category names must be at most ${CATEGORY_NAME_MAX} characters.`;
  const names = categories.map(c => c.name.trim().toLowerCase());
  if (new Set(names).size !== names.length) return "Category names must be unique.";
  if (categories.some(c => !COLOR_RE.test(c.color))) return "Every category needs a colour like #a1b2c3.";
  const ids = categories.map(c => c.id);
  if (ids.some(id => !id) || new Set(ids).size !== ids.length) return "Category ids must be unique.";
  return null;
}

/** Throw a ValidationError if `message` is non-null. */
export function assertValid(message) {
  if (message) throw new ValidationError(message);
}
