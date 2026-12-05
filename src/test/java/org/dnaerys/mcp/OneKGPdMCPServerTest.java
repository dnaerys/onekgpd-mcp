package org.dnaerys.mcp;

import io.quarkiverse.mcp.server.ToolCallException;
import io.quarkiverse.mcp.server.ToolResponse;
import io.quarkus.test.InjectMock;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.dnaerys.client.DnaerysClient;
import org.dnaerys.client.MetaClient;
import org.dnaerys.cluster.grpc.*;
import org.dnaerys.mcp.OneKGPdMCPServer.GenomicRegion;
import org.dnaerys.mcp.generator.VariantView;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit tests for OneKGPdMCPServer.
 * Tests delegation patterns, response wrapping, and parameter passthrough.
 *
 * The count/select tools were consolidated into single tools switched by a countOnly flag
 * (first parameter), returning a wrapper object keyed totalCount (+ optional list).
 *
 * @see org.dnaerys.mcp.OneKGPdMCPServer
 */
@DisplayName("OneKGPdMCPServer Unit Tests")
@QuarkusTest
class OneKGPdMCPServerTest {

    @Inject
    OneKGPdMCPServer server;

    @InjectMock
    DnaerysClient mockClient;

    @InjectMock
    MetaClient mockMetaClient;

    @BeforeEach
    void setUp() {
        // Reset mock state before each test
        reset(mockClient, mockMetaClient);
    }

    // ========================================
    // METADATA TOOLS TESTS
    // ========================================

    @Nested
    @DisplayName("Metadata Tools Tests")
    class MetadataToolsTests {

        @Test
        @DisplayName("MCP-001: getDatasetInfo returns properly wrapped DatasetInfo")
        void testGetDatasetInfoReturnsWrappedResult() {
            // Mock the client to return dataset info
            DnaerysClient.DatasetInfo datasetInfo = new DnaerysClient.DatasetInfo(
                138044723, 3202, 1598, 1604, "2026-10-10T01:00:00Z"
            );
            when(mockClient.getDatasetInfo()).thenReturn(datasetInfo);

            ToolResponse toolResponse = server.getDatasetInfo();
            DnaerysClient.DatasetInfo result = (DnaerysClient.DatasetInfo) toolResponse.structuredContent();

            assertThat(result).isNotNull();
            assertThat(result.variantsTotal()).isEqualTo(138044723);
            assertThat(result.samplesTotal()).isEqualTo(3202);
            assertThat(result.samplesMaleCount()).isEqualTo(1598);
            assertThat(result.samplesFemaleCount()).isEqualTo(1604);
            assertThat(result.datasetId()).isEqualTo("2026-10-10T01:00:00Z");
        }
    }

    // ========================================
    // VARIANT QUERY TOOLS TESTS (countOnly)
    // ========================================

    @Nested
    @DisplayName("findVariants countOnly Tests")
    class VariantCountToolsTests {

        @Test
        @DisplayName("findVariants countOnly=true returns Map with 'totalCount' key")
        @SuppressWarnings("unchecked")
        void testFindVariantsCountOnlyReturnsMap() {
            when(mockClient.countVariants(
                any(), anyBoolean(), anyBoolean(), any()
            )).thenReturn(5573);

            ToolResponse toolResponse = server.findVariants(
                true,  // countOnly
                List.of(new GenomicRegion("17", 43044295, 43170245, null, null)),
                true, true,  // selectHet, selectHom
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null  // skip, limit
            );
            Map<String, Object> result = (Map<String, Object>) toolResponse.structuredContent();

            assertThat(result).containsKey("totalCount");
            assertThat(result.get("totalCount")).isEqualTo(5573);
            assertThat(result).doesNotContainKey("variants");
        }

        @Test
        @DisplayName("findVariants passes selectHom=true, selectHet=false for homozygous only")
        void testFindVariantsHomozygousOnlyFlags() {
            when(mockClient.countVariants(
                any(), anyBoolean(), anyBoolean(), any()
            )).thenReturn(100);

            server.findVariants(
                true,  // countOnly
                List.of(new GenomicRegion("1", 1000, 2000, null, null)),
                false, true,  // selectHet=false, selectHom=true (homozygous only)
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null  // skip, limit
            );

            // Server passes (selectHom=true, selectHet=false) to the client
            verify(mockClient).countVariants(
                any(), eq(true), eq(false), any()
            );
        }

        @Test
        @DisplayName("findVariants passes selectHom=false, selectHet=true for heterozygous only")
        void testFindVariantsHeterozygousOnlyFlags() {
            when(mockClient.countVariants(
                any(), anyBoolean(), anyBoolean(), any()
            )).thenReturn(100);

            server.findVariants(
                true,  // countOnly
                List.of(new GenomicRegion("1", 1000, 2000, null, null)),
                true, false,  // selectHet=true, selectHom=false (heterozygous only)
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null  // skip, limit
            );

            // Server passes (selectHom=false, selectHet=true) to the client
            verify(mockClient).countVariants(
                any(), eq(false), eq(true), any()
            );
        }

        @Test
        @DisplayName("findVariants passes selectHom=true, selectHet=true for all variants")
        void testFindVariantsAllVariantsFlags() {
            when(mockClient.countVariants(
                any(), anyBoolean(), anyBoolean(), any()
            )).thenReturn(200);

            server.findVariants(
                true,  // countOnly
                List.of(new GenomicRegion("1", 1000, 2000, null, null)),
                true, true,  // selectHet=true, selectHom=true (all variants)
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null  // skip, limit
            );

            // Verify the client was called with hom=true, het=true
            verify(mockClient).countVariants(
                any(), eq(true), eq(true), any()
            );
        }

        @Test
        @DisplayName("findVariants throws ToolCallException for invalid chromosome")
        void testFindVariantsInvalidChromosome() {
            when(mockClient.countVariants(
                any(), anyBoolean(), anyBoolean(), any()
            )).thenThrow(new RuntimeException("Invalid Chromosome"));

            ToolCallException thrown = org.junit.jupiter.api.Assertions.assertThrows(
                ToolCallException.class,
                () -> server.findVariants(
                    true,  // countOnly
                    List.of(new GenomicRegion("99", 1000, 2000, null, null)),
                    true, true,  // selectHet, selectHom
                    null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                    null, null  // skip, limit
                )
            );

            assertThat(thrown.getMessage()).contains("Invalid Chromosome");
        }
    }

    // ========================================
    // VARIANT QUERY TOOLS TESTS (list mode)
    // ========================================

    @Nested
    @DisplayName("findVariants list Tests")
    class VariantSelectToolsTests {

        @Test
        @DisplayName("MCP-002: findVariants countOnly=false returns Map with 'variants' and 'totalCount'")
        @SuppressWarnings("unchecked")
        void testFindVariantsReturnsVariants() {
            Variant variant = Variant.newBuilder()
                .setChr(Chromosome.CHR17)
                .setStart(43044295)
                .setRef("A")
                .setAlt("G")
                .build();
            when(mockClient.countVariants(any(), anyBoolean(), anyBoolean(), any())).thenReturn(1);
            when(mockClient.selectVariants(
                any(), anyBoolean(), anyBoolean(), any(), any(), any()
            )).thenReturn(List.of(variant));

            ToolResponse toolResponse = server.findVariants(
                false,  // countOnly
                List.of(new GenomicRegion("17", 43044295, 43170245, null, null)),
                true, true,  // selectHet, selectHom
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null  // skip, limit
            );
            Map<String, Object> result = (Map<String, Object>) toolResponse.structuredContent();

            assertThat(result).containsKeys("variants", "totalCount");
            assertThat(result.get("totalCount")).isEqualTo(1);
            assertThat((List<VariantView>) result.get("variants")).isNotEmpty();
        }

        @Test
        @DisplayName("findVariants throws ToolCallException for invalid region")
        void testFindVariantsInvalidRegion() {
            when(mockClient.countVariants(any(), anyBoolean(), anyBoolean(), any())).thenReturn(1);
            when(mockClient.selectVariants(
                any(), anyBoolean(), anyBoolean(), any(), any(), any()
            )).thenThrow(new RuntimeException("Invalid 'start' or 'end'"));

            ToolCallException thrown = org.junit.jupiter.api.Assertions.assertThrows(
                ToolCallException.class,
                () -> server.findVariants(
                    false,  // countOnly
                    List.of(new GenomicRegion("1", 2000, 1000, null, null)),
                    true, true,  // selectHet, selectHom
                    null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                    null, null  // skip, limit
                )
            );

            assertThat(thrown.getMessage()).contains("Invalid 'start' or 'end'");
        }
    }

    // ========================================
    // SAMPLE TOOLS TESTS (findSamples)
    // ========================================

    @Nested
    @DisplayName("findSamples Tests")
    class SampleToolsTests {

        @Test
        @DisplayName("findSamples countOnly=true returns Map with 'totalCount' key")
        @SuppressWarnings("unchecked")
        void testFindSamplesCountOnlyReturnsMap() {
            when(mockClient.countSamples(
                any(), anyBoolean(), anyBoolean(), any()
            )).thenReturn(150);

            ToolResponse toolResponse = server.findSamples(
                true,  // countOnly
                List.of(new GenomicRegion("1", 1000, 2000, null, null)),
                true, true,  // selectHet, selectHom
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null  // skip, limit
            );
            Map<String, Object> result = (Map<String, Object>) toolResponse.structuredContent();

            assertThat(result).containsKey("totalCount");
            assertThat(result.get("totalCount")).isEqualTo(150);
            assertThat(result).doesNotContainKey("samples");
        }

        @Test
        @DisplayName("findSamples countOnly=false returns Map with 'samples' key")
        @SuppressWarnings("unchecked")
        void testFindSamplesReturnsSamples() {
            when(mockClient.selectSamples(
                any(), anyBoolean(), anyBoolean(), any()
            )).thenReturn(List.of("HG00403", "HG00405"));

            ToolResponse toolResponse = server.findSamples(
                false,  // countOnly
                List.of(new GenomicRegion("1", 1000, 2000, null, null)),
                true, true,  // selectHet, selectHom
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null  // skip, limit
            );
            Map<String, Object> result = (Map<String, Object>) toolResponse.structuredContent();

            assertThat(result).containsKeys("samples", "totalCount");
            assertThat((List<String>) result.get("samples")).contains("HG00403", "HG00405");
            assertThat(result.get("totalCount")).isEqualTo(2);
        }

        @Test
        @DisplayName("findSamples passes selectHom=true, selectHet=false for homozygous only")
        void testFindSamplesHomVariantsFlags() {
            when(mockClient.selectSamples(
                any(), anyBoolean(), anyBoolean(), any()
            )).thenReturn(List.of());

            server.findSamples(
                false,  // countOnly
                List.of(new GenomicRegion("1", 1000, 2000, null, null)),
                false, true,  // selectHet=false, selectHom=true (homozygous only)
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null  // skip, limit
            );

            // Server passes (selectHom=true, selectHet=false) to the client
            verify(mockClient).selectSamples(
                any(), eq(true), eq(false), any()
            );
        }

        @Test
        @DisplayName("findSamples passes selectHom=false, selectHet=true for heterozygous only")
        void testFindSamplesHetVariantsFlags() {
            when(mockClient.selectSamples(
                any(), anyBoolean(), anyBoolean(), any()
            )).thenReturn(List.of());

            server.findSamples(
                false,  // countOnly
                List.of(new GenomicRegion("1", 1000, 2000, null, null)),
                true, false,  // selectHet=true, selectHom=false (heterozygous only)
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null  // skip, limit
            );

            // Server passes (selectHom=false, selectHet=true) to the client
            verify(mockClient).selectSamples(
                any(), eq(false), eq(true), any()
            );
        }
    }

    // ========================================
    // PARAMETER PASSTHROUGH TESTS
    // ========================================

    @Nested
    @DisplayName("Parameter Passthrough Tests")
    class ParameterPassthroughTests {

        @Test
        @DisplayName("MCP-003: Parameters are passed through to client correctly")
        void testParameterPassthrough() {
            when(mockClient.countVariants(
                any(), anyBoolean(), anyBoolean(), any()
            )).thenReturn(100);

            // Call with specific parameters
            ToolResponse response = server.findVariants(
                true,                          // countOnly
                List.of(new GenomicRegion("17", 43044295, 43170245, "A", "G")),
                true,                   // selectHet
                true,                   // selectHom
                0.01f, 0.0001f,                // afLessThan, afGreaterThan
                0.02f, 0.0005f,                // gnomadExomeAfLT, gnomadExomeAfGT
                0.03f, 0.0002f,                // gnomadGenomeAfLT, gnomadGenomeAfGT
                "PATHOGENIC",                  // clinSignificance
                "HIGH",                        // vepImpact
                "TRANSCRIPT",                  // vepFeature
                "PROTEIN_CODING",              // vepBiotype
                "SNV",                         // vepVariantType
                "MISSENSE_VARIANT",            // vepConsequences
                "LIKELY_PATHOGENIC",            // alphaMissenseClass
                0.9f, 0.5f,                    // alphaMissenseScoreLT, alphaMissenseScoreGT
                true, false,                   // biallelicOnly, multiallelicOnly
                false, true,                   // excludeMales, excludeFemales
                10, 50,                        // minVariantLengthBp, maxVariantLengthBp
                null, null                     // skip, limit
            );

            // Verify the client was called
            verify(mockClient).countVariants(
                any(), anyBoolean(), anyBoolean(), any()
            );

            // Verify response is valid
            assertThat(response.structuredContent()).isNotNull();
        }

        @Test
        @DisplayName("MCP-004: Optional params null are passed correctly")
        void testNullOptionalParameters() {
            when(mockClient.countVariants(
                any(), anyBoolean(), anyBoolean(), any()
            )).thenReturn(100);

            // Call with all optional params as null (selectHet/selectHom are required)
            server.findVariants(
                true,  // countOnly
                List.of(new GenomicRegion("1", 1000, 2000, null, null)),
                true, true,  // selectHet, selectHom (required)
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null  // skip, limit
            );

            // Verify client was called (annotations object is constructed with all-null fields)
            verify(mockClient).countVariants(
                any(), eq(true), eq(true), any()
            );
        }

        @Test
        @DisplayName("Chromosome parameter is correctly mapped")
        void testChromosomeMapping() {
            when(mockClient.countVariants(
                any(), anyBoolean(), anyBoolean(), any()
            )).thenReturn(100);

            // Test chromosome X
            server.findVariants(
                true,  // countOnly
                List.of(new GenomicRegion("X", 1000, 2000, null, null)),
                true, true,  // selectHet, selectHom
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null  // skip, limit
            );

            verify(mockClient).countVariants(
                argThat(regions -> regions.size() == 1 && "X".equals(regions.get(0).chromosome())),
                eq(true), eq(true), any()
            );
        }
    }

    // ========================================
    // HOMOZYGOUS REFERENCE TOOLS TESTS
    // ========================================

    @Nested
    @DisplayName("findSamplesHomozygousReference Tests")
    class HomozygousReferenceToolsTests {

        @Test
        @DisplayName("findSamplesHomozygousReference countOnly=true returns Map with 'totalCount' key")
        @SuppressWarnings("unchecked")
        void testHomRefCountOnlyReturnsMap() {
            when(mockClient.countSamplesHomozygousReference(anyString(), anyInt()))
                .thenReturn(2500);

            ToolResponse toolResponse = server.findSamplesHomozygousReference(true, "1", 12345, null, null);
            Map<String, Object> result = (Map<String, Object>) toolResponse.structuredContent();

            assertThat(result).containsKey("totalCount");
            assertThat(result.get("totalCount")).isEqualTo(2500);
            assertThat(result).doesNotContainKey("samples");
        }

        @Test
        @DisplayName("findSamplesHomozygousReference countOnly=false returns Map with 'samples' key")
        @SuppressWarnings("unchecked")
        void testHomRefReturnsSamples() {
            when(mockClient.countSamplesHomozygousReference(anyString(), anyInt())).thenReturn(2);
            when(mockClient.selectSamplesHomozygousReference(anyString(), anyInt()))
                .thenReturn(List.of("HG00403", "HG00405"));

            ToolResponse toolResponse = server.findSamplesHomozygousReference(false, "1", 12345, null, null);
            Map<String, Object> result = (Map<String, Object>) toolResponse.structuredContent();

            assertThat(result).containsKeys("samples", "totalCount");
            assertThat((List<String>) result.get("samples")).contains("HG00403", "HG00405");
        }

        @Test
        @DisplayName("findSamplesHomozygousReference throws ToolCallException for invalid chromosome")
        void testHomRefInvalidChromosome() {
            when(mockClient.countSamplesHomozygousReference(anyString(), anyInt()))
                .thenThrow(new RuntimeException("Invalid Chromosome"));

            ToolCallException thrown = org.junit.jupiter.api.Assertions.assertThrows(
                ToolCallException.class,
                () -> server.findSamplesHomozygousReference(true, "99", 12345, null, null)
            );

            assertThat(thrown.getMessage()).contains("Invalid Chromosome");
        }

        @Test
        @DisplayName("findSamplesHomozygousReference throws ToolCallException for invalid position")
        void testHomRefInvalidPosition() {
            when(mockClient.countSamplesHomozygousReference(anyString(), anyInt()))
                .thenThrow(new RuntimeException("'position' must be >= 0"));

            ToolCallException thrown = org.junit.jupiter.api.Assertions.assertThrows(
                ToolCallException.class,
                () -> server.findSamplesHomozygousReference(true, "1", 0, null, null)
            );

            assertThat(thrown.getMessage()).contains("'position' must be >= 0");
        }
    }

    // ========================================
    // KINSHIP TOOL TESTS
    // ========================================

    @Nested
    @DisplayName("Kinship Tool Tests")
    class KinshipToolTests {

        @Test
        @DisplayName("getKinshipDegree returns relatedness degree in KinshipResult")
        void testGetKinshipDegreeReturnsDegree() {
            when(mockMetaClient.kinship(anyString(), anyString())).thenReturn("FIRST_DEGREE");

            ToolResponse toolResponse = server.getKinshipDegree("HG00403", "HG00405");
            OneKGPdMCPServer.KinshipResult result = (OneKGPdMCPServer.KinshipResult) toolResponse.structuredContent();

            assertThat(result.degree()).isEqualTo("FIRST_DEGREE");
            verifyNoInteractions(mockClient);
        }

        @Test
        @DisplayName("getKinshipDegree passes sample IDs correctly")
        void testGetKinshipDegreePassesSampleIds() {
            when(mockMetaClient.kinship(anyString(), anyString())).thenReturn("FIRST_DEGREE");

            server.getKinshipDegree("HG00403", "HG00405");

            verify(mockMetaClient).kinship(eq("HG00403"), eq("HG00405"));
        }

        @Test
        @DisplayName("getKinshipDegree throws exception for null sample")
        void testGetKinshipDegreeNullSample() {
            when(mockMetaClient.kinship(isNull(), anyString()))
                .thenThrow(new RuntimeException("Sample does not exist"));

            ToolCallException thrown = org.junit.jupiter.api.Assertions.assertThrows(
                ToolCallException.class,
                () -> server.getKinshipDegree(null, "HG00405")
            );

            assertThat(thrown.getMessage()).contains("does not exist");
        }

        @Test
        @DisplayName("getKinshipDegree throws exception for empty sample")
        void testGetKinshipDegreeEmptySample() {
            when(mockMetaClient.kinship(eq(""), anyString()))
                .thenThrow(new RuntimeException("Sample does not exist"));

            ToolCallException thrown = org.junit.jupiter.api.Assertions.assertThrows(
                ToolCallException.class,
                () -> server.getKinshipDegree("", "HG00405")
            );

            assertThat(thrown.getMessage()).contains("does not exist");
        }
    }

    // ========================================
    // ALPHA MISSENSE STAT TOOL TESTS
    // ========================================

    @Nested
    @DisplayName("AlphaMissense Stat Tool Tests")
    class AlphaMissenseAvgToolTests {

        @Test
        @DisplayName("ComputeAlphaMissenseAvg returns wrapped result")
        void testComputeAlphaMissenseAvgReturnsWrappedResult() {
            DnaerysClient.AlphaMissenseAvg stat = new DnaerysClient.AlphaMissenseAvg(0.65, 0.12, 100);
            when(mockClient.computeAlphaMissenseAvg(any())).thenReturn(stat);

            ToolResponse toolResponse = server.computeAlphaMissenseAvg(
                List.of(new GenomicRegion("17", 43044295, 43170245, null, null))
            );
            DnaerysClient.AlphaMissenseAvg result = (DnaerysClient.AlphaMissenseAvg) toolResponse.structuredContent();

            assertThat(result).isNotNull();
            assertThat(result.alphaMissenseMean()).isEqualTo(0.65);
            assertThat(result.alphaMissenseDeviation()).isEqualTo(0.12);
            assertThat(result.variantCount()).isEqualTo(100);
        }

        @Test
        @DisplayName("ComputeAlphaMissenseAvg throws ToolCallException on error")
        void testComputeAlphaMissenseAvgError() {
            when(mockClient.computeAlphaMissenseAvg(any()))
                .thenThrow(new RuntimeException("Connection failed"));

            ToolCallException thrown = org.junit.jupiter.api.Assertions.assertThrows(
                ToolCallException.class,
                () -> server.computeAlphaMissenseAvg(
                    List.of(new GenomicRegion("17", 43044295, 43170245, null, null))
                )
            );

            assertThat(thrown.getMessage()).contains("Connection failed");
        }

        @Test
        @DisplayName("ComputeAlphaMissenseAvg returns zeros for empty region")
        void testComputeAlphaMissenseAvgEmptyRegion() {
            DnaerysClient.AlphaMissenseAvg stat = new DnaerysClient.AlphaMissenseAvg(0d, 0d, 0);
            when(mockClient.computeAlphaMissenseAvg(any())).thenReturn(stat);

            ToolResponse toolResponse = server.computeAlphaMissenseAvg(
                List.of(new GenomicRegion("22", 50000000, 50001000, null, null))
            );
            DnaerysClient.AlphaMissenseAvg result = (DnaerysClient.AlphaMissenseAvg) toolResponse.structuredContent();

            assertThat(result.alphaMissenseMean()).isEqualTo(0d);
            assertThat(result.alphaMissenseDeviation()).isEqualTo(0d);
            assertThat(result.variantCount()).isEqualTo(0);
        }

        @Test
        @DisplayName("ComputeAlphaMissenseAvg passes regions to client")
        void testComputeAlphaMissenseAvgPassesRegions() {
            DnaerysClient.AlphaMissenseAvg stat = new DnaerysClient.AlphaMissenseAvg(0.5, 0.1, 50);
            when(mockClient.computeAlphaMissenseAvg(any())).thenReturn(stat);

            server.computeAlphaMissenseAvg(
                List.of(new GenomicRegion("17", 43044295, 43170245, null, null),
                        new GenomicRegion("7", 117287120, 117715971, null, null))
            );

            verify(mockClient).computeAlphaMissenseAvg(argThat(r ->
                r.size() == 2 &&
                "17".equals(r.get(0).chromosome()) &&
                "7".equals(r.get(1).chromosome())
            ));
        }
    }

    // ========================================
    // ERROR HANDLING TESTS
    // ========================================

    @Nested
    @DisplayName("Error Handling Tests")
    class ErrorHandlingTests {

        @Test
        @DisplayName("gRPC error throws ToolCallException for variant count")
        void testGrpcErrorThrowsExceptionForCount() {
            when(mockClient.countVariants(
                any(), anyBoolean(), anyBoolean(), any()
            )).thenThrow(new RuntimeException("Connection failed"));

            ToolCallException thrown = org.junit.jupiter.api.Assertions.assertThrows(
                ToolCallException.class,
                () -> server.findVariants(
                    true,  // countOnly
                    List.of(new GenomicRegion("1", 1000, 2000, null, null)),
                    true, true,  // selectHet, selectHom
                    null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                    null, null  // skip, limit
                )
            );

            assertThat(thrown.getMessage()).contains("Connection failed");
        }

        @Test
        @DisplayName("gRPC error throws ToolCallException for variant list")
        void testGrpcErrorThrowsExceptionForSelect() {
            when(mockClient.countVariants(any(), anyBoolean(), anyBoolean(), any())).thenReturn(1);
            when(mockClient.selectVariants(
                any(), anyBoolean(), anyBoolean(), any(), any(), any()
            )).thenThrow(new RuntimeException("Connection failed"));

            ToolCallException thrown = org.junit.jupiter.api.Assertions.assertThrows(
                ToolCallException.class,
                () -> server.findVariants(
                    false,  // countOnly
                    List.of(new GenomicRegion("1", 1000, 2000, null, null)),
                    true, true,  // selectHet, selectHom
                    null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                    null, null  // skip, limit
                )
            );

            assertThat(thrown.getMessage()).contains("Connection failed");
        }

        @Test
        @DisplayName("gRPC error throws ToolCallException for samples")
        void testGrpcErrorThrowsExceptionForSamples() {
            when(mockClient.selectSamples(
                any(), anyBoolean(), anyBoolean(), any()
            )).thenThrow(new RuntimeException("Connection failed"));

            ToolCallException thrown = org.junit.jupiter.api.Assertions.assertThrows(
                ToolCallException.class,
                () -> server.findSamples(
                    false,  // countOnly
                    List.of(new GenomicRegion("1", 1000, 2000, null, null)),
                    true, true,  // selectHet, selectHom
                    null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                    null, null  // skip, limit
                )
            );

            assertThat(thrown.getMessage()).contains("Connection failed");
        }
    }
}
