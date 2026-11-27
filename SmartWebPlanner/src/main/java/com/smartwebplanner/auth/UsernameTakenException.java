package com.smartwebplanner.auth;

/** Thrown by {@link UserRepository#create} when the username already exists. */
public class UsernameTakenException extends Exception {

    public UsernameTakenException(String username) {
        super("Username already taken: " + username);
    }
}
