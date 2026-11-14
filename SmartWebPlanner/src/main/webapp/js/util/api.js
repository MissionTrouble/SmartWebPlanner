/*
 * fetch() wrapper for the servlet API.
 *
 * Paths are relative to the app's /api/ folder ("events?start=..."), resolved
 * from this file's URL so the app works under any Tomcat context path.
 * Resolves with the JSON body when success is true. Otherwise:
 *   401          -> redirect to the login page
 *   400/404/409  -> ValidationError (message is shown to the user as-is)
 *   anything else-> Error
 */
import { ValidationError } from "../model/validate.js";

const API_BASE = new URL("../../api/", import.meta.url);
const LOGIN_PAGE = new URL("../../login.html", import.meta.url);

export async function api(path, { method = "GET", body } = {}) {
  const res = await fetch(new URL(path, API_BASE), {
    method,
    headers: body === undefined ? {} : { "Content-Type": "application/json" },
    body: body === undefined ? undefined : JSON.stringify(body),
    credentials: "same-origin",
  });

  if (res.status === 401) {
    location.href = LOGIN_PAGE;
    return new Promise(() => {}); // page is navigating away; never settle

  }

  let data;
  try {
    data = await res.json();
  } catch {
    throw new Error(`Server returned ${res.status} without JSON`);
  }
  if (data.success) return data;
  if ([400, 404, 409].includes(res.status)) throw new ValidationError(data.error);
  throw new Error(data.error || `Request failed (${res.status})`);
}
