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

import io.quarkiverse.mcp.server.GlobalGuardrail;
import io.quarkiverse.mcp.server.ToolCallException;
import io.quarkiverse.mcp.server.ToolInputGuardrail;
import io.quarkiverse.mcp.server.ToolManager.ToolArgument;
import io.vertx.core.json.DecodeException;
import io.vertx.core.json.Json;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Singleton;
import org.dnaerys.mcp.OneKGPdMCPServer.GenomicRegion;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Repairs the shape of, and structurally validates, every {@code List<GenomicRegion>} tool argument before the
 * framework type-checks and converts it.
 * <p>
 * Applies to all tools ({@link GlobalGuardrail}); a tool is covered because one of its parameters has that type.
 * The region fields are not listed here: required fields, allowed fields and their types are read from the tool's
 * advertised input schema, which is generated from {@link GenomicRegion} (coordinates only for
 * {@code computeAlphaMissenseAvg}, see {@link CoordinateRegionsSchema}). So validation always matches what the
 * model was shown.
 * <p>
 * Repairs: a JSON list sent as a string, a single object instead of a list. Rejects everything else that is
 * malformed with an indexed, model-readable message. Chromosome names, coordinate validity and all query logic stay
 * in {@code DnaerysClient}.
 * <p>
 * The arguments written back must hold plain {@code java.util.List}/{@code Map} values: a Vert.x
 * {@code JsonArray}/{@code JsonObject} nested in the map fails the framework's type check.
 */
@GlobalGuardrail
@Singleton
public class RegionsInputGuardrail implements ToolInputGuardrail {

    static final String PREFIX = "Invalid parameter: ";
    static final String EXAMPLE_REGION = "{\"chromosome\":\"17\",\"start\":43044295,\"end\":43125364}";

    @Override
    public void apply(ToolInputContext ctx) {
        for (ToolArgument arg : ctx.getTool().arguments()) {
            if (JsonValues.isListOf(arg.type(), GenomicRegion.class)) {
                JsonObject items = JsonValues.argumentSchema(ctx.getTool(), arg.name()).getJsonObject("items");
                normalise(ctx, arg.name(), new RegionFields(items));
            }
        }
    }

    /** The region object as advertised: field names in schema order, the required ones, and each field's type. */
    private record RegionFields(List<String> allowed, List<String> required, JsonObject properties) {
        RegionFields(JsonObject items) {
            this(List.copyOf(items.getJsonObject("properties").fieldNames()),
                items.getJsonArray("required").getList().stream().map(String::valueOf).toList(),
                items.getJsonObject("properties"));
        }

        boolean isString(String field) {
            return "string".equals(properties.getJsonObject(field).getString("type"));
        }
    }

    private static void normalise(ToolInputContext ctx, String key, RegionFields fields) {
        Map<String, Object> args = new LinkedHashMap<>(ctx.getArguments().getMap());
        String example = "e.g. " + key + ": [" + EXAMPLE_REGION + "]";

        Object raw = JsonValues.plain(args.get(key));
        if (raw == null) {
            // The region fields sent as top-level lists: the pre-'regions' call shape
            if (fields.allowed().stream().anyMatch(args::containsKey)) {
                throw new ToolCallException(PREFIX + "region fields are no longer separate lists. Pass '" + key +
                    "', a list with one object per region, " + example);
            }
            return; // the framework reports "Missing required argument: regions"
        }
        String notArray = PREFIX + "'" + key + "' must be a JSON array of region objects, " + example;
        if (raw instanceof String s) { // JSON sent as a string by some clients
            try {
                raw = JsonValues.plain(Json.decodeValue(s.trim()));
            } catch (DecodeException e) {
                throw new ToolCallException(notArray);
            }
        }
        if (raw instanceof Map<?, ?> single) { // one object instead of a list
            raw = List.of(single);
        }
        if (!(raw instanceof List<?> list)) {
            throw new ToolCallException(notArray);
        }
        if (list.isEmpty()) {
            throw new ToolCallException(PREFIX + "'" + key + "' must contain at least one region");
        }

        List<Object> normalised = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            String at = key + "[" + i + "]";
            if (!(list.get(i) instanceof Map<?, ?> region)) {
                throw new ToolCallException(PREFIX + at + " must be an object with " + andList(fields.required()));
            }
            for (Object k : region.keySet()) {
                if (!fields.allowed().contains(String.valueOf(k))) {
                    throw new ToolCallException(PREFIX + at + " has unknown field '" + k +
                        "'. Allowed fields: " + String.join(", ", fields.allowed()));
                }
            }
            for (String f : fields.required()) { // schema order: chromosome, start, end
                Object v = region.get(f);
                if (v == null) {
                    throw new ToolCallException(PREFIX + at + " is missing required field '" + f + "'");
                }
                if (v instanceof List<?> || v instanceof Map<?, ?>) {
                    throw new ToolCallException(PREFIX + at + "." + f + " must be a single value, " +
                        "not a list or object. Use one region object per interval");
                }
            }
            for (String f : fields.allowed()) { // the optional fields: the per-region allele filters
                Object v = region.get(f);
                if (!fields.required().contains(f) && fields.isString(f) && v != null && !(v instanceof String)) {
                    throw new ToolCallException(PREFIX + at + "." + f + " must be a single string. " +
                        "To query several alleles, use one region object per REF/ALT pair");
                }
            }
            normalised.add(region);
        }
        args.put(key, normalised);
        ctx.setArguments(new JsonObject(args));
    }

    /** "a, b and c". */
    private static String andList(List<String> items) {
        if (items.size() < 2) {
            return String.join("", items);
        }
        return String.join(", ", items.subList(0, items.size() - 1)) + " and " + items.getLast();
    }
}
