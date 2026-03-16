package io.github.springbootmcp.core.protocol;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * JSON-RPC 2.0 error object.
 *
 * <p>Standard codes:
 * <ul>
 *   <li>-32700 Parse error</li>
 *   <li>-32600 Invalid Request</li>
 *   <li>-32601 Method not found</li>
 *   <li>-32602 Invalid params</li>
 *   <li>-32603 Internal error</li>
 * </ul>
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class JsonRpcError {

    private int code;
    private String message;
    private Object data;

    public static JsonRpcError of(int code, String message) {
        return new JsonRpcError(code, message, null);
    }
}
