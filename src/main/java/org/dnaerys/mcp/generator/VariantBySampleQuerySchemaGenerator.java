package org.dnaerys.mcp.generator;

import io.quarkiverse.mcp.server.OutputSchemaGenerator;
import jakarta.enterprise.context.ApplicationScoped;
import java.lang.reflect.Type;
import java.util.Map;

import static org.dnaerys.mcp.generator.JsonSchema.array;
import static org.dnaerys.mcp.generator.JsonSchema.integer;
import static org.dnaerys.mcp.generator.JsonSchema.string;

/**
 * Output schema for in-samples variant queries (findVariantsInSamples).
 * Wrapper object: totalCount is always present; the variantsBySample array
 * (variants grouped per sample) is present only when countOnly=false.
 */
@ApplicationScoped
public class VariantBySampleQuerySchemaGenerator implements OutputSchemaGenerator {

    @Override
    public Map<String, Object> generate(Type type) {
        JsonSchema sampleVariants = JsonSchema.object()
            .property("sample", string().description("Sample name"))
            .property("variants", array(VariantQuerySchemaGenerator.variant()))
            .required("sample", "variants");

        return JsonSchema.object()
            .property("totalCount", integer().description(VariantQuerySchemaGenerator.TOTAL_COUNT_DESC))
            .property("variantsBySample", array(sampleVariants))
            .required("totalCount")
            .toMap();
    }
}
