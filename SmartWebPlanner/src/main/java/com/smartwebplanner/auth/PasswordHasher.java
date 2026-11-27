package com.smartwebplanner.auth;

/**
 * Salted password hashing.
 *
 * Contract for implementations: for any salt from {@link #newSalt()} and any
 * password, {@code matches(pw, salt, hash(salt, pw))} is true.
 */
public interface PasswordHasher {

    /** A new random salt that fits users.password_salt (CHAR(32)). */
    String newSalt();

    /** The value to store in users.password_hash. */
    String hash(String salt, String password);

    /** Whether password matches a stored salt and hash (constant-time compare). */
    boolean matches(String password, String salt, String storedHash);
}
