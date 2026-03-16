package io.github.springbootmcp.core.annotation;

import java.lang.annotation.*;

/**
 * Marks a method within an {@link McpScan} class as an MCP Prompt provider.
 * The method should return a {@link String} representing the rendered prompt text.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface McpPrompt {

    /** Prompt name. Defaults to the method name if empty. */
    String name() default "";

    /** Human-readable description of the prompt. */
    String description() default "";
}
