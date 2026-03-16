package io.github.springbootmcp.core.protocol;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.Data;

/**
 * JSON-RPC 2.0 request / notification.
 * A notification has no {@code id} field (id is null).
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class JsonRpcRequest {

    private String jsonrpc;

    /** String, Number, or null. Null indicates a notification (no response expected). */
    private Object id;

    private String method;

    /** Structured params: object or array. */
    private JsonNode params;

    public boolean isNotification() {
        return id == null;
    }
}
