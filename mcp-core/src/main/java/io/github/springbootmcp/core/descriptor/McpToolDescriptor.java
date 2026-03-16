package io.github.springbootmcp.core.descriptor;

import lombok.Builder;
import lombok.Data;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;

/**
 * Descriptor for an MCP Tool, capturing everything needed to expose and invoke it.
 */
@Data
@Builder
public class McpToolDescriptor {

    private String name;
    private String description;

    /** JSON Schema (type:object + properties) for the tool's input. */
    private Map<String, Object> inputSchema;

    /** Parameters in declaration order (mirrors inputSchema). */
    private List<McpParamDescriptor> params;

    /** The Spring bean instance that owns the method. */
    private Object targetBean;

    /** The reflective method handle. */
    private Method targetMethod;
}
