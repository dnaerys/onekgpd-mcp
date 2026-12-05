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

package org.dnaerys.mcp;

import io.quarkiverse.mcp.server.GlobalInputSchemaGenerator;
import io.quarkiverse.mcp.server.InputSchemaGenerator;
import io.quarkiverse.mcp.server.ToolManager.ToolInfo;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

/**
 * Input schema for a tool whose regions are coordinates only ({@code computeAlphaMissenseAvg}).
 * <p>
 * Starts from the framework's schema, generated from {@link OneKGPdMCPServer.GenomicRegion}, and keeps only the
 * required fields of each region object (chromosome, start, end). The optional allele filters are dropped, so the
 * tool does not advertise fields it would ignore. Field names, descriptions and order still come from the one
 * record, and {@link RegionsInputGuardrail} validates against this schema, so it rejects alleles on this tool.
 */
@ApplicationScoped
public class CoordinateRegionsSchema implements InputSchemaGenerator<JsonObject> {

    @Inject
    GlobalInputSchemaGenerator defaultGenerator;

    @Override
    public JsonObject generate(ToolInfo tool) {
        JsonObject schema = JsonValues.asJsonObject(defaultGenerator.generate(tool).value());
        JsonObject properties = schema.getJsonObject("properties");
        for (String name : properties.fieldNames()) {
            JsonObject items = properties.getJsonObject(name).getJsonObject("items");
            JsonArray required = items == null ? null : items.getJsonArray("required");
            if (required != null) {
                items.getJsonObject("properties").fieldNames().removeIf(f -> !required.contains(f));
            }
        }
        return schema;
    }
}
