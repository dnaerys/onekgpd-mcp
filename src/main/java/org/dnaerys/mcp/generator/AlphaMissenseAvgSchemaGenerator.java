package org.dnaerys.mcp.generator;

import java.lang.reflect.Type;
import java.util.Map;
import io.quarkiverse.mcp.server.OutputSchemaGenerator;
import jakarta.enterprise.context.ApplicationScoped;

import static org.dnaerys.mcp.generator.JsonSchema.integer;
import static org.dnaerys.mcp.generator.JsonSchema.number;

/** Output schema of computeAlphaMissenseAvg; properties in the order of {@code DnaerysClient.AlphaMissenseAvg}. */
@ApplicationScoped
public class AlphaMissenseAvgSchemaGenerator implements OutputSchemaGenerator {

    @Override
    public Map<String, Object> generate(Type type) {
        return JsonSchema.object() // CallToolResult as an object
            .description("AlphaMissense Mean and Deviation")
            .property("alphaMissenseMean", number().description("AlphaMissense Score Mean value"))
            .property("alphaMissenseDeviation", number().description("AlphaMissense Score Population Standard Deviation"))
            .property("variantCount", integer().description("Number of variants"))
            .required("alphaMissenseMean", "alphaMissenseDeviation", "variantCount")
            .toMap();
    }
}
