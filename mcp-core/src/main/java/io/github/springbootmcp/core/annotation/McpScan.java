package io.github.springbootmcp.core.annotation;

import java.lang.annotation.*;

/**
 * Marks a Spring bean class as an MCP declaration class.
 * All methods within the class annotated with {@link McpTool}, {@link McpResource},
 * or {@link McpPrompt} will be scanned and registered as MCP capabilities.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface McpScan {
}
