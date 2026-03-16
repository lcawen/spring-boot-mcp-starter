package io.github.springbootmcp.webflux;

import io.github.springbootmcp.autoconfigure.McpProperties;
import io.github.springbootmcp.autoconfigure.McpScanner;
import io.github.springbootmcp.autoconfigure.SwaggerParamDescriptorResolver;
import io.github.springbootmcp.core.annotation.McpScan;
import io.github.springbootmcp.core.descriptor.McpPromptDescriptor;
import io.github.springbootmcp.core.descriptor.McpResourceDescriptor;
import io.github.springbootmcp.core.descriptor.McpToolDescriptor;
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
 * Auto-configuration for the Spring Boot WebFlux MCP Starter.
 *
 * <p>Activated when {@code plugin.mcp.enable=true} in application properties and the
 * reactive web application type is detected.
 */
@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.REACTIVE)
@ConditionalOnProperty(prefix = "plugin.mcp", name = "enable", havingValue = "true")
@EnableConfigurationProperties(McpProperties.class)
public class McpWebFluxAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(McpScanner.ParamDescriptorResolver.class)
    public McpScanner.ParamDescriptorResolver mcpParamDescriptorResolver() {
        return new SwaggerParamDescriptorResolver();
    }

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

    @Bean
    public McpServerController mcpServerController(McpServerEngine engine, McpProperties properties) {
        return new McpServerController(engine, properties);
    }
}
