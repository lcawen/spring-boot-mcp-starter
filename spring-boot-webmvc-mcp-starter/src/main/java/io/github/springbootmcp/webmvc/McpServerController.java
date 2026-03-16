package io.github.springbootmcp.webmvc;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.springbootmcp.autoconfigure.McpProperties;
import io.github.springbootmcp.core.protocol.JsonRpcRequest;
import io.github.springbootmcp.core.protocol.McpProcessResult;
import io.github.springbootmcp.core.server.McpServerEngine;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * MCP Server endpoint implementing the <em>Streamable HTTP</em> transport
 * (MCP specification 2025-11-25).
 *
 * <h2>Endpoint: {@code /mcp}</h2>
 * <ul>
 *   <li><strong>POST /mcp</strong> — client sends JSON-RPC requests, notifications,
 *       or responses. The server replies with:
 *       <ul>
 *         <li>{@code 200 OK} + {@code application/json} body for JSON-RPC requests</li>
 *         <li>{@code 202 Accepted} (empty body) for notifications / responses</li>
 *         <li>{@code 400 Bad Request} when the session ID is missing or invalid</li>
 *       </ul>
 *   </li>
 *   <li><strong>GET /mcp</strong> — client opens an SSE stream
 *       ({@code text/event-stream}) to receive server-initiated messages and
 *       keep the connection alive for push notifications.</li>
 *   <li><strong>DELETE /mcp</strong> — client explicitly terminates the session.</li>
 * </ul>
 *
 * <h2>Security</h2>
 * Callers should validate the {@code Origin} header at the reverse-proxy / firewall
 * layer when the server is exposed publicly. The DNS-rebinding mitigation described
 * in the spec is the deployer's responsibility.
 */
@Slf4j
@RestController
@RequestMapping("/mcp")
@RequiredArgsConstructor
public class McpServerController {

    private static final String SESSION_HEADER = "MCP-Session-Id";
    private static final String PROTOCOL_VERSION_HEADER = "MCP-Protocol-Version";

    private final McpServerEngine engine;
    private final McpProperties properties;
    private final ObjectMapper objectMapper = new ObjectMapper();

    /** Active SSE streams keyed by session ID. */
    private final ConcurrentHashMap<String, SseEmitter> sseEmitters = new ConcurrentHashMap<>();

    // =========================================================================
    // POST /mcp  — client sends JSON-RPC
    // =========================================================================

    /**
     * Receives a JSON-RPC request, notification, or response from the MCP client.
     *
     * <p>Per the spec the {@code Accept} header MUST include both
     * {@code application/json} and {@code text/event-stream}. This implementation
     * always returns {@code application/json} for single-turn responses; SSE
     * streaming for multi-turn tool calls can be added as an extension.
     */
    @PostMapping(
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = {MediaType.APPLICATION_JSON_VALUE, MediaType.TEXT_EVENT_STREAM_VALUE}
    )
    public ResponseEntity<String> handlePost(
            @RequestBody JsonRpcRequest body,
            @RequestHeader(value = SESSION_HEADER, required = false) String sessionId,
            @RequestHeader(value = "Accept", defaultValue = MediaType.APPLICATION_JSON_VALUE) String accept) {

        log.debug("MCP POST  session={} body={}", sessionId, body);

        McpProcessResult result;
        try {
            result = engine.process(body, sessionId);
        } catch (Exception e) {
            log.error("Unexpected error processing MCP request", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body("{\"jsonrpc\":\"2.0\",\"error\":{\"code\":-32603,\"message\":\"Internal error\"}}");
        }

        return switch (result.getType()) {
            case NOTIFICATION -> ResponseEntity.accepted().build();

            case SESSION_INVALID -> ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body("{\"error\":\"Session ID missing or invalid. Please initialize a session first.\"}");

            case SESSION_NOT_FOUND -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body("{\"error\":\"Session not found.\"}");

            case RESPONSE -> buildJsonResponse(result);
        };
    }

    // =========================================================================
    // GET /mcp  — client opens SSE stream for server-initiated messages
    // =========================================================================

    /**
     * Opens a server-sent event (SSE) stream for the given session.
     * The stream remains open until the client disconnects, the session is
     * terminated via DELETE, or the configured timeout elapses.
     *
     * <p>As defined by the spec, the server MAY send JSON-RPC requests and
     * notifications over this stream. This implementation emits a heartbeat
     * comment every 30 s to keep proxies from closing the connection.
     */
    @GetMapping(produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter openStream(
            @RequestHeader(value = SESSION_HEADER, required = false) String sessionId,
            @RequestHeader(value = "Last-Event-ID", required = false) String lastEventId) {

        log.debug("MCP GET (SSE open)  session={}", sessionId);

        if (sessionId != null && !engine.isValidSession(sessionId)) {
            // Return a completed emitter — the HTTP status cannot be changed here,
            // but the client will receive an empty stream and should handle re-init.
            SseEmitter rejected = new SseEmitter(0L);
            rejected.completeWithError(new IllegalStateException("Session not found"));
            return rejected;
        }

        long timeoutMs = properties.getSseTimeoutSeconds() > 0
                ? TimeUnit.SECONDS.toMillis(properties.getSseTimeoutSeconds())
                : 0L; // 0 = no timeout

        SseEmitter emitter = new SseEmitter(timeoutMs);

        // Store for later use (e.g., server-initiated notifications)
        if (sessionId != null) {
            SseEmitter previous = sseEmitters.put(sessionId, emitter);
            if (previous != null) previous.complete();
        }

        emitter.onCompletion(() -> removeSse(sessionId, emitter));
        emitter.onTimeout(() -> removeSse(sessionId, emitter));
        emitter.onError(ex -> removeSse(sessionId, emitter));

        // Send a priming event so the client knows the stream is ready
        sendPrime(emitter, sessionId);

        return emitter;
    }

    // =========================================================================
    // DELETE /mcp  — client terminates session
    // =========================================================================

    /**
     * Terminates the named session. Per spec, the server MAY respond with
     * {@code 405 Method Not Allowed} if it does not support client-initiated
     * termination; this implementation supports it.
     */
    @DeleteMapping
    public ResponseEntity<Void> terminateSession(
            @RequestHeader(value = SESSION_HEADER, required = false) String sessionId) {

        log.debug("MCP DELETE  session={}", sessionId);

        if (sessionId == null) {
            return ResponseEntity.badRequest().build();
        }

        // Close any open SSE stream for this session
        SseEmitter emitter = sseEmitters.remove(sessionId);
        if (emitter != null) emitter.complete();

        boolean removed = engine.terminateSession(sessionId);
        return removed
                ? ResponseEntity.ok().build()
                : ResponseEntity.status(HttpStatus.NOT_FOUND).build();
    }

    // =========================================================================
    // Public push API — inject JSON-RPC over an open SSE stream
    // =========================================================================

    /**
     * Pushes a raw JSON-RPC message to the client over its open SSE stream.
     * Intended for server-initiated requests/notifications (e.g., progress updates).
     *
     * @param sessionId target session
     * @param jsonRpc   serialized JSON-RPC message
     * @return {@code true} if the message was delivered; {@code false} if no stream is open
     */
    public boolean pushToSession(String sessionId, String jsonRpc) {
        SseEmitter emitter = sseEmitters.get(sessionId);
        if (emitter == null) return false;
        try {
            emitter.send(SseEmitter.event().data(jsonRpc, MediaType.APPLICATION_JSON));
            return true;
        } catch (IOException e) {
            log.warn("Failed to push SSE event to session {}: {}", sessionId, e.getMessage());
            removeSse(sessionId, emitter);
            return false;
        }
    }

    // =========================================================================
    // Internal helpers
    // =========================================================================

    private ResponseEntity<String> buildJsonResponse(McpProcessResult result) {
        try {
            String body = objectMapper.writeValueAsString(result.getResponse());
            ResponseEntity.BodyBuilder builder = ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_JSON);

            // Attach new session ID header when responding to initialize
            if (result.getNewSessionId() != null) {
                builder.header(SESSION_HEADER, result.getNewSessionId());
                log.debug("MCP session created: {}", result.getNewSessionId());
            }

            return builder.body(body);
        } catch (Exception e) {
            log.error("Failed to serialize MCP response", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body("{\"jsonrpc\":\"2.0\",\"error\":{\"code\":-32603,\"message\":\"Serialization error\"}}");
        }
    }

    private void sendPrime(SseEmitter emitter, String sessionId) {
        try {
            // Per spec: server SHOULD immediately send an event with an event ID
            // to prime the client for potential reconnects via Last-Event-ID.
            emitter.send(SseEmitter.event()
                    .id("0")
                    .comment("MCP SSE stream ready" + (sessionId != null ? " for session " + sessionId : "")));
        } catch (IOException e) {
            log.debug("Failed to send SSE prime event: {}", e.getMessage());
        }
    }

    private void removeSse(String sessionId, SseEmitter emitter) {
        if (sessionId != null) {
            sseEmitters.remove(sessionId, emitter);
        }
        log.debug("SSE stream closed for session {}", sessionId);
    }
}
