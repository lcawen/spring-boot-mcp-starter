package io.github.springbootmcp.autoconfigure;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration properties for the Spring Boot MCP Server Starter.
 *
 * <pre>
 * plugin:
 *   mcp:
 *     enable: true
 *     stateless: false      # true = skip session-ID validation on every request
 *     server-name: my-service
 *     server-version: 1.0.0
 * </pre>
 */
@Data
@ConfigurationProperties(prefix = "plugin.mcp")
public class McpProperties {

    /** Whether to activate the MCP server. Defaults to {@code false}. */
    private boolean enable = false;

    /**
     * When {@code true}, the server does <em>not</em> enforce session-ID validation:
     * any request is processed regardless of whether {@code MCP-Session-Id} is present
     * or whether {@code initialize} has been called first.
     *
     * <p>When {@code false} (default), the spec-compliant session lifecycle is enforced:
     * every non-initialize request must carry a valid {@code MCP-Session-Id} obtained
     * during the initialize handshake; missing or unknown IDs yield HTTP 400.
     */
    private boolean stateless = false;

    /** Advertised server name returned during initialization. */
    private String serverName = "spring-boot-mcp-server";

    /** Advertised server version returned during initialization. */
    private String serverVersion = "1.0.0";

    /** Timeout in seconds for SSE keep-alive streams (0 = no timeout). */
    private long sseTimeoutSeconds = 300;
}
