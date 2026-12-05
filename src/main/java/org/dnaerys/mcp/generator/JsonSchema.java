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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Builder for the hand-written output schemas: the only way an {@code OutputSchemaGenerator} here builds its map.
 * <p>
 * The framework writes the map a generator returns into {@code tools/list} as is, in its iteration order. The
 * builder fixes that order, whatever order the setters are called in:
 * <ul>
 *   <li>schema keywords: {@code type}, {@code description}, {@code properties}, {@code items}, {@code required},
 *       {@code enum} ({@link #KEYWORD_ORDER});</li>
 *   <li>properties: in the order of the {@link #property} calls, which must be the key order of the tool's actual
 *       response.</li>
 * </ul>
 * Every map it returns is a {@link LinkedHashMap}, never {@code Map.of} (its iteration order changes between JVM
 * starts) nor a {@code HashMap}. {@code LinkedHashMap} also survives a Vert.x {@code JsonObject.copy()}, which keeps
 * the order only for that class. {@code OutputSchemaStabilityTest} checks every tool's schema for all of this.
 */
public final class JsonSchema {

    /** Order of the schema keywords in every generated schema object. */
    public static final List<String> KEYWORD_ORDER =
        List.of("type", "description", "properties", "items", "required", "enum");

    private final String type;
    private String description;
    private final Map<String, JsonSchema> properties = new LinkedHashMap<>();
    private JsonSchema items;
    private List<String> required;
    private List<String> enumValues;

    private JsonSchema(String type) {
        this.type = type;
    }

    public static JsonSchema object() {
        return new JsonSchema("object");
    }

    public static JsonSchema array(JsonSchema items) {
        JsonSchema s = new JsonSchema("array");
        s.items = items;
        return s;
    }

    public static JsonSchema string() {
        return new JsonSchema("string");
    }

    public static JsonSchema integer() {
        return new JsonSchema("integer");
    }

    public static JsonSchema number() {
        return new JsonSchema("number");
    }

    public JsonSchema description(String description) {
        this.description = description;
        return this;
    }

    /** Adds a property; properties keep the order of these calls. */
    public JsonSchema property(String name, JsonSchema schema) {
        if (!"object".equals(type)) {
            throw new IllegalStateException("property '" + name + "' on a schema of type " + type);
        }
        if (properties.putIfAbsent(name, schema) != null) {
            throw new IllegalStateException("duplicate property '" + name + "'");
        }
        return this;
    }

    public JsonSchema required(String... names) {
        return required(List.of(names));
    }

    public JsonSchema required(List<String> names) {
        this.required = List.copyOf(names);
        return this;
    }

    public JsonSchema enumValues(String... values) {
        this.enumValues = List.of(values);
        return this;
    }

    /** The schema as nested {@link LinkedHashMap}s, keywords in {@link #KEYWORD_ORDER}. */
    public Map<String, Object> toMap() {
        if (required != null) {
            for (String name : required) {
                if (!properties.containsKey(name)) {
                    throw new IllegalStateException("required '" + name + "' is not a property");
                }
            }
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", type);
        if (description != null) {
            m.put("description", description);
        }
        if (!properties.isEmpty()) {
            Map<String, Object> props = new LinkedHashMap<>();
            properties.forEach((name, schema) -> props.put(name, schema.toMap()));
            m.put("properties", props);
        }
        if (items != null) {
            m.put("items", items.toMap());
        }
        if (required != null) {
            m.put("required", new ArrayList<>(required));
        }
        if (enumValues != null) {
            m.put("enum", new ArrayList<>(enumValues));
        }
        return m;
    }
}
