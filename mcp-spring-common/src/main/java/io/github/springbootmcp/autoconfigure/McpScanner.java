package io.github.springbootmcp.autoconfigure;

import io.github.springbootmcp.core.annotation.McpPrompt;
import io.github.springbootmcp.core.annotation.McpResource;
import io.github.springbootmcp.core.annotation.McpScan;
import io.github.springbootmcp.core.annotation.McpTool;
import io.github.springbootmcp.core.descriptor.*;
import org.springframework.aop.support.AopUtils;
import org.springframework.core.annotation.AnnotationUtils;

import java.lang.reflect.Method;
import java.util.*;

/**
 * Spring-aware scanner that reads {@link McpScan} beans and produces MCP descriptors.
 *
 * <p>Uses {@link AopUtils#getTargetClass} to transparently handle CGLIB / JDK proxies,
 * and delegates parameter description resolution to {@link ParamDescriptorResolver}.
 */
public final class McpScanner {

    private McpScanner() {}

    // -------------------------------------------------------------------------
    // Public scan methods
    // -------------------------------------------------------------------------

    public static List<McpToolDescriptor> scanTools(Collection<Object> beans, ParamDescriptorResolver resolver) {
        List<McpToolDescriptor> list = new ArrayList<>();
        for (Object bean : beans) {
            Class<?> cls = getTargetClass(bean);
            if (AnnotationUtils.findAnnotation(cls, McpScan.class) == null) continue;
            for (Method m : cls.getDeclaredMethods()) {
                McpTool ann = AnnotationUtils.findAnnotation(m, McpTool.class);
                if (ann == null) continue;
                m.setAccessible(true);
                String name = ann.name().isEmpty() ? m.getName() : ann.name();
                List<McpParamDescriptor> params = resolver.resolve(m);
                list.add(McpToolDescriptor.builder()
                        .name(name)
                        .description(ann.description())
                        .inputSchema(buildJsonSchema(params))
                        .targetBean(bean)
                        .targetMethod(m)
                        .params(params)
                        .build());
            }
        }
        return list;
    }

    public static List<McpResourceDescriptor> scanResources(Collection<Object> beans) {
        List<McpResourceDescriptor> list = new ArrayList<>();
        for (Object bean : beans) {
            Class<?> cls = getTargetClass(bean);
            if (AnnotationUtils.findAnnotation(cls, McpScan.class) == null) continue;
            for (Method m : cls.getDeclaredMethods()) {
                McpResource ann = AnnotationUtils.findAnnotation(m, McpResource.class);
                if (ann == null) continue;
                m.setAccessible(true);
                list.add(McpResourceDescriptor.builder()
                        .uri(ann.uri())
                        .name(ann.name().isEmpty() ? m.getName() : ann.name())
                        .description(ann.description())
                        .mimeType(ann.mimeType())
                        .targetBean(bean)
                        .targetMethod(m)
                        .build());
            }
        }
        return list;
    }

    public static List<McpPromptDescriptor> scanPrompts(Collection<Object> beans, ParamDescriptorResolver resolver) {
        List<McpPromptDescriptor> list = new ArrayList<>();
        for (Object bean : beans) {
            Class<?> cls = getTargetClass(bean);
            if (AnnotationUtils.findAnnotation(cls, McpScan.class) == null) continue;
            for (Method m : cls.getDeclaredMethods()) {
                McpPrompt ann = AnnotationUtils.findAnnotation(m, McpPrompt.class);
                if (ann == null) continue;
                m.setAccessible(true);
                String name = ann.name().isEmpty() ? m.getName() : ann.name();
                list.add(McpPromptDescriptor.builder()
                        .name(name)
                        .description(ann.description())
                        .params(resolver.resolve(m))
                        .targetBean(bean)
                        .targetMethod(m)
                        .build());
            }
        }
        return list;
    }

    // -------------------------------------------------------------------------
    // JSON Schema builder
    // -------------------------------------------------------------------------

    static Map<String, Object> buildJsonSchema(List<McpParamDescriptor> params) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        Map<String, Object> props = new LinkedHashMap<>();
        List<String> required = new ArrayList<>();
        for (McpParamDescriptor p : params) {
            Map<String, Object> prop = new LinkedHashMap<>();
            prop.put("type", mapJavaTypeToJson(p.getType()));
            if (p.getDescription() != null && !p.getDescription().isEmpty()) {
                prop.put("description", p.getDescription());
            }
            props.put(p.getName(), prop);
            if (p.isRequired()) required.add(p.getName());
        }
        schema.put("properties", props);
        if (!required.isEmpty()) schema.put("required", required);
        return schema;
    }

    static String mapJavaTypeToJson(String type) {
        if (type == null) return "string";
        return switch (type.toLowerCase()) {
            case "int", "integer", "long", "short", "byte" -> "integer";
            case "double", "float", "bigdecimal" -> "number";
            case "boolean" -> "boolean";
            default -> "string";
        };
    }

    private static Class<?> getTargetClass(Object bean) {
        try {
            return AopUtils.getTargetClass(bean);
        } catch (Exception e) {
            return bean.getClass();
        }
    }

    // -------------------------------------------------------------------------
    // SPI
    // -------------------------------------------------------------------------

    /**
     * Strategy for resolving parameter names and descriptions from a method.
     * Implementations may read Swagger 2.x, SpringDoc 3.x, or plain reflection.
     */
    public interface ParamDescriptorResolver {
        List<McpParamDescriptor> resolve(Method method);
    }
}
