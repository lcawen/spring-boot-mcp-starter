package io.github.springbootmcp.core.protocol;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Data;

/**
 * JSON-RPC 2.0 response. Exactly one of {@code result} or {@code error} is non-null.
 */
@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
public class JsonRpcResponse {

    private final String jsonrpc = "2.0";

    private Object id;
    private Object result;
    private JsonRpcError error;

    public static JsonRpcResponse success(Object id, Object result) {
        JsonRpcResponse r = new JsonRpcResponse();
        r.id = id;
        r.result = result;
        return r;
    }

    public static JsonRpcResponse failure(Object id, JsonRpcError error) {
        JsonRpcResponse r = new JsonRpcResponse();
        r.id = id;
        r.error = error;
        return r;
    }
}
