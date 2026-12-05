package org.dnaerys.mcp;

import com.github.tomakehurst.wiremock.WireMockServer;
import io.quarkiverse.mcp.server.ToolCallException;
import io.quarkiverse.mcp.server.ToolResponse;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.dnaerys.client.DnaerysClient;
import org.dnaerys.cluster.grpc.*;

import org.dnaerys.mcp.OneKGPdMCPServer.GenomicRegion;
import org.dnaerys.mcp.generator.VariantView;
import org.dnaerys.test.WireMockGrpcResource;
import org.dnaerys.test.WireMockGrpcResource.InjectWireMockGrpc;
import org.dnaerys.test.WireMockGrpcResource.InjectWireMockServer;
import org.dnaerys.testdata.TestBaselines;
import org.dnaerys.testdata.TestBaselines.BaselineResult;
import org.dnaerys.testdata.TestBaselines.ComparisonResult;
import org.junit.jupiter.api.*;
import org.wiremock.grpc.dsl.WireMockGrpcService;

import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

import static org.dnaerys.testdata.TestConstants.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.wiremock.grpc.dsl.WireMockGrpc.message;
import static org.wiremock.grpc.dsl.WireMockGrpc.method;

/**
 * Integration tests for OneKGPdMCPServer MCP tools.
 *
 * These tests require network connectivity to db.dnaerys.org.
 * Run with: ./mvnw verify -DskipITs=false -Dit.test=OneKGPdMCPServerIT
 *
 * Test cases cover:
 * - MCP-INT-001: Metadata tools (getSampleCounts)
 * - MCP-INT-002: Region query tools (variantsInRegion via client)
 * - INH-DN-001 to INH-DN-004: De novo trio queries
 * - INH-HD-001 to INH-HD-003: Heterozygous dominant trio queries
 * - INH-HR-001 to INH-HR-003: Homozygous recessive trio queries
 * - INH-KIN-001 to INH-KIN-004: Kinship calculation
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@QuarkusTest
@QuarkusTestResource(WireMockGrpcResource.class)
class OneKGPdMCPServerIT {

    private static final Logger LOGGER = Logger.getLogger(OneKGPdMCPServerIT.class.getName());

    // Expected sample counts
    private static final int EXPECTED_FEMALE_SAMPLES = 1599;
    private static final int EXPECTED_MALE_SAMPLES = 1603;

    @Inject
    OneKGPdMCPServer server;

    @InjectWireMockGrpc
    WireMockGrpcService dnaerysService;

    @InjectWireMockServer
    WireMockServer wireMockServer;

    @BeforeEach
    void setupStubs() {
        wireMockServer.resetAll();

        // 1. Stub for DatasetInfo (Metadata queries)
        // Note: SAMPLE_FEMALE=HG00405=KINSHIP_CHILD, SAMPLE_MALE=HG00403=KINSHIP_PARENT
        List<String> femaleSampleNames = generateSampleNames("F", EXPECTED_FEMALE_SAMPLES, SAMPLE_FEMALE);
        List<String> maleSampleNames = generateSampleNames("M", EXPECTED_MALE_SAMPLES, SAMPLE_MALE, SAMPLE_GENERAL, KINSHIP_UNRELATED1);

        Cohort cohort = Cohort.newBuilder()
                .setCohortName("1KGP")
                .setSamplesCount((int) EXPECTED_TOTAL_SAMPLES)
                .setFemaleCount(EXPECTED_FEMALE_SAMPLES)
                .setMaleCount(EXPECTED_MALE_SAMPLES)
                .addAllFemaleSamplesNames(femaleSampleNames)
                .addAllMaleSamplesNames(maleSampleNames)
                .build();

        dnaerysService.stubFor(method("DatasetInfo")
                .willReturn(message(DatasetInfoResponse.newBuilder()
                        .setSamplesTotal((int) EXPECTED_TOTAL_SAMPLES)
                        .setFemalesTotal(EXPECTED_FEMALE_SAMPLES)
                        .setMalesTotal(EXPECTED_MALE_SAMPLES)
                        .setVariantsTotal(85_000_000)
                        .addCohorts(cohort)
                        .build())));

        // 2. Stub for CountSamplesHomReference
        dnaerysService.stubFor(method("CountSamplesHomReference")
                .willReturn(message(CountSamplesResponse.newBuilder()
                        .setCount(2500)
                        .build())));

        // 2b. Stub for CountVariantsInMultiRegions (findVariants always computes the total count)
        dnaerysService.stubFor(method("CountVariantsInMultiRegions")
                .willReturn(message(CountAllelesResponse.newBuilder()
                        .setCount(2)
                        .build())));

        // 4. Stub for SelectVariantsInMultiRegions (streaming - for JSON structure test)
        dnaerysService.stubFor(method("SelectVariantsInMultiRegions")
                .willReturn(message(AllelesResponse.newBuilder()
                        .addVariants(Variant.newBuilder()
                                .setChr(Chromosome.CHR17)
                                .setStart(BRCA1_START + 100)
                                .setEnd(BRCA1_START + 100)
                                .setRef("A")
                                .setAlt("G")
                                .setAf(0.05f)
                                .setAc(320)
                                .setAn(6404)
                                .build())
                        .addVariants(Variant.newBuilder()
                                .setChr(Chromosome.CHR17)
                                .setStart(BRCA1_START + 200)
                                .setEnd(BRCA1_START + 200)
                                .setRef("C")
                                .setAlt("T")
                                .setAf(0.02f)
                                .setAc(128)
                                .setAn(6404)
                                .build())
                        .build())));
    }

    /**
     * Generate sample names including specific required samples.
     */
    private List<String> generateSampleNames(String prefix, int count, String... requiredSamples) {
        java.util.ArrayList<String> names = new java.util.ArrayList<>();
        // Add required samples first
        for (String sample : requiredSamples) {
            names.add(sample);
        }
        // Fill remaining with generated names
        for (int i = names.size(); i < count; i++) {
            names.add(prefix + String.format("%05d", i));
        }
        return names;
    }

    @AfterAll
    static void saveBaselines() {
        TestBaselines.saveBaselines();
    }

    // ========================================
    // Test 1: Metadata Tools (MCP-INT-001)
    // ========================================

    @Test
    @Order(1)
    @DisplayName("MCP-INT-001: Metadata tools - getDatasetInfo")
    void testMetadataTools() {
        // Test getDatasetInfo tool
        ToolResponse toolResponse = server.getDatasetInfo();
        DnaerysClient.DatasetInfo info = (DnaerysClient.DatasetInfo) toolResponse.structuredContent();
        assertNotNull(info, "getDatasetInfo should return non-null result");

        // Validate total samples
        assertEquals(EXPECTED_TOTAL_SAMPLES, info.samplesTotal(),
                "Total samples should be " + EXPECTED_TOTAL_SAMPLES);

        // Validate female/male counts
        assertTrue(info.samplesFemaleCount() > 0, "Female samples should be > 0");
        assertTrue(info.samplesMaleCount() > 0, "Male samples should be > 0");
        assertEquals(info.samplesTotal(), info.samplesFemaleCount() + info.samplesMaleCount(),
                "Female + Male should equal total");

        // Validate variants total
        assertTrue(info.variantsTotal() > 80_000_000, "Variants total should be > 80M");

        // Baseline comparison (informational when running with WireMock mocks)
        ComparisonResult result = TestBaselines.compare("mcp.sample.counts", info.samplesTotal());
        LOGGER.info("Baseline result for mcp.sample.counts: " + result.message());

        LOGGER.info("Metadata tools test completed:");
        LOGGER.info("  Total samples: " + info.samplesTotal());
        LOGGER.info("  Female: " + info.samplesFemaleCount());
        LOGGER.info("  Male: " + info.samplesMaleCount());
        LOGGER.info("  Total variants: " + info.variantsTotal());
    }

    // ========================================
    // Test 2: Variant Query Tools (MCP-INT-002)
    // ========================================

    @SuppressWarnings("unchecked")
    @Test
    @Order(2)
    @DisplayName("MCP-INT-002: Variant query tools")
    void testVariantQueryTools() {
        // Methods getSampleIds, getFemaleSamplesIds, getMaleSamplesIds are removed from implementation.
        // TBD: update this test to verify variant retrieval
    }

    // ========================================
    // Test 3: Homozygous Reference (HOM-REF-001 to HOM-REF-003)
    // ========================================

    @SuppressWarnings("unchecked")
    @Test
    @Order(3)
    @DisplayName("HOM-REF-001 to HOM-REF-003: Homozygous reference queries")
    void testHomozygousReference() {
        // HOM-REF-001: Count samples homozygous reference at a position
        // Use a known variant position in BRCA1 region for better test reliability
        int testPosition = 43044346; // Known variant position from BRCA1
        try {
            ToolResponse countResponse = server.findSamplesHomozygousReference(
                    true,         // countOnly
                    CHR_BRCA1,    // chromosome
                    testPosition, // position
                    null, null    // skip, limit
            );
            Map<String, Object> countResult = (Map<String, Object>) countResponse.structuredContent();

            assertNotNull(countResult, "Count result should not be null");
            assertTrue(countResult.containsKey("totalCount"), "Result should contain 'totalCount' key");
            int count = (Integer) countResult.get("totalCount");
            // Count can be -1 if no variants exist at this position
            assertTrue(count >= -1, "Count should be >= -1");

            LOGGER.info("Homozygous reference tests completed:");
            LOGGER.info("  Count at BRCA1 position " + testPosition + ": " + count);
        } catch (Exception e) {
            // If the server doesn't support this method yet, skip with warning
            if (e.getMessage() != null && e.getMessage().contains("unreachable")) {
                LOGGER.warning("Homozygous reference test skipped - backend method may not be available: " + e.getMessage());
                // Don't fail the test if backend is unavailable for this specific feature
                org.junit.jupiter.api.Assumptions.assumeTrue(false,
                    "Homozygous reference backend method not available");
            } else {
                throw e;
            }
        }
    }

    // ========================================
    // Test 4: Kinship Calculation (INH-KIN-001 to INH-KIN-004)
    // ========================================

    @Test
    @Order(4)
    @DisplayName("INH-KIN-001 to INH-KIN-004: Kinship degree calculation")
    void testKinship() {
        // Kinship is resolved from the documented pedigree in DuckDB (no gRPC call).
        // INH-KIN-001: Known related pair (parent-child), both argument orders
        assertEquals("FIRST_DEGREE", kinship(KINSHIP_PARENT, KINSHIP_CHILD));   // HG00403 / HG00405
        assertEquals("FIRST_DEGREE", kinship(KINSHIP_CHILD, KINSHIP_PARENT));

        // INH-KIN-002: Known unrelated pairs
        assertEquals("UNRELATED", kinship(KINSHIP_UNRELATED1, KINSHIP_UNRELATED2)); // HG00096 / HG00097
        assertEquals("UNRELATED", kinship("HG00406", SAMPLE_MALE));                  // different families

        // INH-KIN-003: Same sample is rejected
        ToolCallException self = assertThrows(ToolCallException.class,
                () -> server.getKinshipDegree(SAMPLE_FEMALE, SAMPLE_FEMALE));
        assertTrue(self.getMessage().contains("must be different"));

        // INH-KIN-004: Parent pair (spouses) - no documented relationship
        assertEquals("UNRELATED", kinship(SAMPLE_MALE, SAMPLE_GENERAL));            // HG00403 / HG00404

        // second and third degree
        assertEquals("SECOND_DEGREE", kinship("HG00656", "HG00703"));
        assertEquals("THIRD_DEGREE", kinship("NA18914", "NA19240"));

        // no KinshipDuo stub is registered: any gRPC kinship call would fail this test
    }

    private String kinship(String s1, String s2) {
        ToolResponse response = server.getKinshipDegree(s1, s2);
        OneKGPdMCPServer.KinshipResult result = (OneKGPdMCPServer.KinshipResult) response.structuredContent();
        assertNotNull(result, "Kinship result should not be null");
        LOGGER.info("Kinship " + s1 + "/" + s2 + ": " + result.degree());
        return result.degree();
    }

    // ========================================
    // Test 5: Validate JSON Response Structure
    // ========================================

    @SuppressWarnings("unchecked")
    @Test
    @Order(5)
    @DisplayName("Validate JSON response structure from variant tools")
    void testJsonResponseStructure() {
        // Get some variants to validate structure using findVariants
        ToolResponse toolResponse = server.findVariants(
                false,  // countOnly
                List.of(new GenomicRegion(CHR_BRCA1, BRCA1_START, BRCA1_END, null, null)),
                true, true,  // selectHet, selectHom
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                0, 5  // skip, limit
        );
        Map<String, Object> result = (Map<String, Object>) toolResponse.structuredContent();

        assertNotNull(result, "Result should not be null");
        List<VariantView> variants = (List<VariantView>) result.get("variants");

        if (!variants.isEmpty()) {
            VariantView firstVariant = variants.get(0);

            // Validate required fields are present (non-null)
            assertTrue(firstVariant.chrIdx() >= 0, "Chromosome index should be >= 0");
            assertTrue(firstVariant.pos() > 0, "Position should be > 0");
            assertNotNull(firstVariant.ref(), "Reference allele should not be null");
            assertNotNull(firstVariant.alt(), "Alternative allele should not be null");

            // AF should be between 0 and 1
            assertTrue(firstVariant.AF() >= 0.0f && firstVariant.AF() <= 1.0f,
                    "AF should be between 0 and 1");

            // AC and AN should be >= 0
            assertTrue(firstVariant.AC() >= 0, "AC should be >= 0");
            assertTrue(firstVariant.AN() >= 0, "AN should be >= 0");

            LOGGER.info("JSON structure validation passed:");
            LOGGER.info("  First variant: chr=" + firstVariant.chrIdx() +
                    ", pos=" + firstVariant.pos() +
                    ", ref=" + firstVariant.ref() +
                    ", alt=" + firstVariant.alt() +
                    ", AF=" + firstVariant.AF());
        } else {
            LOGGER.info("No variants returned for structure validation (empty result is valid)");
        }
    }
}
