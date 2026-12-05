package org.dnaerys.client;

import org.dnaerys.cluster.grpc.Chromosome;
import org.dnaerys.cluster.grpc.Variant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The natural orders of {@link ResultOrder}: variants in genomic order (chromosome 1..22, X, Y, then position,
 * REF, ALT), sample IDs in lexicographic order.
 */
@DisplayName("ResultOrder: genomic and sample-ID order")
class ResultOrderTest {

    static Variant v(Chromosome chr, int start, String ref, String alt) {
        return Variant.newBuilder().setChr(chr).setStart(start).setEnd(start + ref.length() - 1)
            .setRef(ref).setAlt(alt).build();
    }

    /** Every rule of the genomic order, already in the expected order. */
    static final List<Variant> EXPECTED = List.of(
        v(Chromosome.CHR1, 5_000, "A", "G"),
        v(Chromosome.CHR2, 10, "A", "G"),          // chromosome before position: chr2 pos 10 after chr1 pos 5000
        v(Chromosome.CHR2, 11, "A", "C"),
        v(Chromosome.CHR10, 1, "A", "C"),          // numeric chromosome order, not "10" < "2"
        v(Chromosome.CHR17, 43_044_346, "C", "T"),
        v(Chromosome.CHR17, 43_044_351, "C", "T"),
        v(Chromosome.CHR17, 43_044_390, "T", "C"),  // same position: REF, then ALT
        v(Chromosome.CHR17, 43_044_390, "T", "TG"),
        v(Chromosome.CHR17, 43_044_390, "TA", "T"),
        v(Chromosome.CHR22, 1, "G", "A"),
        v(Chromosome.CHRX, 1, "G", "A"),           // X after 22
        v(Chromosome.CHRY, 1, "G", "A"));          // Y after X

    @Test
    @DisplayName("variants: chromosome 1..22, X, Y, then position, REF, ALT, from any arrival order")
    void genomicOrder() {
        Random rnd = new Random(42);
        for (int i = 0; i < 50; i++) {
            List<Variant> shuffled = new ArrayList<>(EXPECTED);
            Collections.shuffle(shuffled, rnd);
            assertThat(ResultOrder.genomic(shuffled)).containsExactlyElementsOf(EXPECTED);
        }
    }

    @Test
    @DisplayName("variants equal in chromosome/position/REF/ALT still get one fixed order")
    void totalOrderOnTies() {
        Variant a = v(Chromosome.CHR17, 100, "A", "G").toBuilder().setAf(0.1f).build();
        Variant b = v(Chromosome.CHR17, 100, "A", "G").toBuilder().setAf(0.2f).build();
        List<Variant> ab = ResultOrder.genomic(List.of(a, b));
        List<Variant> ba = ResultOrder.genomic(List.of(b, a));
        assertThat(ab).hasSize(2).isEqualTo(ba);
        assertThat(ResultOrder.GENOMIC.compare(a, b)).isNotZero();
    }

    @Test
    @DisplayName("variants: exact duplicates from the stream are dropped, nothing else")
    void genomicDropsOnlyExactDuplicates() {
        List<Variant> withDupes = new ArrayList<>(EXPECTED);
        withDupes.addAll(EXPECTED.subList(0, 3));
        Collections.reverse(withDupes);
        assertThat(ResultOrder.genomic(withDupes)).containsExactlyElementsOf(EXPECTED);
    }

    @Test
    @DisplayName("sample IDs: lexicographic order, no item added or removed")
    void sampleIdOrder() {
        List<String> in = List.of("NA19240", "HG00096", "NA12878", "HG03929", "HG00096");
        assertThat(ResultOrder.sampleIds(in))
            .containsExactly("HG00096", "HG00096", "HG03929", "NA12878", "NA19240");
    }
}
