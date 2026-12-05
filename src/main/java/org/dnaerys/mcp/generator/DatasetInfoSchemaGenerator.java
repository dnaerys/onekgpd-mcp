package org.dnaerys.mcp.generator;

import java.lang.reflect.Type;
import java.util.Map;
import io.quarkiverse.mcp.server.OutputSchemaGenerator;
import jakarta.enterprise.context.ApplicationScoped;

import static org.dnaerys.mcp.generator.JsonSchema.integer;
import static org.dnaerys.mcp.generator.JsonSchema.string;

/** Output schema of getDatasetInfo; properties in the order of {@code DnaerysClient.DatasetInfo}. */
@ApplicationScoped
public class DatasetInfoSchemaGenerator implements OutputSchemaGenerator {

    @Override
    public Map<String, Object> generate(Type type) {
        return JsonSchema.object() // CallToolResult as an object
            .description("VARIANT and SAMPLE COUNTS for 1000 Genomes Project")
            .property("variantsTotal", integer().description("Total number of variants in the dataset"))
            .property("samplesTotal", integer().description("Total number of samples in the dataset"))
            .property("samplesMaleCount", integer().description("Number of male samples"))
            .property("samplesFemaleCount", integer().description("Number of female samples"))
            .property("datasetId", string().description("Dataset identifier"))
            .required("variantsTotal", "samplesTotal", "samplesMaleCount", "samplesFemaleCount", "datasetId")
            .toMap();
    }
}
