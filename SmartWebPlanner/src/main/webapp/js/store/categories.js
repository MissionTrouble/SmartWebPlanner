/*
 * Categories (the "type" of an event): user-editable name and colour.
 * Shape: { id: string, name: string, color: "#rrggbb" }
 * Ids are stable so renaming a category never touches its events.
 *
 * Call load() once at startup; after that all()/get() read from an in-memory
 * cache so rendering code can look up colours synchronously. replaceAll()
 * emits "change".
 */
import { Emitter } from "../util/emitter.js";
import { EventStore } from "./events.js";
import { validateCategories, assertValid } from "../model/validate.js";

const KEY = "swp.categories";

// Soft pastels that read well as a wash on light paper and on near-black.
export const PASTELS = [
  "#f4b6c2", "#f7c9a9", "#f3e1a0", "#c8e6b0", "#a9d8d3",
  "#a8cbe8", "#b9bfe6", "#d4bce8", "#e6b9d8", "#d9c6b0",
];

const DEFAULTS = [
  { id: "task",  name: "Task",  color: "#b9bfe6" },
  { id: "class", name: "Class", color: "#a9d8d3" },
  { id: "work",  name: "Work",  color: "#f7c9a9" },
  { id: "other", name: "Other", color: "#e6b9d8" },
];

const FALLBACK_COLOR = "#cccccc";

class CategoryStoreImpl extends Emitter {
  #categories = [];

  async load() {
    let saved = null;
    try {
      saved = JSON.parse(localStorage.getItem(KEY));
    } catch { /* fall through to defaults */ }
    this.#categories = Array.isArray(saved) && saved.length ? saved : DEFAULTS.map(c => ({ ...c }));
    return this.all();
  }

  /** Copies, so callers can't mutate the cache by accident. */
  all() {
    return this.#categories.map(c => ({ ...c }));
  }

  get(id) {
    const c = this.#categories.find(c => c.id === id);
    return c && { ...c };
  }

  color(id) {
    return this.#categories.find(c => c.id === id)?.color ?? FALLBACK_COLOR;
  }

  /**
   * What replaceAll(next) would do to existing events, so the UI can confirm
   * first. Entries in removed categories move to the first category in `next`.
   */
  async previewReplace(next) {
    assertValid(validateCategories(next));
    const removedIds = this.#removedBy(next);
    const movedCount = removedIds.length ? await EventStore.countByType(removedIds) : 0;
    return { movedCount, fallback: next[0] };
  }

  /**
   * Replace the whole category list in one operation: validate, move entries
   * out of removed categories (see previewReplace), then save.
   * Backend: a single PUT /api/categories that does all of this server-side,
   * so a failure can't leave events pointing at an unsaved category.
   */
  async replaceAll(next) {
    next = next.map(c => ({ ...c, name: c.name.trim() }));
    assertValid(validateCategories(next));

    const removedIds = this.#removedBy(next);
    localStorage.setItem(KEY, JSON.stringify(next));
    // Update the cache before events change, so any re-render already sees
    // the new colours.
    this.#categories = next;
    if (removedIds.length) await EventStore.reassignType(removedIds, next[0].id);
    this.emit("change");
  }

  #removedBy(next) {
    return this.#categories.filter(c => !next.some(n => n.id === c.id)).map(c => c.id);
  }
}

export const CategoryStore = new CategoryStoreImpl();
