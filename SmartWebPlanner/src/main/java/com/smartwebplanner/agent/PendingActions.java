package com.smartwebplanner.agent;

import com.google.gson.JsonObject;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Irreversible tool calls the agent asked for, waiting for the user to
 * confirm them in the UI.
 *
 * The call (tool name and arguments) is stored here on the server and only
 * the user's confirm request can run it, by id. The model never gets a way to
 * confirm its own call: there is no "confirm" argument it could pass.
 * Entries expire after {@link #TTL} and are kept in memory only (a Tomcat
 * restart drops them, which just means asking again).
 */
final class PendingActions {

    static final Duration TTL = Duration.ofMinutes(15);

    record Pending(String id, int userId, String toolName, JsonObject input, String description, Instant expires) {}

    private static final Map<String, Pending> PENDING = new ConcurrentHashMap<>();

    private PendingActions() {}

    static Pending add(int userId, String toolName, JsonObject input, String description) {
        removeExpired();
        Pending p = new Pending(UUID.randomUUID().toString(), userId, toolName, input.deepCopy(),
            description, Instant.now().plus(TTL));
        PENDING.put(p.id(), p);
        return p;
    }

    /**
     * Remove and return the user's pending action with this id, or null if
     * there is none (unknown, expired, already handled, or another user's).
     */
    static Pending take(int userId, String id) {
        removeExpired();
        if (id == null) return null;
        Pending p = PENDING.get(id);
        if (p == null || p.userId() != userId) return null;
        return PENDING.remove(id, p) ? p : null; // remove(key, value): only one confirm can win
    }

    private static void removeExpired() {
        Instant now = Instant.now();
        PENDING.values().removeIf(p -> p.expires().isBefore(now));
    }
}
