/*
 * Copyright © 2026 Dmitry Degrave
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.dnaerys.mcp.generator;

import io.quarkiverse.mcp.server.OutputSchemaGenerator;
import jakarta.enterprise.context.ApplicationScoped;

import java.lang.reflect.Type;
import java.util.Map;

import static org.dnaerys.mcp.generator.JsonSchema.array;
import static org.dnaerys.mcp.generator.JsonSchema.string;

/** Output schema of getSampleMetadata; item properties in the order of {@code SampleMeta}. */
@ApplicationScoped
public class SampleMetaSchemaGenerator implements OutputSchemaGenerator {

    @Override
    public Map<String, Object> generate(Type type) {
        JsonSchema sample = JsonSchema.object()
            .property("sampleId", string().description("Sample external ID"))
            .property("familyId", string().description("Family ID (present for trio members)"))
            .property("gender", string().description("Gender (male/female)"))
            .property("paternalId", string().description("Paternal sample ID (present for children in trios)"))
            .property("maternalId", string().description("Maternal sample ID (present for children in trios)"))
            .property("relationship", string().description("Family relationship (father/mother/child, present for trio members)"))
            .property("children", array(string()).description("IDs of this sample's children in the dataset"))
            .property("populationCode", string().description("Population short code (e.g. GBR, CHS)"))
            .property("superpopulationCode", string().description("Superpopulation short code (e.g. EUR, EAS)"))
            .property("population", string().description("Full population name"))
            .property("superpopulation", string().description("Full superpopulation name"))
            .property("phase3", string().description("Whether sample was in 1000 Genomes Phase 3 (TRUE/FALSE)"))
            .required("sampleId", "gender", "populationCode", "superpopulationCode", "population", "superpopulation", "phase3");

        return JsonSchema.object()
            .property("samples", array(sample))
            .required("samples")
            .toMap();
    }
}
