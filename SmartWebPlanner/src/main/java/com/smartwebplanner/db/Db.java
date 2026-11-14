package com.smartwebplanner.db;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

/**
 * Opens JDBC connections to the MySQL/MariaDB database.
 *
 * Connection settings come from environment variables so no password is ever
 * stored in the repository:
 *   SWP_DB_URL       default jdbc:mysql://localhost:3306/smartwebplanner
 *   SWP_DB_USER      default swp
 *   SWP_DB_PASSWORD  required
 *
 * Callers own the connection and must close it (see {@link #close}).
 */
public final class Db {

    private static final String URL;
    private static final String USER;

    static {
        String url = env("SWP_DB_URL", "jdbc:mysql://localhost:3306/smartwebplanner");
        // MySQL Connector/J only understands the jdbc:mysql: scheme; it talks
        // to MariaDB fine, so accept a jdbc:mariadb: URL too.
        if (url.startsWith("jdbc:mariadb:")) {
            url = "jdbc:mysql:" + url.substring("jdbc:mariadb:".length());
        }
        URL = url;
        USER = env("SWP_DB_USER", "swp");
        try {
            // Tomcat doesn't always auto-register drivers inside WEB-INF/lib.
            Class.forName("com.mysql.cj.jdbc.Driver");
        } catch (ClassNotFoundException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private Db() {}

    public static Connection connect() throws SQLException {
        String password = System.getenv("SWP_DB_PASSWORD");
        if (password == null) {
            throw new SQLException("SWP_DB_PASSWORD environment variable is not set");
        }
        return DriverManager.getConnection(URL, USER, password);
    }

    /** Close JDBC resources in order, ignoring nulls and close failures. */
    public static void close(AutoCloseable... resources) {
        for (AutoCloseable r : resources) {
            if (r == null) continue;
            try {
                r.close();
            } catch (Exception e) {
                System.err.println("[db] close failed: " + e);
            }
        }
    }

    private static String env(String name, String fallback) {
        String v = System.getenv(name);
        return v == null || v.isBlank() ? fallback : v;
    }
}
