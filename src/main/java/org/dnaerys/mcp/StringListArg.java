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

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The words {@link StringListInputGuardrail} uses in its messages for one {@code List<String>} tool parameter.
 * <p>
 * Which parameters are checked follows from their type alone; this annotation only supplies the wording, next to
 * the parameter it describes. Without it, a generic wording is used.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.PARAMETER)
public @interface StringListArg {

    /** What one element is, e.g. {@code "sample ID"}. */
    String item();

    /** Example list as JSON, e.g. {@code ["HG00096","NA12878"]}; its first element is the per-element example. */
    String example();

    /**
     * What to tell the model after {@code '<key>' is empty.}. Default:
     * {@code List at least one <item>, e.g. <example>.}
     */
    String ifEmpty() default "";
}
