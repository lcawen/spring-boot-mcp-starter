package io.github.springbootmcp.core.descriptor;

import lombok.Builder;
import lombok.Data;

import java.lang.reflect.Method;
import java.util.List;

/**
 * Descriptor for an MCP Prompt template.
 */
@Data
@Builder
public class McpPromptDescriptor {

    private String name;
    private String description;

    /** Arguments the prompt accepts. */
    private List<McpParamDescriptor> params;

    /** The Spring bean instance that owns the method. */
    private Object targetBean;

    /** The reflective method handle. */
    private Method targetMethod;
}
