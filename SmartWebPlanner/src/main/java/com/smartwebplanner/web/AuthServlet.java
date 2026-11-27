package com.smartwebplanner.web;

import com.google.gson.JsonObject;
import com.smartwebplanner.auth.AuthService;
import com.smartwebplanner.auth.CredentialRules;
import com.smartwebplanner.auth.JdbcUserRepository;
import com.smartwebplanner.auth.Sha256PasswordHasher;
import com.smartwebplanner.auth.User;
import com.smartwebplanner.tools.Args;
import com.smartwebplanner.tools.ToolError;
import com.smartwebplanner.tools.ToolResult;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import java.io.IOException;

/**
 * POST /api/register  username, password  -> creates an account and logs it in
 * POST /api/login     username, password  -> starts a session
 * POST /api/logout                        -> ends it
 * GET  /api/session                       -> who is logged in
 *
 * Only translates HTTP to and from {@link AuthService}; validation, hashing
 * and storage live in the com.smartwebplanner.auth package.
 */
@WebServlet(urlPatterns = {"/api/register", "/api/login", "/api/logout", "/api/session"})
public class AuthServlet extends ApiServlet {

    private AuthService auth;

    @Override
    public void init() {
        auth = new AuthService(new JdbcUserRepository(), new Sha256PasswordHasher(), new CredentialRules());
    }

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
        if (id != null) out.add("user", json(new User((Integer) id, (String) session.getAttribute(SESSION_USERNAME))));
        send(resp, 200, out);
    }

    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        switch (req.getServletPath()) {
            case "/api/register" -> register(req, resp);
            case "/api/login" -> login(req, resp);
            case "/api/logout" -> {
                HttpSession session = req.getSession(false);
                if (session != null) session.invalidate();
                send(resp, 200, ToolResult.success());
            }
            default -> send(resp, ToolResult.error(405, "Use GET."));
        }
    }

    private void register(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        try {
            Args args = new Args(readInput(req));
            // Length limits are checked by CredentialRules; the Args limits only stop huge input.
            User user = auth.register(args.requiredStr("username", 200), args.requiredStr("password", 1000));
            startSession(req, user);
            send(resp, 201, userResponse(user));
        } catch (ToolError e) {
            send(resp, ToolResult.error(e.status(), e.getMessage()));
        }
    }

    private void login(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        try {
            Args args = new Args(readInput(req));
            User user = auth.login(args.requiredStr("username", 50), args.requiredStr("password", 200));
            startSession(req, user);
            send(resp, 200, userResponse(user));
        } catch (ToolError e) {
            send(resp, ToolResult.error(e.status(), e.getMessage()));
        }
    }

    /** Replace any existing session with a fresh one (prevents session fixation). */
    private static void startSession(HttpServletRequest req, User user) {
        HttpSession old = req.getSession(false);
        if (old != null) old.invalidate();
        HttpSession session = req.getSession(true);
        session.setAttribute(SESSION_USER_ID, user.id());
        session.setAttribute(SESSION_USERNAME, user.username());
    }

    private static JsonObject userResponse(User user) {
        JsonObject out = ToolResult.success();
        out.add("user", json(user));
        return out;
    }

    private static JsonObject json(User user) {
        JsonObject u = new JsonObject();
        u.addProperty("id", user.id());
        u.addProperty("username", user.username());
        return u;
    }
}
