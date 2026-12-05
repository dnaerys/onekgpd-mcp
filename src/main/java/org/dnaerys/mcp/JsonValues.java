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

import io.quarkiverse.mcp.server.ToolManager.ToolInfo;
import io.vertx.core.json.Json;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Helpers shared by the input guardrails and the coordinate-regions schema. */
final class JsonValues {

    private JsonValues() {}

    /**
     * Recursively unwraps Vert.x {@link JsonObject}/{@link JsonArray} into plain {@code Map}/{@code List}.
     * Arguments handed back to the framework via {@code setArguments} must hold plain collections:
     * a nested {@code JsonArray} fails the framework's parameter type check.
     */
    static Object plain(Object v) {
        if (v instanceof JsonObject o) {
            v = o.getMap();
        } else if (v instanceof JsonArray a) {
            v = a.getList();
        }
        if (v instanceof Map<?, ?> m) {
            Map<String, Object> out = new LinkedHashMap<>();
            m.forEach((k, val) -> out.put(String.valueOf(k), plain(val)));
            return out;
        }
        if (v instanceof List<?> l) {
            List<Object> out = new ArrayList<>(l.size());
            l.forEach(x -> out.add(plain(x)));
            return out;
        }
        return v;
    }

    /** A detached copy of a generated schema as nested {@link JsonObject}/{@link JsonArray} (it may hold Maps). */
    static JsonObject asJsonObject(Object schema) {
        return new JsonObject(schema instanceof JsonObject o ? o.encode() : Json.encode(schema));
    }

    /** The advertised input schema of one tool argument: {@code inputSchema.properties.<name>}, or {@code null}. */
    static JsonObject argumentSchema(ToolInfo tool, String name) {
        JsonObject properties = asJsonObject(tool.inputSchema()).getJsonObject("properties");
        return properties == null ? null : properties.getJsonObject(name);
    }

    /** Whether {@code type} is {@code List<element>}. */
    static boolean isListOf(Type type, Class<?> element) {
        return type instanceof ParameterizedType p
            && p.getRawType() == List.class
            && p.getActualTypeArguments()[0] == element;
    }
}
