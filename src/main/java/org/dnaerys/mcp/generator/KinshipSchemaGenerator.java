package org.dnaerys.mcp.generator;

import io.quarkiverse.mcp.server.OutputSchemaGenerator;
import jakarta.enterprise.context.ApplicationScoped;
import java.lang.reflect.Type;
import java.util.Map;

import static org.dnaerys.mcp.generator.JsonSchema.string;

/** Output schema of getKinshipDegree ({@code OneKGPdMCPServer.KinshipResult}). */
@ApplicationScoped
public class KinshipSchemaGenerator implements OutputSchemaGenerator {

    @Override
    public Map<String, Object> generate(Type type) {
        return JsonSchema.object()
            .property("degree", string()
                .description("The categorical degree of relatedness according to the documented pedigree")
                .enumValues(
                    "FIRST_DEGREE",
                    "SECOND_DEGREE",
                    "THIRD_DEGREE",
                    "UNRELATED"
                ))
            .required("degree")
            .toMap();
    }
}
