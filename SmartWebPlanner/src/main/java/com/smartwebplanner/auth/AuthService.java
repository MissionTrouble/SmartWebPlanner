package com.smartwebplanner.auth;

import com.smartwebplanner.tools.ToolError;

import java.sql.SQLException;
import java.util.Optional;

/**
 * Registration and login. Knows nothing about HTTP or SQL: storage, hashing
 * and validation are passed in, so each can be replaced (or faked in a test)
 * without changing this class.
 *
 * Errors are ToolErrors carrying the HTTP status the servlet should send:
 * 400 invalid input, 401 wrong credentials, 409 username taken, 500 database.
 */
public class AuthService {

    private final UserRepository users;
    private final PasswordHasher hasher;
    private final CredentialRules rules;

    public AuthService(UserRepository users, PasswordHasher hasher, CredentialRules rules) {
        this.users = users;
        this.hasher = hasher;
        this.rules = rules;
    }

    public User register(String username, String password) throws ToolError {
        rules.checkUsername(username);
        rules.checkPassword(password);
        String salt = hasher.newSalt();
        try {
            int id = users.create(username, salt, hasher.hash(salt, password));
            return new User(id, username);
        } catch (UsernameTakenException e) {
            throw new ToolError(409, "That username is already taken.");
        } catch (SQLException e) {
            throw ToolError.database(e);
        }
    }

    public User login(String username, String password) throws ToolError {
        Optional<StoredUser> found;
        try {
            found = users.findByUsername(username);
        } catch (SQLException e) {
            throw ToolError.database(e);
        }
        // Same message whether the user is missing or the password is wrong.
        if (found.isEmpty() || !hasher.matches(password, found.get().salt(), found.get().hash())) {
            throw new ToolError(401, "Wrong username or password.");
        }
        return found.get().toUser();
    }
}
