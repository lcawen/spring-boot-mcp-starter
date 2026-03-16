package io.github.springbootmcp.core.server;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.time.Instant;

/**
 * Represents an active MCP client session.
 */
@Getter
@RequiredArgsConstructor
public class McpSession {

    private final String id;
    private final Instant createdAt = Instant.now();
    private volatile boolean initialized = false;

    public void markInitialized() {
        this.initialized = true;
    }
}
