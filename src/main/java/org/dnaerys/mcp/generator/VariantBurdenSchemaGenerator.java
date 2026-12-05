package org.dnaerys.mcp.generator;

import java.lang.reflect.Type;
import java.util.Map;
import io.quarkiverse.mcp.server.OutputSchemaGenerator;
import jakarta.enterprise.context.ApplicationScoped;

import static org.dnaerys.mcp.generator.JsonSchema.string;

/** Output schema of computeVariantBurden; properties in the order of {@code DnaerysClient.VariantBurden}. */
@ApplicationScoped
public class VariantBurdenSchemaGenerator implements OutputSchemaGenerator {

    @Override
    public Map<String, Object> generate(Type type) {
        return JsonSchema.object() // CallToolResult as an object
            .description("Samples having certain number of variants.")
            .property("histogram", string().description("number of samples having certain number of variants"))
            .property("highestBurdenSamples", string().description("sample names with maximum burden"))
            .property("secondHighestBurdenSamples", string().description("sample names with 2nd highest burden"))
            .required("histogram", "highestBurdenSamples", "secondHighestBurdenSamples")
            .toMap();
    }
}
