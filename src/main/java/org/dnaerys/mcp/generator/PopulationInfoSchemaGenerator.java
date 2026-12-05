package org.dnaerys.mcp.generator;

import io.quarkiverse.mcp.server.OutputSchemaGenerator;
import jakarta.enterprise.context.ApplicationScoped;

import java.lang.reflect.Type;
import java.util.Map;

import static org.dnaerys.mcp.generator.JsonSchema.array;
import static org.dnaerys.mcp.generator.JsonSchema.integer;
import static org.dnaerys.mcp.generator.JsonSchema.string;

/** Output schema of listPopulations; item properties in the order of {@code PopulationInfo}. */
@ApplicationScoped
public class PopulationInfoSchemaGenerator implements OutputSchemaGenerator {

    @Override
    public Map<String, Object> generate(Type type) {
        JsonSchema population = JsonSchema.object()
            .property("populationCode", string().description("Population short code (e.g. GBR, CHS)"))
            .property("population", string().description("Full population name"))
            .property("superpopulationCode", string().description("Superpopulation short code (e.g. EUR, EAS)"))
            .property("superpopulation", string().description("Full superpopulation name"))
            .property("sampleCount", integer().description("Total number of samples in this population"))
            .required("populationCode", "population", "superpopulationCode", "superpopulation", "sampleCount");

        return JsonSchema.object()
            .property("populations", array(population))
            .required("populations")
            .toMap();
    }
}
