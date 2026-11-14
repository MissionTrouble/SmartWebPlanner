package com.smartwebplanner.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebFilter;
import jakarta.servlet.http.HttpFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;

/**
 * Stop browsers caching the HTML/JS/CSS, so a redeployed WAR takes effect
 * without a hard refresh. ("no-store" rather than revalidation, because
 * Maven stamps every file in the WAR with the same 1980 date, so the
 * Last-Modified/ETag headers can't tell builds apart.)
 */
@WebFilter(urlPatterns = {"*.html", "*.js", "*.css", "/"})
public class NoCacheFilter extends HttpFilter {

    @Override
    protected void doFilter(HttpServletRequest req, HttpServletResponse resp, FilterChain chain)
            throws IOException, ServletException {
        resp.setHeader("Cache-Control", "no-store");
        chain.doFilter(req, resp);
    }
}
