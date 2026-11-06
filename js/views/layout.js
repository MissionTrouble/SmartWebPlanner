/*
 * Pure layout maths for time-grid views (no DOM), so a day or multi-week view
 * can reuse it.
 */
import { MINUTES_PER_DAY, addDays, minutesSinceMidnight } from "../util/dates.js";

/*
 * Split events into per-day pieces starting at `rangeStart` (an event crossing
 * midnight shows up on both days). Returns one array of pieces per day.
 */
export function piecesByDay(events, rangeStart, dayCount) {
  const days = Array.from({ length: dayCount }, () => []);
  for (const ev of events) {
    const evStart = new Date(ev.start);
    const evEnd = new Date(ev.end);
    for (let i = 0; i < dayCount; i++) {
      const dayStart = addDays(rangeStart, i);
      const dayEnd = addDays(rangeStart, i + 1);
      if (evStart >= dayEnd || evEnd <= dayStart) continue;
      const s = evStart < dayStart ? 0 : minutesSinceMidnight(evStart);
      const e = evEnd > dayEnd ? MINUTES_PER_DAY : minutesSinceMidnight(evEnd) || MINUTES_PER_DAY;
      days[i].push({ ev, startMin: s, endMin: e });
    }
  }
  return days;
}

/*
 * Classic column-packing: walk pieces in start order, group them into
 * clusters of mutually overlapping pieces, and give each piece the first
 * free column in its cluster. Sets `col` and `colCount` on every piece.
 */
export function layoutDay(pieces) {
  pieces.sort((a, b) => a.startMin - b.startMin || b.endMin - a.endMin);

  let cluster = [];
  let columns = [];   // columns[i] = endMin of last piece in column i
  let clusterEnd = -1;

  const flush = () => {
    for (const p of cluster) p.colCount = columns.length;
    cluster = [];
    columns = [];
  };

  for (const p of pieces) {
    if (p.startMin >= clusterEnd) {
      flush();
      clusterEnd = -1;
    }
    let col = columns.findIndex(end => end <= p.startMin);
    if (col === -1) {
      col = columns.length;
      columns.push(p.endMin);
    } else {
      columns[col] = p.endMin;
    }
    p.col = col;
    cluster.push(p);
    clusterEnd = Math.max(clusterEnd, p.endMin);
  }
  flush();
  return pieces;
}
