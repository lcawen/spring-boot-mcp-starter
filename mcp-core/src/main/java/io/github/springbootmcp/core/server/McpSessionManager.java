package io.github.springbootmcp.core.server;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe MCP session store.
 */
public class McpSessionManager {

    private final ConcurrentHashMap<String, McpSession> sessions = new ConcurrentHashMap<>();

    /** Creates a new session and returns its ID. */
    public String create() {
        String id = UUID.randomUUID().toString();
        sessions.put(id, new McpSession(id));
        return id;
    }

    public boolean isValid(String id) {
        return id != null && sessions.containsKey(id);
    }

    public McpSession get(String id) {
        return sessions.get(id);
    }

    /** Removes the session. Returns {@code true} if it existed. */
    public boolean remove(String id) {
        return sessions.remove(id) != null;
    }
}
