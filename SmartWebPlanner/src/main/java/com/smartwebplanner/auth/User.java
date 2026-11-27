package com.smartwebplanner.auth;

/** A logged-in (or newly registered) user, as the rest of the app sees them. */
public record User(int id, String username) {}
