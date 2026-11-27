package com.smartwebplanner.auth;

import com.smartwebplanner.db.Db;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Optional;

/** {@link UserRepository} backed by the users table. */
public class JdbcUserRepository implements UserRepository {

    /** MySQL/MariaDB "duplicate entry" error code (unique key uq_users_username). */
    private static final int ER_DUP_ENTRY = 1062;

    @Override
    public Optional<StoredUser> findByUsername(String username) throws SQLException {
        Connection c = null;
        PreparedStatement ps = null;
        ResultSet rs = null;
        try {
            c = Db.connect();
            ps = c.prepareStatement(
                "SELECT user_id, username, password_salt, password_hash FROM users WHERE username = ?");
            ps.setString(1, username);
            rs = ps.executeQuery();
            if (!rs.next()) return Optional.empty();
            return Optional.of(new StoredUser(
                rs.getInt("user_id"), rs.getString("username"),
                rs.getString("password_salt"), rs.getString("password_hash")));
        } finally {
            Db.close(rs, ps, c);
        }
    }

    @Override
    public int create(String username, String salt, String hash) throws SQLException, UsernameTakenException {
        Connection c = null;
        PreparedStatement ps = null;
        ResultSet keys = null;
        try {
            c = Db.connect();
            ps = c.prepareStatement(
                "INSERT INTO users (username, password_salt, password_hash) VALUES (?, ?, ?)",
                Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, username);
            ps.setString(2, salt);
            ps.setString(3, hash);
            ps.executeUpdate();
            keys = ps.getGeneratedKeys();
            if (!keys.next()) throw new SQLException("INSERT INTO users returned no generated key");
            return keys.getInt(1);
        } catch (SQLException e) {
            // Checked on insert rather than with a SELECT first, so two people
            // registering the same name at once can't both succeed.
            if (e.getErrorCode() == ER_DUP_ENTRY) throw new UsernameTakenException(username);
            throw e;
        } finally {
            Db.close(keys, ps, c);
        }
    }
}
