package io.github.springbootmcp.autoconfigure;

import io.github.springbootmcp.core.descriptor.McpParamDescriptor;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.ArrayList;
import java.util.List;

/**
 * Baseline parameter resolver using Java reflection only.
 * Returns parameter names (requires {@code -parameters} compiler flag for meaningful names)
 * and marks all non-boolean primitives as required.
 *
 * <p>To enrich descriptions from Swagger/SpringDoc annotations, use
 * {@link SwaggerParamDescriptorResolver} or register a custom {@link McpScanner.ParamDescriptorResolver} bean.
 */
public class DefaultParamDescriptorResolver implements McpScanner.ParamDescriptorResolver {

    @Override
    public List<McpParamDescriptor> resolve(Method method) {
        List<McpParamDescriptor> list = new ArrayList<>();
        Parameter[] params = method.getParameters();
        for (int i = 0; i < params.length; i++) {
            Parameter p = params[i];
            String name = p.isNamePresent() ? p.getName() : "arg" + i;
            list.add(McpParamDescriptor.builder()
                    .name(name)
                    .description("")
                    .type(p.getType().getSimpleName())
                    .required(isRequired(p.getType()))
                    .build());
        }
        return list;
    }

    private static boolean isRequired(Class<?> type) {
        // primitives are always present; boolean is optional by convention
        return type.isPrimitive() && type != boolean.class;
    }
}
