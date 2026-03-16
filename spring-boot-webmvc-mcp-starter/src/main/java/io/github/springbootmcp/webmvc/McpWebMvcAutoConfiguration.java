package io.github.springbootmcp.webmvc;

import io.github.springbootmcp.autoconfigure.McpProperties;
import io.github.springbootmcp.autoconfigure.McpScanner;
import io.github.springbootmcp.autoconfigure.SwaggerParamDescriptorResolver;
import io.github.springbootmcp.core.descriptor.McpPromptDescriptor;
import io.github.springbootmcp.core.descriptor.McpResourceDescriptor;
import io.github.springbootmcp.core.descriptor.McpToolDescriptor;
import io.github.springbootmcp.core.annotation.McpScan;
import io.github.springbootmcp.core.server.McpServerEngine;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;

import java.util.Collection;
import java.util.List;

/**
 * Auto-configuration for the Spring Boot WebMVC MCP Starter.
 *
 * <p>Activated when {@code plugin.mcp.enable=true} is set in the application properties.
 * Scans all Spring beans annotated with {@link McpScan}, builds the descriptor model,
 * and registers an {@link McpServerController} at {@code /mcp}.
 */
@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(prefix = "plugin.mcp", name = "enable", havingValue = "true")
@EnableConfigurationProperties(McpProperties.class)
public class McpWebMvcAutoConfiguration {

    /**
     * Default parameter descriptor resolver.
     * Uses SwaggerParamDescriptorResolver to pick up @Parameter / @ApiParam / @Schema
     * descriptions if the corresponding dependency is on the classpath.
     * Override by registering a custom {@link McpScanner.ParamDescriptorResolver} bean.
     */
    @Bean
    @ConditionalOnMissingBean(McpScanner.ParamDescriptorResolver.class)
    public McpScanner.ParamDescriptorResolver mcpParamDescriptorResolver() {
        return new SwaggerParamDescriptorResolver();
    }

    /**
     * Core MCP engine — built once from all discovered {@link McpScan} beans.
     * Override by registering a custom {@link McpServerEngine} bean.
     */
    @Bean
    @ConditionalOnMissingBean
    public McpServerEngine mcpServerEngine(ApplicationContext ctx,
                                           McpScanner.ParamDescriptorResolver resolver,
                                           McpProperties properties) {
        Collection<Object> scanBeans = ctx.getBeansWithAnnotation(McpScan.class).values();
        List<McpToolDescriptor>     tools     = McpScanner.scanTools(scanBeans, resolver);
        List<McpResourceDescriptor> resources = McpScanner.scanResources(scanBeans);
        List<McpPromptDescriptor>   prompts   = McpScanner.scanPrompts(scanBeans, resolver);
        return new McpServerEngine(tools, resources, prompts, properties.isStateless());
    }

    /**
     * The MCP HTTP endpoint controller ({@code /mcp}).
     */
    @Bean
    public McpServerController mcpServerController(McpServerEngine engine, McpProperties properties) {
        return new McpServerController(engine, properties);
    }
}
