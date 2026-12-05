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
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolCallException;
import io.quarkiverse.mcp.server.ToolInputGuardrail;
import io.quarkiverse.mcp.server.ToolManager.ToolArgument;
import io.quarkiverse.mcp.server.ToolManager.ToolInfo;
import io.vertx.core.json.DecodeException;
import io.vertx.core.json.Json;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Singleton;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Repairs the shape of every {@code List<String>} tool argument and rejects anything that would change what the
 * call means, before the framework's type check (which only says "unable to convert value").
 * <p>
 * Applies to all tools ({@link GlobalGuardrail}); a parameter is covered because its type is {@code List<String>}.
 * The words in the messages come from the parameter's {@link StringListArg}.
 * <ul>
 *   <li>shape repairs: a JSON list sent as a string, a single string, a comma-separated string (pieces trimmed,
 *   empty pieces dropped)</li>
 *   <li>rejected: an empty list after repair, a number, boolean or object instead of a list, an unparseable or
 *   non-string stringified list, and a list element that is not a string or is blank</li>
 *   <li>absent or {@code null}: left to the framework (required: "Missing required argument"; optional: the tool
 *   receives {@code null})</li>
 * </ul>
 */
@GlobalGuardrail
@Singleton
public class StringListInputGuardrail implements ToolInputGuardrail {

    static final String PREFIX = "Invalid parameter: ";

    private final Map<Method, Map<String, StringListArg>> wordingByMethod = new ConcurrentHashMap<>();

    @Override
    public void apply(ToolInputContext ctx) {
        Map<String, Object> args = new LinkedHashMap<>(ctx.getArguments().getMap());
        boolean changed = false;
        for (ToolArgument arg : ctx.getTool().arguments()) {
            if (!JsonValues.isListOf(arg.type(), String.class)) {
                continue;
            }
            Object v = JsonValues.plain(args.get(arg.name()));
            if (v == null) {
                continue;
            }
            args.put(arg.name(), normalise(wording(ctx.getTool(), arg.name()), v));
            changed = true;
        }
        if (changed) {
            ctx.setArguments(new JsonObject(args));
        }
    }

    private static List<String> normalise(Wording w, Object v) {
        List<?> list;
        if (v instanceof String s) {
            String t = s.trim();
            if (t.startsWith("[")) { // a JSON list sent as a string
                Object decoded;
                try {
                    decoded = JsonValues.plain(Json.decodeValue(t));
                } catch (DecodeException e) {
                    throw new ToolCallException(w.typeMessage());
                }
                if (!(decoded instanceof List<?> l) || !l.stream().allMatch(x -> x instanceof String)) {
                    throw new ToolCallException(w.typeMessage());
                }
                list = l;
            } else { // a single value or comma-separated values
                list = Arrays.stream(t.split(",")).map(String::trim).filter(x -> !x.isEmpty()).toList();
            }
        } else if (v instanceof List<?> l) {
            list = l;
        } else {
            throw new ToolCallException(w.typeMessage() + got(v));
        }

        if (list.isEmpty()) {
            throw new ToolCallException(w.emptyMessage());
        }
        for (int i = 0; i < list.size(); i++) {
            Object e = list.get(i);
            if (!(e instanceof String s)) {
                throw new ToolCallException(w.elementMessage(i) + got(e));
            }
            if (s.isBlank()) {
                throw new ToolCallException(PREFIX + "'" + w.key() + "[" + i + "]' is blank.");
            }
        }
        return list.stream().map(String.class::cast).toList();
    }

    /** What was sent instead of a string, when it helps the model: a number, boolean or null. */
    private static String got(Object v) {
        if (v == null) {
            return " Got null.";
        }
        if (v instanceof Number) {
            return " Got the number " + v + ".";
        }
        if (v instanceof Boolean) {
            return " Got the boolean " + v + ".";
        }
        return "";
    }

    private Wording wording(ToolInfo tool, String key) {
        StringListArg a = tool.method()
            .map(m -> wordingByMethod.computeIfAbsent(m, StringListInputGuardrail::readWording).get(key))
            .orElse(null);
        return a == null ? new Wording(key, null, null, "") : new Wording(key, a.item(), a.example(), a.ifEmpty());
    }

    private static Map<String, StringListArg> readWording(Method method) {
        Map<String, StringListArg> byName = new LinkedHashMap<>();
        for (Parameter p : method.getParameters()) {
            StringListArg a = p.getAnnotation(StringListArg.class);
            if (a != null) {
                ToolArg toolArg = p.getAnnotation(ToolArg.class);
                boolean named = toolArg != null && !ToolArg.ELEMENT_NAME.equals(toolArg.name());
                byName.put(named ? toolArg.name() : p.getName(), a);
            }
        }
        return byName;
    }

    /** Message texts for one parameter; {@code item == null} gives a generic wording. */
    private record Wording(String key, String item, String example, String ifEmpty) {

        String typeMessage() {
            return item == null
                ? PREFIX + "'" + key + "' must be a list of strings."
                : PREFIX + "'" + key + "' must be a list of " + item + " strings, e.g. " + example + ".";
        }

        String emptyMessage() {
            String hint = !ifEmpty.isEmpty() ? ifEmpty
                : item == null ? "List at least one value."
                : "List at least one " + item + ", e.g. " + example + ".";
            return PREFIX + "'" + key + "' is empty. " + hint;
        }

        String elementMessage(int i) {
            String at = PREFIX + "'" + key + "[" + i + "]' must be a ";
            return item == null
                ? at + "string."
                : at + item + " string, e.g. " + Json.encode(new JsonArray(example).getString(0)) + ".";
        }
    }
}
