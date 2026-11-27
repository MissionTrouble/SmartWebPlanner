package com.smartwebplanner.auth;

import java.sql.SQLException;
import java.util.Optional;

/**
 * Storage for user accounts: only the operations authentication needs.
 *
 * Contract for implementations: a duplicate username must be reported as
 * {@link UsernameTakenException}, never as a raw SQLException, so the service
 * behaves the same with any implementation.
 */
public interface UserRepository {

    Optional<StoredUser> findByUsername(String username) throws SQLException;

    /** Insert a user and return the new user_id. */
    int create(String username, String salt, String hash) throws SQLException, UsernameTakenException;
}
