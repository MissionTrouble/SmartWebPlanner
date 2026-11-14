package com.smartwebplanner.web;

import com.google.gson.JsonObject;
import com.smartwebplanner.db.Db;
import com.smartwebplanner.tools.Args;
import com.smartwebplanner.tools.ToolError;
import com.smartwebplanner.tools.ToolResult;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HexFormat;

/**
 * POST /api/login   username, password  -> starts a session
 * POST /api/logout                      -> ends it
 * GET  /api/session                     -> who is logged in
 */
@WebServlet(urlPatterns = {"/api/login", "/api/logout", "/api/session"})
public class AuthServlet extends ApiServlet {

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        if (!req.getServletPath().equals("/api/session")) {
            send(resp, ToolResult.error(405, "Use POST."));
            return;
        }
        HttpSession session = req.getSession(false);
        Object id = session == null ? null : session.getAttribute(SESSION_USER_ID);
        JsonObject out = ToolResult.success();
        out.addProperty("loggedIn", id != null);
        if (id != null) out.add("user", user((Integer) id, (String) session.getAttribute(SESSION_USERNAME)));
        send(resp, 200, out);
    }

    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        switch (req.getServletPath()) {
            case "/api/login" -> login(req, resp);
            case "/api/logout" -> {
                HttpSession session = req.getSession(false);
                if (session != null) session.invalidate();
                send(resp, 200, ToolResult.success());
            }
            default -> send(resp, ToolResult.error(405, "Use GET."));
        }
    }

    private void login(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        String username;
        String password;
        try {
            Args args = new Args(readInput(req));
            username = args.requiredStr("username", 50);
            password = args.requiredStr("password", 200);
        } catch (ToolError e) {
            send(resp, ToolResult.error(e.status(), e.getMessage()));
            return;
        }

        Connection c = null;
        PreparedStatement ps = null;
        ResultSet rs = null;
        try {
            c = Db.connect();
            ps = c.prepareStatement(
                "SELECT user_id, username, password_salt, password_hash FROM users WHERE username = ?");
            ps.setString(1, username);
            rs = ps.executeQuery();
            if (!rs.next() || !passwordMatches(password, rs.getString("password_salt"), rs.getString("password_hash"))) {
                send(resp, ToolResult.error(401, "Wrong username or password."));
                return;
            }
            int userId = rs.getInt("user_id");
            String name = rs.getString("username");

            // Fresh session id on login (prevents session fixation).
            HttpSession old = req.getSession(false);
            if (old != null) old.invalidate();
            HttpSession session = req.getSession(true);
            session.setAttribute(SESSION_USER_ID, userId);
            session.setAttribute(SESSION_USERNAME, name);

            JsonObject out = ToolResult.success();
            out.add("user", user(userId, name));
            send(resp, 200, out);
        } catch (SQLException e) {
            send(resp, ToolResult.error(500, ToolError.database(e).getMessage()));
        } finally {
            Db.close(rs, ps, c);
        }
    }

    /** Stored hash is hex SHA-256(salt + password), matching SHA2(CONCAT(salt, pw), 256) in seed.sql. */
    static boolean passwordMatches(String password, String salt, String storedHex) {
        try {
            byte[] actual = MessageDigest.getInstance("SHA-256")
                .digest((salt + password).getBytes(StandardCharsets.UTF_8));
            byte[] expected = HexFormat.of().parseHex(storedHex);
            return MessageDigest.isEqual(actual, expected);
        } catch (NoSuchAlgorithmException | IllegalArgumentException e) {
            return false;
        }
    }

    private static JsonObject user(int id, String username) {
        JsonObject u = new JsonObject();
        u.addProperty("id", id);
        u.addProperty("username", username);
        return u;
    }
}
