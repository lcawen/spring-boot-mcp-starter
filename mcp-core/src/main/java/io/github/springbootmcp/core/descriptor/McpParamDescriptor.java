package io.github.springbootmcp.core.descriptor;

import lombok.Builder;
import lombok.Data;

/**
 * Describes a single method parameter for MCP schema generation.
 */
@Data
@Builder
public class McpParamDescriptor {

    /** Parameter name (from reflection or annotation). */
    private String name;

    /** Human-readable description (from @ApiParam, @Parameter, @Schema, etc.). */
    private String description;

    /** Simple Java type name (e.g., "int", "String", "boolean"). */
    private String type;

    /** Whether this parameter is required. */
    private boolean required;
}
