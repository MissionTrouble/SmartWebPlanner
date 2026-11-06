import { ValidationError } from "../model/validate.js";

/**
 * Turn an error from a store call into text to show the user. Validation
 * messages are shown as-is; anything else is logged and summarised.
 */
export function userMessage(err, action = "save") {
  if (err instanceof ValidationError) return err.message;
  console.error(err);
  return `Couldn't ${action}. Please try again.`;
}
