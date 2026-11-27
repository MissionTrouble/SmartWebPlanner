package com.smartwebplanner.auth;

/** A users row including credentials. Only the auth package sees the salt and hash. */
record StoredUser(int id, String username, String salt, String hash) {

    User toUser() {
        return new User(id, username);
    }
}
