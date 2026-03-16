package io.github.springbootmcp.webflux;

import com.fasterxml.jackson.core.JsonProcessingException;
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
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Reactive MCP Server endpoint implementing the <em>Streamable HTTP</em> transport
 * (MCP specification 2025-11-25) for Spring WebFlux applications.
 *
 * <h2>Endpoint: {@code /mcp}</h2>
 * <ul>
 *   <li><strong>POST /mcp</strong> — JSON-RPC message from client → synchronous reply.</li>
 *   <li><strong>GET /mcp</strong> — opens an SSE stream ({@code text/event-stream}) for
 *       server-initiated messages.</li>
 *   <li><strong>DELETE /mcp</strong> — terminates the session.</li>
 * </ul>
 */
@Slf4j
@RestController
@RequestMapping("/mcp")
@RequiredArgsConstructor
public class McpServerController {

    private static final String SESSION_HEADER = "MCP-Session-Id";

    private final McpServerEngine engine;
    private final McpProperties properties;
    private final ObjectMapper objectMapper = new ObjectMapper();

    /** Active SSE sinks keyed by session ID. */
    private final ConcurrentHashMap<String, Sinks.Many<ServerSentEvent<String>>> sseSinks =
            new ConcurrentHashMap<>();

    // =========================================================================
    // POST /mcp
    // =========================================================================

    @PostMapping(
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = {MediaType.APPLICATION_JSON_VALUE, MediaType.TEXT_EVENT_STREAM_VALUE}
    )
    public Mono<ResponseEntity<String>> handlePost(
            @RequestBody JsonRpcRequest body,
            @RequestHeader(value = SESSION_HEADER, required = false) String sessionId) {

        log.debug("MCP POST  session={}", sessionId);

        return Mono.fromCallable(() -> engine.process(body, sessionId))
                .<ResponseEntity<String>>map(result -> switch (result.getType()) {
                    case NOTIFICATION -> ResponseEntity.<String>accepted().build();

                    case SESSION_INVALID -> ResponseEntity.<String>status(HttpStatus.BAD_REQUEST)
                            .contentType(MediaType.APPLICATION_JSON)
                            .body("{\"error\":\"Session ID missing or invalid. Please initialize a session first.\"}");

                    case SESSION_NOT_FOUND -> ResponseEntity.<String>status(HttpStatus.NOT_FOUND)
                            .contentType(MediaType.APPLICATION_JSON)
                            .body("{\"error\":\"Session not found.\"}");

                    case RESPONSE -> buildJsonResponse(result);
                })
                .onErrorReturn(ResponseEntity.<String>status(HttpStatus.INTERNAL_SERVER_ERROR)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"jsonrpc\":\"2.0\",\"error\":{\"code\":-32603,\"message\":\"Internal error\"}}"));
    }

    // =========================================================================
    // GET /mcp  — SSE stream
    // =========================================================================

    /**
     * Opens a server-sent event stream for the given session.
     * The reactive pipeline completes naturally when the client disconnects,
     * or after the configured SSE timeout.
     */
    @GetMapping(produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<String>> openStream(
            @RequestHeader(value = SESSION_HEADER, required = false) String sessionId,
            @RequestHeader(value = "Last-Event-ID", required = false) String lastEventId) {

        log.debug("MCP GET (SSE open)  session={}", sessionId);

        if (sessionId != null && !engine.isValidSession(sessionId)) {
            return Flux.error(new IllegalArgumentException("Session not found: " + sessionId));
        }

        Sinks.Many<ServerSentEvent<String>> sink =
                Sinks.many().unicast().onBackpressureBuffer();

        if (sessionId != null) {
            Sinks.Many<ServerSentEvent<String>> previous = sseSinks.put(sessionId, sink);
            if (previous != null) previous.tryEmitComplete();
        }

        // Priming event so the client knows the stream is live
        ServerSentEvent<String> primeEvent = ServerSentEvent.<String>builder()
                .id("0")
                .comment("MCP SSE stream ready" + (sessionId != null ? " for session " + sessionId : ""))
                .build();

        Flux<ServerSentEvent<String>> stream = sink.asFlux()
                .doFinally(signal -> {
                    if (sessionId != null) sseSinks.remove(sessionId, sink);
                    log.debug("SSE stream closed for session {} ({})", sessionId, signal);
                });

        // Apply timeout if configured
        if (properties.getSseTimeoutSeconds() > 0) {
            stream = stream.timeout(Duration.ofSeconds(properties.getSseTimeoutSeconds()),
                    Flux.empty()); // complete on timeout instead of error
        }

        return Flux.concat(Flux.just(primeEvent), stream);
    }

    // =========================================================================
    // DELETE /mcp
    // =========================================================================

    @DeleteMapping
    public Mono<ResponseEntity<Void>> terminateSession(
            @RequestHeader(value = SESSION_HEADER, required = false) String sessionId) {

        log.debug("MCP DELETE  session={}", sessionId);

        if (sessionId == null) {
            return Mono.just(ResponseEntity.<Void>badRequest().build());
        }

        Sinks.Many<ServerSentEvent<String>> sink = sseSinks.remove(sessionId);
        if (sink != null) sink.tryEmitComplete();

        boolean removed = engine.terminateSession(sessionId);
        return Mono.just(removed
                ? ResponseEntity.<Void>ok().build()
                : ResponseEntity.<Void>status(HttpStatus.NOT_FOUND).build());
    }

    // =========================================================================
    // Public push API
    // =========================================================================

    /**
     * Pushes a JSON-RPC message to the client over its open SSE stream.
     *
     * @param sessionId target session
     * @param jsonRpc   serialized JSON-RPC message
     * @return {@code true} if the sink accepted the emission
     */
    public boolean pushToSession(String sessionId, String jsonRpc) {
        Sinks.Many<ServerSentEvent<String>> sink = sseSinks.get(sessionId);
        if (sink == null) return false;
        Sinks.EmitResult result = sink.tryEmitNext(
                ServerSentEvent.<String>builder().data(jsonRpc).build());
        if (result.isFailure()) {
            log.warn("Failed to push SSE event to session {}: {}", sessionId, result);
            sseSinks.remove(sessionId, sink);
        }
        return result.isSuccess();
    }

    // =========================================================================
    // Helpers
    // =========================================================================

    private ResponseEntity<String> buildJsonResponse(McpProcessResult result) {
        try {
            String body = objectMapper.writeValueAsString(result.getResponse());
            ResponseEntity.BodyBuilder builder = ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_JSON);
            if (result.getNewSessionId() != null) {
                builder.header(SESSION_HEADER, result.getNewSessionId());
                log.debug("MCP session created: {}", result.getNewSessionId());
            }
            return builder.body(body);
        } catch (JsonProcessingException e) {
            log.error("Failed to serialize MCP response", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body("{\"jsonrpc\":\"2.0\",\"error\":{\"code\":-32603,\"message\":\"Serialization error\"}}");
        }
    }
}
