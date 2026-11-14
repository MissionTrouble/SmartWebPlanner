/*
 * Minimal change-notification base class. Stores and shared state extend this
 * and call emit("change") after mutating, so views can re-render themselves
 * instead of every caller remembering to do it.
 */
export class Emitter extends EventTarget {
  emit(type, detail) {
    this.dispatchEvent(new CustomEvent(type, { detail }));
  }

  /** Subscribe; returns an unsubscribe function. */
  on(type, fn) {
    this.addEventListener(type, fn);
    return () => this.removeEventListener(type, fn);
  }
}
