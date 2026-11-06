/*
 * Date helpers. Everything works in local time; stored strings are
 * "YYYY-MM-DD" (dates) and "YYYY-MM-DDTHH:MM" (date-times).
 */

export const MINUTES_PER_DAY = 24 * 60;

export function pad(n) {
  return String(n).padStart(2, "0");
}

export function addDays(date, n) {
  const d = new Date(date);
  d.setDate(d.getDate() + n);
  return d;
}

/** Monday 00:00 of the week containing `date`. */
export function startOfWeek(date) {
  const d = new Date(date);
  const day = (d.getDay() + 6) % 7; // 0 = Monday
  d.setDate(d.getDate() - day);
  d.setHours(0, 0, 0, 0);
  return d;
}

export function sameDay(a, b) {
  return a.getFullYear() === b.getFullYear() &&
         a.getMonth() === b.getMonth() &&
         a.getDate() === b.getDate();
}

export function minutesSinceMidnight(d) {
  return d.getHours() * 60 + d.getMinutes();
}

/** "YYYY-MM-DD" in local time. */
export function toDateStr(d) {
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
}

/** "YYYY-MM-DDTHH:MM" in local time (no timezone conversion). */
export function toLocalISO(d) {
  return `${toDateStr(d)}T${formatTime(d)}`;
}

/** "HH:MM" */
export function formatTime(d) {
  return `${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

/** Minutes since midnight -> "HH:MM". */
export function formatMinutes(m) {
  return `${pad(Math.floor(m / 60))}:${pad(m % 60)}`;
}

/**
 * Shift a "YYYY-MM-DDTHH:MM" string by `minutes`. Whole days are added as
 * calendar days, so 09:00 moved by a day stays 09:00 across a DST change.
 */
export function shiftLocalISO(iso, minutes) {
  const d = new Date(iso);
  const days = Math.floor(minutes / MINUTES_PER_DAY);
  d.setDate(d.getDate() + days);
  d.setMinutes(d.getMinutes() + minutes - days * MINUTES_PER_DAY);
  return toLocalISO(d);
}

/** ISO-8601 week number (weeks start Monday; week 1 contains Jan 4). */
export function isoWeek(monday) {
  const thursday = addDays(monday, 3);
  const jan1 = new Date(thursday.getFullYear(), 0, 1);
  // Round, not floor: a day across a DST change is 23 or 25 hours long.
  const dayOfYear = Math.round((thursday - jan1) / 86400000);
  return Math.floor(dayOfYear / 7) + 1;
}

export function formatWeekRange(start) {
  const end = addDays(start, 6);
  const opts = { month: "short", day: "numeric" };
  return `${start.toLocaleDateString([], opts)} — ${end.toLocaleDateString([], opts)} ${end.getFullYear()}`;
}
