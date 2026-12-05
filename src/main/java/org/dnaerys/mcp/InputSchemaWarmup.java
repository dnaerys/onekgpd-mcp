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

import io.quarkiverse.mcp.server.ToolManager;
import io.quarkiverse.mcp.server.ToolManager.ToolInfo;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

/**
 * Generates every tool's input schema once at startup, on one thread.
 * <p>
 * The framework generates a schema lazily, on first use, and then caches it
 * ({@code quarkus.mcp.server.tools.cache-schemas}, default {@code true}). Generation is not thread-safe: the
 * shared victools generator keeps state in plain {@code HashMap}s (Jackson module {@code JsonPropertySorter}), so
 * two first uses on different threads can fail with a {@code ConcurrentModificationException}, returned to the
 * client as "Internal error". {@link RegionsInputGuardrail} reads the schema on every call, so two concurrent first
 * tool calls on a fresh server would hit this; so would two concurrent first {@code tools/list} requests.
 */
@ApplicationScoped
public class InputSchemaWarmup {

    void warm(@Observes StartupEvent event, ToolManager tools) {
        for (ToolInfo tool : tools) {
            tool.inputSchema();
        }
    }
}
