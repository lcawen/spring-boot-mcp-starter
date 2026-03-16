package io.github.springbootmcp.core.server;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.springbootmcp.core.descriptor.McpParamDescriptor;
import io.github.springbootmcp.core.descriptor.McpPromptDescriptor;
import io.github.springbootmcp.core.descriptor.McpResourceDescriptor;
import io.github.springbootmcp.core.descriptor.McpToolDescriptor;
import io.github.springbootmcp.core.protocol.JsonRpcError;
import io.github.springbootmcp.core.protocol.JsonRpcRequest;
import io.github.springbootmcp.core.protocol.JsonRpcResponse;
import io.github.springbootmcp.core.protocol.McpProcessResult;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Framework-agnostic MCP protocol engine.
 *
 * <p>Handles all MCP methods defined in the 2025-11-25 specification:
 * {@code initialize}, {@code tools/list}, {@code tools/call}, {@code resources/list},
 * {@code resources/read}, {@code prompts/list}, {@code prompts/get}, {@code ping}.
 *
 * <p>When {@code stateless=false} (default), the spec-compliant session lifecycle is
 * enforced: every non-initialize request must carry a valid {@code MCP-Session-Id}.
 * When {@code stateless=true}, session-ID validation is skipped entirely so that
 * clients can call any method without a prior {@code initialize} handshake.
 */
public class McpServerEngine {

    private static final String PROTOCOL_VERSION = "2025-11-25";
    private static final String SERVER_NAME = "spring-boot-mcp-server";
    private static final String SERVER_VERSION = "1.0.0";

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final List<McpToolDescriptor> tools;
    private final List<McpResourceDescriptor> resources;
    private final List<McpPromptDescriptor> prompts;
    private final McpSessionManager sessionManager = new McpSessionManager();

    /**
     * Whether to skip session-ID validation on every incoming request.
     * Controlled by {@code plugin.mcp.stateless} in application properties.
     */
    private final boolean stateless;

    public McpServerEngine(List<McpToolDescriptor> tools,
                           List<McpResourceDescriptor> resources,
                           List<McpPromptDescriptor> prompts,
                           boolean stateless) {
        this.tools = List.copyOf(tools);
        this.resources = List.copyOf(resources);
        this.prompts = List.copyOf(prompts);
        this.stateless = stateless;
    }

    // -------------------------------------------------------------------------
    // Public API
    // -------------------------------------------------------------------------

    public boolean isValidSession(String sessionId) {
        return sessionManager.isValid(sessionId);
    }

    public boolean terminateSession(String sessionId) {
        return sessionManager.remove(sessionId);
    }

    /**
     * Processes a raw JSON-RPC message body and returns a typed result.
     *
     * @param req      raw JSON
     * @param sessionId value of {@code MCP-Session-Id} request header, or null
     * @return processing result — the HTTP adapter maps this to an HTTP response
     */
    public McpProcessResult process(JsonRpcRequest req, String sessionId) {
        if (req.getMethod() == null) {
            return error(req.getId(), -32600, "Invalid Request: missing method");
        }

        // Notifications have no id — process silently, no response
        if (req.isNotification()) {
            handleNotification(req, sessionId);
            return McpProcessResult.notification();
        }

        // Stateful mode: all non-initialize requests require a valid session ID
        if (!stateless && !"initialize".equals(req.getMethod()) && !sessionManager.isValid(sessionId)) {
            return McpProcessResult.sessionInvalid();
        }

        return switch (req.getMethod()) {
            case "initialize"      -> handleInitialize(req);
            case "tools/list"      -> handleToolsList(req);
            case "tools/call"      -> handleToolsCall(req);
            case "resources/list"  -> handleResourcesList(req);
            case "resources/read"  -> handleResourcesRead(req);
            case "prompts/list"    -> handlePromptsList(req);
            case "prompts/get"     -> handlePromptsGet(req);
            case "ping"            -> ok(req.getId(), Collections.emptyMap());
            default                -> error(req.getId(), -32601, "Method not found: " + req.getMethod());
        };
    }

    // -------------------------------------------------------------------------
    // Notification handler (fire-and-forget, no response)
    // -------------------------------------------------------------------------

    private void handleNotification(JsonRpcRequest req, String sessionId) {
        if ("initialized".equals(req.getMethod()) && sessionManager.isValid(sessionId)) {
            McpSession session = sessionManager.get(sessionId);
            if (session != null) session.markInitialized();
        }
        // Other notifications are silently ignored
    }

    // -------------------------------------------------------------------------
    // Request handlers
    // -------------------------------------------------------------------------

    private McpProcessResult handleInitialize(JsonRpcRequest req) {
        String newSessionId = sessionManager.create();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("protocolVersion", PROTOCOL_VERSION);
        result.put("capabilities", buildCapabilities());
        result.put("serverInfo", Map.of("name", SERVER_NAME, "version", SERVER_VERSION));

        return McpProcessResult.initialize(JsonRpcResponse.success(req.getId(), result), newSessionId);
    }

    private McpProcessResult handleToolsList(JsonRpcRequest req) {
        List<Map<String, Object>> list = tools.stream().map(t -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", t.getName());
            m.put("description", t.getDescription());
            m.put("inputSchema", t.getInputSchema());
            return m;
        }).toList();
        return ok(req.getId(), Map.of("tools", list));
    }

    private McpProcessResult handleToolsCall(JsonRpcRequest req) {
        JsonNode params = req.getParams();
        if (params == null || !params.has("name")) {
            return error(req.getId(), -32602, "Invalid params: missing 'name'");
        }
        String name = params.path("name").asText();
        JsonNode arguments = params.path("arguments");

        McpToolDescriptor tool = tools.stream()
                .filter(t -> t.getName().equals(name))
                .findFirst().orElse(null);

        if (tool == null) {
            return error(req.getId(), -32602, "Unknown tool: " + name);
        }

        try {
            Object[] args = buildMethodArgs(tool.getTargetMethod(), tool.getParams(), arguments);
            Object result = tool.getTargetMethod().invoke(tool.getTargetBean(), args);
            String text = serializeResult(result);
            return ok(req.getId(), Map.of("content", List.of(Map.of("type", "text", "text", text))));
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            return error(req.getId(), -32603, "Tool execution failed: " + (cause != null ? cause.getMessage() : e.getMessage()));
        } catch (Exception e) {
            return error(req.getId(), -32603, "Internal error: " + e.getMessage());
        }
    }

    private McpProcessResult handleResourcesList(JsonRpcRequest req) {
        List<Map<String, Object>> list = resources.stream().map(r -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("uri", r.getUri());
            m.put("name", r.getName());
            if (r.getDescription() != null && !r.getDescription().isEmpty()) m.put("description", r.getDescription());
            if (r.getMimeType() != null && !r.getMimeType().isEmpty()) m.put("mimeType", r.getMimeType());
            return m;
        }).toList();
        return ok(req.getId(), Map.of("resources", list));
    }

    private McpProcessResult handleResourcesRead(JsonRpcRequest req) {
        JsonNode params = req.getParams();
        if (params == null || !params.has("uri")) {
            return error(req.getId(), -32602, "Invalid params: missing 'uri'");
        }
        String uri = params.path("uri").asText();

        for (McpResourceDescriptor res : resources) {
            Map<String, String> vars = matchUriTemplate(res.getUri(), uri);
            if (vars == null) continue;
            try {
                Object[] args = buildArgsFromMap(res.getTargetMethod(), vars);
                Object result = res.getTargetMethod().invoke(res.getTargetBean(), args);
                String text = serializeResult(result);
                Map<String, Object> content = new LinkedHashMap<>();
                content.put("uri", uri);
                content.put("text", text);
                if (res.getMimeType() != null) content.put("mimeType", res.getMimeType());
                return ok(req.getId(), Map.of("contents", List.of(content)));
            } catch (InvocationTargetException e) {
                Throwable cause = e.getCause();
                return error(req.getId(), -32603, "Resource read failed: " + (cause != null ? cause.getMessage() : e.getMessage()));
            } catch (Exception e) {
                return error(req.getId(), -32603, "Internal error: " + e.getMessage());
            }
        }
        return error(req.getId(), -32602, "Resource not found: " + uri);
    }

    private McpProcessResult handlePromptsList(JsonRpcRequest req) {
        List<Map<String, Object>> list = prompts.stream().map(p -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", p.getName());
            if (p.getDescription() != null && !p.getDescription().isEmpty()) m.put("description", p.getDescription());
            if (p.getParams() != null && !p.getParams().isEmpty()) {
                m.put("arguments", p.getParams().stream().map(param -> {
                    Map<String, Object> a = new LinkedHashMap<>();
                    a.put("name", param.getName());
                    if (param.getDescription() != null && !param.getDescription().isEmpty()) a.put("description", param.getDescription());
                    a.put("required", param.isRequired());
                    return a;
                }).toList());
            }
            return m;
        }).toList();
        return ok(req.getId(), Map.of("prompts", list));
    }

    private McpProcessResult handlePromptsGet(JsonRpcRequest req) {
        JsonNode params = req.getParams();
        if (params == null || !params.has("name")) {
            return error(req.getId(), -32602, "Invalid params: missing 'name'");
        }
        String name = params.path("name").asText();
        JsonNode arguments = params.path("arguments");

        McpPromptDescriptor prompt = prompts.stream()
                .filter(p -> p.getName().equals(name))
                .findFirst().orElse(null);

        if (prompt == null) {
            return error(req.getId(), -32602, "Unknown prompt: " + name);
        }

        try {
            Object[] args = buildMethodArgs(prompt.getTargetMethod(), prompt.getParams(), arguments);
            Object result = prompt.getTargetMethod().invoke(prompt.getTargetBean(), args);
            String text = serializeResult(result);

            Map<String, Object> message = Map.of(
                    "role", "user",
                    "content", Map.of("type", "text", "text", text));

            Map<String, Object> response = new LinkedHashMap<>();
            if (prompt.getDescription() != null) response.put("description", prompt.getDescription());
            response.put("messages", List.of(message));
            return ok(req.getId(), response);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            return error(req.getId(), -32603, "Prompt execution failed: " + (cause != null ? cause.getMessage() : e.getMessage()));
        } catch (Exception e) {
            return error(req.getId(), -32603, "Internal error: " + e.getMessage());
        }
    }

    // -------------------------------------------------------------------------
    // Argument binding helpers
    // -------------------------------------------------------------------------

    private Object[] buildMethodArgs(Method method, List<McpParamDescriptor> paramDescs, JsonNode arguments) throws Exception {
        Parameter[] parameters = method.getParameters();
        Object[] args = new Object[parameters.length];
        for (int i = 0; i < parameters.length; i++) {
            String name = (paramDescs != null && i < paramDescs.size())
                    ? paramDescs.get(i).getName()
                    : (parameters[i].isNamePresent() ? parameters[i].getName() : "arg" + i);
            JsonNode node = (arguments != null && !arguments.isNull()) ? arguments.get(name) : null;
            args[i] = convertArg(node, parameters[i].getType());
        }
        return args;
    }

    private Object[] buildArgsFromMap(Method method, Map<String, String> vars) throws Exception {
        Parameter[] parameters = method.getParameters();
        Object[] args = new Object[parameters.length];
        for (int i = 0; i < parameters.length; i++) {
            String name = parameters[i].isNamePresent() ? parameters[i].getName() : "arg" + i;
            String value = vars.get(name);
            args[i] = convertStringArg(value, parameters[i].getType());
        }
        return args;
    }

    private Object convertArg(JsonNode node, Class<?> type) throws Exception {
        if (node == null || node.isNull()) {
            if (type == int.class || type == long.class) return 0;
            if (type == double.class || type == float.class) return 0.0d;
            if (type == boolean.class) return false;
            return null;
        }
        if (type == int.class || type == Integer.class) return node.asInt();
        if (type == long.class || type == Long.class) return node.asLong();
        if (type == double.class || type == Double.class) return node.asDouble();
        if (type == float.class || type == Float.class) return (float) node.asDouble();
        if (type == boolean.class || type == Boolean.class) return node.asBoolean();
        if (type == String.class) return node.isTextual() ? node.asText() : node.toString();
        return objectMapper.treeToValue(node, type);
    }

    private Object convertStringArg(String value, Class<?> type) {
        if (value == null) {
            if (type == int.class || type == long.class) return 0;
            if (type == double.class || type == float.class) return 0.0d;
            if (type == boolean.class) return false;
            return null;
        }
        if (type == int.class || type == Integer.class) return Integer.parseInt(value);
        if (type == long.class || type == Long.class) return Long.parseLong(value);
        if (type == double.class || type == Double.class) return Double.parseDouble(value);
        if (type == float.class || type == Float.class) return Float.parseFloat(value);
        if (type == boolean.class || type == Boolean.class) return Boolean.parseBoolean(value);
        return value;
    }

    // -------------------------------------------------------------------------
    // URI template matching  (e.g. "config://{key}" → {key: "foo"})
    // -------------------------------------------------------------------------

    private static final Pattern VAR_PATTERN = Pattern.compile("\\{([^}]+)}");

    private Map<String, String> matchUriTemplate(String template, String uri) {
        // Build a named-group regex from the template
        StringBuilder regex = new StringBuilder("^");
        Matcher varMatcher = VAR_PATTERN.matcher(template);
        int last = 0;
        List<String> varNames = new ArrayList<>();
        while (varMatcher.find()) {
            regex.append(Pattern.quote(template.substring(last, varMatcher.start())));
            String varName = varMatcher.group(1);
            varNames.add(varName);
            regex.append("([^/]+)");
            last = varMatcher.end();
        }
        regex.append(Pattern.quote(template.substring(last)));
        regex.append("$");

        Matcher m = Pattern.compile(regex.toString()).matcher(uri);
        if (!m.matches()) return null;

        Map<String, String> vars = new LinkedHashMap<>();
        for (int i = 0; i < varNames.size(); i++) {
            vars.put(varNames.get(i), m.group(i + 1));
        }
        return vars;
    }

    // -------------------------------------------------------------------------
    // Capability advertisement
    // -------------------------------------------------------------------------

    private Map<String, Object> buildCapabilities() {
        Map<String, Object> caps = new LinkedHashMap<>();
        if (!tools.isEmpty()) caps.put("tools", Map.of("listChanged", false));
        if (!resources.isEmpty()) caps.put("resources", Map.of("listChanged", false, "subscribe", false));
        if (!prompts.isEmpty()) caps.put("prompts", Map.of("listChanged", false));
        return caps;
    }

    // -------------------------------------------------------------------------
    // Result serialization
    // -------------------------------------------------------------------------

    private String serializeResult(Object result) throws Exception {
        if (result == null) return "null";
        if (result instanceof String s) return s;
        if (result instanceof Number || result instanceof Boolean || result instanceof Character) return result.toString();
        return objectMapper.writeValueAsString(result);
    }

    // -------------------------------------------------------------------------
    // Response builders
    // -------------------------------------------------------------------------

    private McpProcessResult ok(Object id, Object result) {
        return McpProcessResult.response(JsonRpcResponse.success(id, result));
    }

    private McpProcessResult error(Object id, int code, String message) {
        return McpProcessResult.response(JsonRpcResponse.failure(id, JsonRpcError.of(code, message)));
    }
}
