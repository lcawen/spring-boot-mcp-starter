package io.github.springbootmcp.sample.webflux;

import io.github.springbootmcp.core.annotation.McpPrompt;
import io.github.springbootmcp.core.annotation.McpResource;
import io.github.springbootmcp.core.annotation.McpScan;
import io.github.springbootmcp.core.annotation.McpTool;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
@McpScan
public class CalculatorTools {

    // -------------------------------------------------------------------------
    // Tools
    // -------------------------------------------------------------------------

    @McpTool(description = "Add two integers and return their sum")
    public int add(int a, int b) {
        return a + b;
    }

    @McpTool(name = "multiply", description = "Multiply two numbers")
    public double multiply(double x, double y) {
        return x * y;
    }

    @McpTool(description = "Divide dividend by divisor. Throws if divisor is zero.")
    public double divide(double dividend, double divisor) {
        if (divisor == 0) throw new ArithmeticException("Division by zero");
        return dividend / divisor;
    }

    // -------------------------------------------------------------------------
    // Resources
    // -------------------------------------------------------------------------

    private static final Map<String, String> CONFIG = Map.of(
            "appName",  "webflux-mcp-sample",
            "version",  "1.0.0",
            "timezone", "UTC"
    );

    @McpResource(uri = "config://{key}", name = "Configuration",
                 description = "Read an application configuration value by key")
    public String getConfig(String key) {
        return CONFIG.getOrDefault(key, "<not found>");
    }

    // -------------------------------------------------------------------------
    // Prompts
    // -------------------------------------------------------------------------

    @McpPrompt(name = "math-tutor",
               description = "Generate a tutoring prompt for a given math topic")
    public String mathTutorPrompt(String topic) {
        return String.format(
                "You are a patient math tutor. Explain %s step by step using simple language " +
                "and concrete examples. After each step, ask if the student has questions.", topic);
    }
}
