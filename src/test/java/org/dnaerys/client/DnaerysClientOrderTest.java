package org.dnaerys.client;

import org.dnaerys.cluster.grpc.*;
import org.dnaerys.mcp.OneKGPdMCPServer.GenomicRegion;
import org.dnaerys.mcp.OneKGPdMCPServer.SelectByAnnotations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Same request, same result: every list {@link DnaerysClient} returns is in a fixed order, whatever order the
 * Dnaerys nodes' replies arrive in.
 * <p>
 * Plain unit test with a mocked blocking stub, because WireMock gRPC can only stream a single message: here each
 * stream is several messages (one per "node"), shuffled differently on every call.
 */
@DisplayName("DnaerysClient: deterministic result order")
class DnaerysClientOrderTest {

    static final List<GenomicRegion> REGIONS = List.of(new GenomicRegion("17", 43_044_295, 43_125_364, null, null));
    static final SelectByAnnotations NONE = SelectByAnnotations.empty();

    DnaerysClient client;
    DnaerysServiceGrpc.DnaerysServiceBlockingStub stub;
    Random rnd;

    @BeforeEach
    void setUp() {
        client = new DnaerysClient();
        stub = mock(DnaerysServiceGrpc.DnaerysServiceBlockingStub.class);
        client.blockingStub = stub;
        rnd = new Random(7);
        when(stub.datasetInfo(any())).thenReturn(DatasetInfoResponse.newBuilder()
            .addCohorts(Cohort.newBuilder()
                .addAllFemaleSamplesNames(List.of("NA12878", "HG00405", "NA19240"))
                .addAllMaleSamplesNames(List.of("HG00096", "NA12891")))
            .build());
    }

    static Variant v(Chromosome chr, int start, String ref, String alt, float am) {
        return Variant.newBuilder().setChr(chr).setStart(start).setEnd(start).setRef(ref).setAlt(alt)
            .setAmScore(am).build();
    }

    static final List<Variant> SORTED = ResultOrderTest.EXPECTED;

    /** The variants split over 3 "nodes" (messages), messages and variants shuffled, with one duplicate. */
    Iterator<AllelesResponse> shuffledStream(List<Variant> variants) {
        List<Variant> all = new ArrayList<>(variants);
        all.add(variants.get(0)); // the stream can repeat an item
        Collections.shuffle(all, rnd);
        List<AllelesResponse> msgs = new ArrayList<>();
        int n = 3;
        for (int i = 0; i < n; i++) {
            int from = all.size() * i / n, to = all.size() * (i + 1) / n;
            msgs.add(AllelesResponse.newBuilder().addAllVariants(all.subList(from, to)).build());
        }
        Collections.shuffle(msgs, rnd);
        return msgs.iterator();
    }

    @Test
    @DisplayName("selectVariants: genomic order (chr 1..22, X, Y, position, REF, ALT) on every call")
    void selectVariantsGenomicOrder() {
        when(stub.selectVariantsInMultiRegions(any())).thenAnswer(inv -> shuffledStream(SORTED));
        for (int i = 0; i < 20; i++) {
            assertThat(client.selectVariants(REGIONS, true, true, NONE, 0, 50)).containsExactlyElementsOf(SORTED);
        }
    }

    @Test
    @DisplayName("selectVariantsInSamples: samples in sample-ID order, each sample's variants in genomic order")
    void selectVariantsInSamplesOrder() {
        Map<String, List<Variant>> bySample = Map.of(
            "NA12878", SORTED.subList(0, 7),
            "HG00096", SORTED.subList(4, 12),
            "NA19240", List.of());
        when(stub.selectVariantsInMultiRegionsInSamples(any())).thenAnswer(inv -> {
            AllelesInMultiRegionsInSamplesRequest r = inv.getArgument(0);
            return shuffledOrEmpty(bySample.get(r.getSamples(0)));
        });

        for (int i = 0; i < 10; i++) {
            SortedMap<String, List<Variant>> got = client.selectVariantsInSamples(
                REGIONS, List.of("NA19240", "NA12878", "HG00096"), true, true, NONE, 0, 50);
            assertThat(List.copyOf(got.keySet())).containsExactly("HG00096", "NA12878", "NA19240");
            assertThat(got.get("HG00096")).containsExactlyElementsOf(SORTED.subList(4, 12));
            assertThat(got.get("NA12878")).containsExactlyElementsOf(SORTED.subList(0, 7));
            assertThat(got.get("NA19240")).isEmpty();
        }
    }

    private Iterator<AllelesResponse> shuffledOrEmpty(List<Variant> variants) {
        return variants.isEmpty() ? Collections.emptyIterator() : shuffledStream(variants);
    }

    @Test
    @DisplayName("selectSamples / selectSamplesHomozygousReference: sample-ID order, nothing added or removed")
    void sampleListsInSampleIdOrder() {
        List<String> merged = List.of("NA19240", "HG00405", "NA12878", "HG00096");
        when(stub.selectSamplesInMultiRegions(any()))
            .thenReturn(SamplesResponse.newBuilder().addAllSamples(merged).build());
        when(stub.selectSamplesHomReference(any()))
            .thenReturn(SamplesResponse.newBuilder().addAllSamples(merged).build());

        List<String> expected = List.of("HG00096", "HG00405", "NA12878", "NA19240");
        assertThat(client.selectSamples(REGIONS, true, true, NONE)).containsExactlyElementsOf(expected);
        assertThat(client.selectSamplesHomozygousReference("17", 43_044_390)).containsExactlyElementsOf(expected);
    }

    @Test
    @DisplayName("computeAlphaMissenseAvg: bit-identical mean and deviation whatever the arrival order")
    void alphaMissenseSummationOrder() {
        Random scores = new Random(1);
        List<Variant> variants = new ArrayList<>();
        for (int i = 0; i < 300; i++) {
            variants.add(v(Chromosome.CHR17, 43_044_000 + i, "A", "G", scores.nextFloat() * (i % 7 == 0 ? 1e-3f : 1f)));
        }
        // precondition: computed in arrival order, the result does change with the order. Float scores sum exactly
        // in a double, so the mean is stable; the deviation (sum of squared differences) is where order shows.
        Set<DnaerysClient.AlphaMissenseAvg> arrivalOrder = new HashSet<>();
        for (int i = 0; i < 20; i++) {
            List<Variant> shuffled = new ArrayList<>(variants);
            Collections.shuffle(shuffled, rnd);
            arrivalOrder.add(client.alphaMissenseAvg(shuffled));
        }
        assertThat(arrivalOrder).as("precondition: summation order changes the result").hasSizeGreaterThan(1);

        when(stub.countVariantsInMultiRegions(any()))
            .thenReturn(CountAllelesResponse.newBuilder().setCount(variants.size()).build());
        when(stub.selectVariantsInMultiRegions(any())).thenAnswer(inv -> shuffledStream(variants));

        DnaerysClient.AlphaMissenseAvg expected = client.alphaMissenseAvg(ResultOrder.genomic(variants));
        Set<DnaerysClient.AlphaMissenseAvg> results = new HashSet<>();
        for (int i = 0; i < 10; i++) {
            results.add(client.computeAlphaMissenseAvg(REGIONS));
        }
        assertThat(results).containsExactly(expected);
        assertThat(expected.variantCount()).isEqualTo(300);
    }

    @Test
    @DisplayName("computeVariantBurden: highest/second-highest sample lists in sample-ID order")
    void burdenSampleListsInSampleIdOrder() {
        Map<String, Long> burden = Map.of("NA19240", 5L, "NA12878", 5L, "HG00096", 5L, "NA12891", 3L, "HG00405", 3L);
        when(stub.countVariantsInMultiRegionsInSamples(any())).thenAnswer(inv -> {
            CountAllelesInMultiRegionsInSamplesRequest r = inv.getArgument(0);
            return CountAllelesResponse.newBuilder().setCount(burden.get(r.getSamples(0))).build();
        });

        List<String> input = new ArrayList<>(burden.keySet());
        for (int i = 0; i < 10; i++) {
            Collections.shuffle(input, rnd);
            DnaerysClient.VariantBurden b = client.computeVariantBurden(REGIONS, input, true, true, NONE);
            assertThat(b.highestBurdenSamples())
                .isEqualTo("{\"variantCount\":\"5\",\"samples\":[\"HG00096\",\"NA12878\",\"NA19240\"]}");
            assertThat(b.secondHighestBurdenSamples())
                .isEqualTo("{\"variantCount\":\"3\",\"samples\":[\"HG00405\",\"NA12891\"]}");
        }
    }

    @Test
    @DisplayName("computeVariantBurden over the cohort: samples from the backend in any order, same result")
    void cohortBurdenIndependentOfSampleOrder() {
        List<String> carriers = new ArrayList<>(List.of("NA19240", "NA12878", "HG00096"));
        when(stub.selectSamplesInMultiRegions(any())).thenAnswer(inv -> {
            Collections.shuffle(carriers, rnd);
            return SamplesResponse.newBuilder().addAllSamples(carriers).build();
        });
        when(stub.countVariantsInMultiRegionsInSamples(any()))
            .thenReturn(CountAllelesResponse.newBuilder().setCount(2).build());

        Set<String> results = new HashSet<>();
        for (int i = 0; i < 10; i++) {
            DnaerysClient.VariantBurden b = client.computeVariantBurden(REGIONS, null, true, true, NONE);
            results.add(b.toString());
            assertThat(b.highestBurdenSamples())
                .isEqualTo("{\"variantCount\":\"2\",\"samples\":[\"HG00096\",\"NA12878\",\"NA19240\"]}");
        }
        assertThat(results).hasSize(1);
        assertThat(client.computeVariantBurden(REGIONS, null, true, true, NONE).histogram())
            .isEqualTo("[{\"variantCount\":\"0\",\"samples\":\"3199\"},{\"variantCount\":\"2\",\"samples\":\"3\"}]");
    }
}
