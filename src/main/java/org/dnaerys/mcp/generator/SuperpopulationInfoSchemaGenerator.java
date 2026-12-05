package org.dnaerys.mcp.generator;

import io.quarkiverse.mcp.server.OutputSchemaGenerator;
import jakarta.enterprise.context.ApplicationScoped;

import java.lang.reflect.Type;
import java.util.Map;

import static org.dnaerys.mcp.generator.JsonSchema.array;
import static org.dnaerys.mcp.generator.JsonSchema.integer;
import static org.dnaerys.mcp.generator.JsonSchema.string;

/** Output schema of listSuperpopulations; item properties in the order of {@code SuperpopulationInfo}. */
@ApplicationScoped
public class SuperpopulationInfoSchemaGenerator implements OutputSchemaGenerator {

    @Override
    public Map<String, Object> generate(Type type) {
        JsonSchema superpopulation = JsonSchema.object()
            .property("superpopulationCode", string().description("Superpopulation short code (e.g. EUR, EAS)"))
            .property("superpopulation", string().description("Full superpopulation name"))
            .property("sampleCount", integer().description("Total number of samples in this superpopulation"))
            .property("populations", array(string()).description("Population codes belonging to this superpopulation"))
            .required("superpopulationCode", "superpopulation", "sampleCount", "populations");

        return JsonSchema.object()
            .property("superpopulations", array(superpopulation))
            .required("superpopulations")
            .toMap();
    }
}
