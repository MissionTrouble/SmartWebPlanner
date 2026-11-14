/*
 * UI state shared between components (currently just which week is shown).
 * Emits "change" when it moves.
 */
import { Emitter } from "./util/emitter.js";
import { addDays, startOfWeek } from "./util/dates.js";

class ViewState extends Emitter {
  #weekStart = startOfWeek(new Date());

  get weekStart() {
    return new Date(this.#weekStart);
  }

  /** Show the week containing `date`. */
  showWeekOf(date) {
    const next = startOfWeek(date);
    if (next.getTime() === this.#weekStart.getTime()) return;
    this.#weekStart = next;
    this.emit("change");
  }

  shiftWeeks(n) {
    this.showWeekOf(addDays(this.#weekStart, 7 * n));
  }
}

export const viewState = new ViewState();
