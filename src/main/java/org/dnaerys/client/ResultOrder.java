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

package org.dnaerys.client;

import com.google.protobuf.ByteString;
import org.dnaerys.cluster.grpc.Variant;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;

/**
 * The order of every list whose order would otherwise depend on the backend.
 * <p>
 * Dnaerys is distributed: each node streams its replies independently into one response stream, so the order of
 * the stream is not guaranteed (the set of results is). Results are therefore collected first and then put in a
 * natural order here, so that an identical request always gives a byte-identical response.
 * <ul>
 *   <li>Variants: genomic order. Chromosome 1..22, X, Y (the {@code Chromosome} enum number), then start position,
 *       then REF, then ALT. Variants equal in all four are ordered by end position and then by their serialized
 *       bytes, so the order is total and never falls back to arrival order.</li>
 *   <li>Sample IDs: lexicographic (natural {@link String} order), e.g. HG00096 &lt; NA12878 &lt; NA19240.</li>
 * </ul>
 * Ordering never adds or removes items; {@link #genomic} only drops exact duplicates, which the stream can repeat.
 */
public final class ResultOrder {

    private ResultOrder() {}

    /** Chromosome (1..22, X, Y), position, REF, ALT; then end and serialized bytes as total-order tie-breakers. */
    public static final Comparator<Variant> GENOMIC = Comparator
        .comparingInt(Variant::getChrValue)
        .thenComparingInt(Variant::getStart)
        .thenComparing(Variant::getRef)
        .thenComparing(Variant::getAlt)
        .thenComparingInt(Variant::getEnd)
        .thenComparing(Variant::toByteString, ByteString.unsignedLexicographicalComparator());

    /** Sample IDs in lexicographic order. */
    public static final Comparator<String> SAMPLE_ID = Comparator.naturalOrder();

    /** The distinct variants, in genomic order. */
    public static List<Variant> genomic(Collection<Variant> variants) {
        return variants.stream().distinct().sorted(GENOMIC).toList();
    }

    /** The sample IDs in lexicographic order (no item added or removed). */
    public static List<String> sampleIds(Collection<String> samples) {
        return samples.stream().sorted(SAMPLE_ID).toList();
    }
}
