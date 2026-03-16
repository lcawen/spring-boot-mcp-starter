package io.github.springbootmcp.core.descriptor;

import lombok.Builder;
import lombok.Data;

import java.lang.reflect.Method;

/**
 * Descriptor for an MCP Resource, including its URI template and invocation target.
 */
@Data
@Builder
public class McpResourceDescriptor {

    /** URI template, may contain path variables: {@code config://{key}}. */
    private String uri;

    private String name;
    private String description;
    private String mimeType;

    /** The Spring bean instance that owns the method. */
    private Object targetBean;

    /** The reflective method handle. */
    private Method targetMethod;
}
