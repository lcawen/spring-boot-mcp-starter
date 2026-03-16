package io.github.springbootmcp.core.annotation;

import java.lang.annotation.*;

/**
 * Marks a method within an {@link McpScan} class as an MCP Tool.
 * The method's parameters are parsed from Swagger/SpringDoc annotations when available,
 * and a JSON Schema input schema is generated automatically.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface McpTool {

    /** Tool name. Defaults to the method name if empty. */
    String name() default "";

    /** Human-readable description of what the tool does. */
    String description() default "";
}
