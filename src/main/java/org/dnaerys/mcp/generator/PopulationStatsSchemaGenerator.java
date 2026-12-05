package org.dnaerys.mcp.generator;

import io.quarkiverse.mcp.server.OutputSchemaGenerator;
import jakarta.enterprise.context.ApplicationScoped;

import java.lang.reflect.Type;
import java.util.Map;

import static org.dnaerys.mcp.generator.JsonSchema.array;
import static org.dnaerys.mcp.generator.JsonSchema.integer;
import static org.dnaerys.mcp.generator.JsonSchema.string;

/** Output schema of getPopulationStats; item properties in the order of {@code PopulationStats}. */
@ApplicationScoped
public class PopulationStatsSchemaGenerator implements OutputSchemaGenerator {

    /** One {@code PopulationStats} object; shared with {@link SuperpopulationSummarySchemaGenerator}. */
    static JsonSchema populationStats() {
        return JsonSchema.object()
            .property("populationCode", string().description("Population short code"))
            .property("population", string().description("Full population name"))
            .property("superpopulationCode", string().description("Superpopulation short code"))
            .property("superpopulation", string().description("Full superpopulation name"))
            .property("sampleCount", integer().description("Total number of samples"))
            .property("maleCount", integer().description("Number of male samples"))
            .property("femaleCount", integer().description("Number of female samples"))
            .property("phase3Count", integer().description("Number of samples in Phase 3"))
            .property("trioCount", integer().description("Number of trio children (samples with both parents)"))
            .required("populationCode", "population", "superpopulationCode", "superpopulation",
                "sampleCount", "maleCount", "femaleCount", "phase3Count", "trioCount");
    }

    @Override
    public Map<String, Object> generate(Type type) {
        return JsonSchema.object()
            .property("populations", array(populationStats()))
            .required("populations")
            .toMap();
    }
}
