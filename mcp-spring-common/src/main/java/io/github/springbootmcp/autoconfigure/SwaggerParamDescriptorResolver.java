package io.github.springbootmcp.autoconfigure;

import io.github.springbootmcp.core.descriptor.McpParamDescriptor;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.ArrayList;
import java.util.List;

/**
 * Parameter descriptor resolver that reads Swagger 2.x ({@code @ApiParam}) and
 * SpringDoc / OpenAPI 3.x ({@code @Parameter}, {@code @Schema}) annotations to extract
 * human-readable descriptions.
 *
 * <p>All annotation classes are loaded reflectively so that neither Swagger 2 nor
 * SpringDoc is a required runtime dependency — whichever is on the classpath is used.
 *
 * <p>Priority (highest first): {@code @Parameter} → {@code @ApiParam} → {@code @Schema} → reflection fallback.
 */
public class SwaggerParamDescriptorResolver implements McpScanner.ParamDescriptorResolver {

    // SpringDoc / OpenAPI 3
    private static final Class<? extends Annotation> OPENAPI_PARAMETER = tryLoad("io.swagger.v3.oas.annotations.Parameter");
    private static final Class<? extends Annotation> OPENAPI_SCHEMA    = tryLoad("io.swagger.v3.oas.annotations.media.Schema");

    // Swagger 2 / Springfox
    private static final Class<? extends Annotation> SWAGGER2_API_PARAM = tryLoad("io.swagger.annotations.ApiParam");

    @Override
    public List<McpParamDescriptor> resolve(Method method) {
        List<McpParamDescriptor> list = new ArrayList<>();
        Parameter[] params = method.getParameters();
        for (int i = 0; i < params.length; i++) {
            Parameter p = params[i];
            String name = p.isNamePresent() ? p.getName() : "arg" + i;
            String description = extractDescription(p);
            boolean required = extractRequired(p);
            list.add(McpParamDescriptor.builder()
                    .name(name)
                    .description(description)
                    .type(p.getType().getSimpleName())
                    .required(required)
                    .build());
        }
        return list;
    }

    // -------------------------------------------------------------------------
    // Annotation introspection helpers
    // -------------------------------------------------------------------------

    private String extractDescription(Parameter p) {
        // 1. @Parameter(description = "...")  — SpringDoc
        if (OPENAPI_PARAMETER != null) {
            Annotation ann = p.getAnnotation(OPENAPI_PARAMETER);
            if (ann != null) {
                String desc = readStringAttr(ann, "description");
                if (desc != null && !desc.isEmpty()) return desc;
            }
        }
        // 2. @ApiParam(value = "...")  — Swagger 2
        if (SWAGGER2_API_PARAM != null) {
            Annotation ann = p.getAnnotation(SWAGGER2_API_PARAM);
            if (ann != null) {
                String desc = readStringAttr(ann, "value");
                if (desc != null && !desc.isEmpty()) return desc;
            }
        }
        // 3. @Schema(description = "...")  — SpringDoc on parameter type
        if (OPENAPI_SCHEMA != null) {
            Annotation ann = p.getAnnotation(OPENAPI_SCHEMA);
            if (ann != null) {
                String desc = readStringAttr(ann, "description");
                if (desc != null && !desc.isEmpty()) return desc;
            }
        }
        return "";
    }

    private boolean extractRequired(Parameter p) {
        Class<?> type = p.getType();
        // Primitives (except boolean) are implicitly required
        if (type.isPrimitive()) return type != boolean.class;

        // @Parameter(required = true)
        if (OPENAPI_PARAMETER != null) {
            Annotation ann = p.getAnnotation(OPENAPI_PARAMETER);
            if (ann != null) {
                Boolean req = readBoolAttr(ann, "required");
                if (req != null) return req;
            }
        }
        // @ApiParam(required = true)
        if (SWAGGER2_API_PARAM != null) {
            Annotation ann = p.getAnnotation(SWAGGER2_API_PARAM);
            if (ann != null) {
                Boolean req = readBoolAttr(ann, "required");
                if (req != null) return req;
            }
        }
        // Non-primitives are optional by default
        return false;
    }

    // -------------------------------------------------------------------------
    // Reflective annotation attribute readers
    // -------------------------------------------------------------------------

    private static String readStringAttr(Annotation ann, String attr) {
        try {
            Object value = ann.annotationType().getMethod(attr).invoke(ann);
            return value instanceof String s ? s : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static Boolean readBoolAttr(Annotation ann, String attr) {
        try {
            Object value = ann.annotationType().getMethod(attr).invoke(ann);
            return value instanceof Boolean b ? b : null;
        } catch (Exception e) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private static Class<? extends Annotation> tryLoad(String className) {
        try {
            return (Class<? extends Annotation>) Class.forName(className);
        } catch (ClassNotFoundException e) {
            return null;
        }
    }
}
