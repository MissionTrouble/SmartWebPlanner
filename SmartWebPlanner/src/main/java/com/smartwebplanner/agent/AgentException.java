package com.smartwebplanner.agent;

/** The agent could not finish: missing API key, Gemini error, etc. */
public class AgentException extends Exception {

    private final int status;

    public AgentException(int status, String message) {
        super(message);
        this.status = status;
    }

    public int status() {
        return status;
    }
}
