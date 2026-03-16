package io.github.springbootmcp.core.annotation;

import java.lang.annotation.*;

/**
 * Marks a method within an {@link McpScan} class as an MCP Resource provider.
 * The URI may contain path variables using the {@code {varName}} syntax.
 *
 * <p>Example: {@code @McpResource(uri = "config://{key}", name = "Configuration")}
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface McpResource {

    /** Resource URI template (e.g., {@code "file://{path}"}). Required. */
    String uri();

    /** Human-readable resource name. Defaults to the method name if empty. */
    String name() default "";

    /** Human-readable description of the resource. */
    String description() default "";

    /** MIME type of the resource content. Defaults to plain text. */
    String mimeType() default "text/plain";
}
