package io.github.springbootmcp.core.protocol;

import lombok.Getter;

/**
 * Encapsulates the outcome of processing a single MCP message.
 * The HTTP adapter layer translates this into the appropriate HTTP response.
 */
@Getter
public final class McpProcessResult {

    public enum Type {
        /** JSON-RPC response ready — return 200 OK with JSON body. */
        RESPONSE,
        /** Notification processed — return 202 Accepted with no body. */
        NOTIFICATION,
        /** Session ID missing or invalid — return 400 Bad Request. */
        SESSION_INVALID,
        /** Session not found (e.g., on DELETE) — return 404 Not Found. */
        SESSION_NOT_FOUND
    }

    private final Type type;

    /** Non-null when {@code type == RESPONSE}. */
    private final JsonRpcResponse response;

    /** Non-null when this result carries a newly created session ID (initialize flow). */
    private final String newSessionId;

    private McpProcessResult(Type type, JsonRpcResponse response, String newSessionId) {
        this.type = type;
        this.response = response;
        this.newSessionId = newSessionId;
    }

    public static McpProcessResult response(JsonRpcResponse response) {
        return new McpProcessResult(Type.RESPONSE, response, null);
    }

    public static McpProcessResult initialize(JsonRpcResponse response, String newSessionId) {
        return new McpProcessResult(Type.RESPONSE, response, newSessionId);
    }

    public static McpProcessResult notification() {
        return new McpProcessResult(Type.NOTIFICATION, null, null);
    }

    public static McpProcessResult sessionInvalid() {
        return new McpProcessResult(Type.SESSION_INVALID, null, null);
    }

    public static McpProcessResult sessionNotFound() {
        return new McpProcessResult(Type.SESSION_NOT_FOUND, null, null);
    }

    public boolean isResponse() {
        return type == Type.RESPONSE;
    }
}
