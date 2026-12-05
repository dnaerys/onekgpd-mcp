package org.dnaerys.mcp.generator;

import io.quarkiverse.mcp.server.OutputSchemaGenerator;
import jakarta.enterprise.context.ApplicationScoped;

import java.lang.reflect.Type;
import java.util.Map;

import static org.dnaerys.mcp.generator.JsonSchema.array;
import static org.dnaerys.mcp.generator.JsonSchema.integer;
import static org.dnaerys.mcp.generator.JsonSchema.string;

/** Output schema of getSuperpopulationSummary; item properties in the order of {@code SuperpopulationSummary}. */
@ApplicationScoped
public class SuperpopulationSummarySchemaGenerator implements OutputSchemaGenerator {

    @Override
    public Map<String, Object> generate(Type type) {
        JsonSchema summary = JsonSchema.object()
            .property("superpopulationCode", string().description("Superpopulation short code"))
            .property("superpopulation", string().description("Full superpopulation name"))
            .property("sampleCount", integer().description("Total number of samples in superpopulation"))
            .property("maleCount", integer().description("Number of male samples"))
            .property("femaleCount", integer().description("Number of female samples"))
            .property("phase3Count", integer().description("Number of Phase 3 samples"))
            .property("trioCount", integer().description("Number of trio children"))
            .property("populations", array(PopulationStatsSchemaGenerator.populationStats())
                .description("Per-population breakdown within this superpopulation"))
            .required("superpopulationCode", "superpopulation", "sampleCount", "maleCount",
                "femaleCount", "phase3Count", "trioCount", "populations");

        return JsonSchema.object()
            .property("superpopulations", array(summary))
            .required("superpopulations")
            .toMap();
    }
}
