package org.dnaerys.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import io.quarkiverse.mcp.server.ToolManager;
import io.quarkiverse.mcp.server.ToolResponse;
import io.quarkiverse.mcp.server.test.McpAssured;
import io.quarkiverse.mcp.server.test.McpAssured.McpStreamableTestClient;
import io.quarkiverse.mcp.server.test.McpAssured.ToolsPage;
import io.quarkus.test.InjectMock;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import org.dnaerys.client.DnaerysClient;
import org.dnaerys.client.MetaClient;
import org.dnaerys.client.entity.PopulationInfo;
import org.dnaerys.client.entity.PopulationStats;
import org.dnaerys.client.entity.SampleMeta;
import org.dnaerys.client.entity.SuperpopulationInfo;
import org.dnaerys.client.entity.SuperpopulationSummary;
import org.dnaerys.cluster.grpc.Chromosome;
import org.dnaerys.cluster.grpc.Variant;
import org.dnaerys.mcp.generator.JsonSchema;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * tools/list is byte-stable across server restarts, and every output schema has a deliberate order.
 * <p>
 * The framework writes the map an output-schema generator returns into tools/list as is, in its iteration order.
 * A {@code Map.of} (or {@code HashMap}) there changes the bytes of tools/list between JVM starts, so:
 * <ul>
 *   <li>every map in every tool's schema object, input and output, is a {@link LinkedHashMap} and every list a
 *       {@link List}: iteration order is insertion order, independent of hashing and of JVM settings;</li>
 *   <li>schema keywords come in {@link JsonSchema#KEYWORD_ORDER};</li>
 *   <li>schema properties come in the key order of the tool's actual response (checked on the wire, with a mocked
 *       backend returning objects that carry every optional field).</li>
 * </ul>
 * Coverage follows from the tool definitions: a new tool with an output schema fails {@link #responseOrder} until
 * it has a call in {@link #CALLS}, and a new schema built without {@link JsonSchema} fails {@link #orderedContainers}.
 */
@QuarkusTest
@DisplayName("output schema stability (tools/list)")
class OutputSchemaStabilityTest {

    static final Map<String, Object> REGIONS = Map.of(
        "regions", List.of(Map.of("chromosome", "17", "start", 100, "end", 200)),
        "selectHet", true, "selectHom", true);

    /** One successful call per tool with an output schema; list tools with countOnly=false. */
    static final Map<String, Map<String, Object>> CALLS = new TreeMap<>(Map.ofEntries(
        Map.entry("getDatasetInfo", Map.of()),
        Map.entry("findVariants", with(REGIONS, "countOnly", false)),
        Map.entry("findVariantsInSamples", with(with(REGIONS, "countOnly", false), "samples", List.of("HG00096"))),
        Map.entry("findSamples", with(REGIONS, "countOnly", false)),
        Map.entry("findSamplesHomozygousReference", Map.of("countOnly", false, "chromosome", "17", "position", 150)),
        Map.entry("findSamplesByPopulation", Map.of("countOnly", false, "population", "GBR")),
        Map.entry("getKinshipDegree", Map.of("sample1", "NA12878", "sample2", "NA12891")),
        Map.entry("computeAlphaMissenseAvg", Map.of("regions", REGIONS.get("regions"))),
        Map.entry("computeVariantBurden", REGIONS),
        Map.entry("getSampleMetadata", Map.of("sampleIds", List.of("NA12891"))),
        Map.entry("listPopulations", Map.of()),
        Map.entry("listSuperpopulations", Map.of()),
        Map.entry("getPopulationStats", Map.of("populations", List.of("GBR"))),
        Map.entry("getSuperpopulationSummary", Map.of("superpopulations", List.of("EUR")))
    ));

    /** A variant with every optional field set, so the response carries every schema property. */
    static final Variant FULL_VARIANT = Variant.newBuilder()
        .setChr(Chromosome.CHR17).setStart(150).setEnd(150).setRef("C").setAlt("T")
        .setAf(0.25f).setAc(2).setAn(8).setHetSamples(2).setHomSamples(0)
        .setGnomADe(0.1f).setGnomADg(0.2f).setAmScore(0.9f).setAminoAcids("p.Arg1Cys,p.Arg2Cys")
        .build();

    static final PopulationStats GBR = new PopulationStats("GBR", "British", "EUR", "Europe", 91, 46, 45, 91, 0);

    @Inject
    ToolManager toolManager;

    @InjectMock
    DnaerysClient client;

    @InjectMock
    MetaClient meta;

    McpStreamableTestClient mcp;
    ToolsPage tools;

    static Map<String, Object> with(Map<String, Object> base, String key, Object value) {
        Map<String, Object> m = new LinkedHashMap<>(base);
        m.put(key, value);
        return m;
    }

    @BeforeEach
    void setUp() {
        mcp = McpAssured.newConnectedStreamableClient();
        AtomicReference<ToolsPage> page = new AtomicReference<>();
        mcp.when().toolsList(page::set).thenAssertResults();
        tools = page.get();
    }

    // --- goal 1 and 4: ordered containers only --------------------------------------------------------------------

    @Test
    @DisplayName("every map in every input and output schema is a LinkedHashMap, every collection a List")
    void orderedContainers() {
        int outputSchemas = 0;
        for (ToolManager.ToolInfo tool : toolManager) {
            assertOrderedContainers(tool.inputSchema(), tool.name() + "/inputSchema");
            if (tool.outputSchema() != null) {
                assertOrderedContainers(tool.outputSchema(), tool.name() + "/outputSchema");
                outputSchemas++;
            }
        }
        assertThat(outputSchemas).as("tools with an output schema").isEqualTo(14);
    }

    @Test
    @DisplayName("a schema written with Map.of is caught (the check above is not vacuous)")
    void mapOfIsCaught() {
        Map<String, Object> careless = new LinkedHashMap<>();
        careless.put("type", "object");
        careless.put("properties", Map.of("a", Map.of("type", "string"), "b", Map.of("type", "string")));
        try {
            assertOrderedContainers(careless, "careless");
        } catch (AssertionError expected) {
            assertThat(expected).hasMessageContaining("careless/properties");
            return;
        }
        fail("Map.of not detected");
    }

    /**
     * {@link LinkedHashMap} exactly, not merely an order-preserving map: Vert.x {@code JsonObject.copy()} keeps the
     * order of a {@code LinkedHashMap} only, and makes any other map a {@code HashMap}. A Jackson tree (the
     * framework's generated input schemas) is ordered by construction: {@code ObjectNode} keeps a LinkedHashMap.
     */
    static void assertOrderedContainers(Object node, String path) {
        if (node instanceof JsonNode) {
            return;
        }
        if (node instanceof JsonObject jo) {
            assertOrderedContainers(jo.getMap(), path);
        } else if (node instanceof JsonArray ja) {
            assertOrderedContainers(ja.getList(), path);
        } else if (node instanceof Map<?, ?> map) {
            if (!(map instanceof LinkedHashMap)) {
                throw new AssertionError(path + " is a " + map.getClass().getName()
                    + ": its iteration order is not fixed. Build output schemas with JsonSchema.");
            }
            map.forEach((k, v) -> assertOrderedContainers(v, path + "/" + k));
        } else if (node instanceof Collection<?> c) {
            if (!(c instanceof List)) {
                throw new AssertionError(path + " is a " + c.getClass().getName() + ", not a List");
            }
            int i = 0;
            for (Object v : c) {
                assertOrderedContainers(v, path + "[" + i++ + "]");
            }
        }
    }

    // --- goal 2: deliberate order, on the wire --------------------------------------------------------------------

    @Test
    @DisplayName("output schema keywords: type, description, properties, items, required, then others")
    void keywordOrder() {
        for (McpAssured.ToolInfo tool : tools.tools()) {
            if (tool.outputSchema() != null) {
                assertKeywordOrder(tool.outputSchema(), tool.name());
            }
        }
    }

    static void assertKeywordOrder(JsonObject schema, String path) {
        List<String> keys = List.copyOf(schema.fieldNames());
        List<String> expected = new ArrayList<>(JsonSchema.KEYWORD_ORDER.stream().filter(keys::contains).toList());
        keys.stream().filter(k -> !JsonSchema.KEYWORD_ORDER.contains(k)).forEach(expected::add);
        assertThat(keys).as("keyword order at %s", path).containsExactlyElementsOf(expected);
        JsonObject props = schema.getJsonObject("properties");
        if (props != null) {
            for (String name : props.fieldNames()) {
                assertKeywordOrder(props.getJsonObject(name), path + "/properties/" + name);
            }
        }
        if (schema.getValue("items") instanceof JsonObject items) {
            assertKeywordOrder(items, path + "/items");
        }
    }

    @Test
    @DisplayName("output schema properties are in the key order of the actual response")
    void responseOrder() {
        stubBackend();
        List<String> withSchema = tools.tools().stream()
            .filter(t -> t.outputSchema() != null).map(McpAssured.ToolInfo::name).sorted().toList();
        assertThat(CALLS.keySet()).as("a call for every tool with an output schema")
            .containsExactlyElementsOf(withSchema);

        for (String name : withSchema) {
            AtomicReference<ToolResponse> r = new AtomicReference<>();
            mcp.when().toolsCall(name, CALLS.get(name), r::set).thenAssertResults();
            assertThat(r.get().isError()).as("%s succeeds, got: %s", name, r.get().content()).isFalse();
            assertMatchesSchema(r.get().structuredContent(), tools.findByName(name).outputSchema(), name);
        }
    }

    /** Every object's keys are exactly its schema's properties, in the schema's order (fixtures are complete). */
    static void assertMatchesSchema(Object value, JsonObject schema, String path) {
        if (value instanceof JsonObject obj) {
            JsonObject props = schema.getJsonObject("properties");
            if (props == null) {
                return;
            }
            assertThat(List.copyOf(obj.fieldNames())).as("response keys at %s", path)
                .containsExactlyElementsOf(List.copyOf(props.fieldNames()));
            for (String key : obj.fieldNames()) {
                assertMatchesSchema(obj.getValue(key), props.getJsonObject(key), path + "/" + key);
            }
        } else if (value instanceof JsonArray arr && schema.getValue("items") instanceof JsonObject items) {
            assertThat(arr).as("non-empty array at %s", path).isNotEmpty();
            for (int i = 0; i < arr.size(); i++) {
                assertMatchesSchema(arr.getValue(i), items, path + "[" + i + "]");
            }
        }
    }

    private void stubBackend() {
        when(client.getDatasetInfo()).thenReturn(new DnaerysClient.DatasetInfo(10, 4, 2, 2, "test-dataset"));
        when(client.countVariants(anyList(), anyBoolean(), anyBoolean(), any())).thenReturn(1);
        when(client.selectVariants(anyList(), anyBoolean(), anyBoolean(), any(), any(), any()))
            .thenReturn(List.of(FULL_VARIANT));
        when(client.countVariantsInSamples(anyList(), anyList(), anyBoolean(), anyBoolean(), any())).thenReturn(1);
        when(client.selectVariantsInSamples(anyList(), anyList(), anyBoolean(), anyBoolean(), any(), any(), any()))
            .thenReturn(new TreeMap<>(Map.of("HG00096", List.of(FULL_VARIANT))));
        when(client.selectSamples(anyList(), anyBoolean(), anyBoolean(), any())).thenReturn(List.of("HG00096"));
        when(client.countSamplesHomozygousReference(anyString(), anyInt())).thenReturn(1);
        when(client.selectSamplesHomozygousReference(anyString(), anyInt())).thenReturn(List.of("HG00096"));
        when(client.computeAlphaMissenseAvg(anyList())).thenReturn(new DnaerysClient.AlphaMissenseAvg(0.5, 0.1, 3));
        when(client.computeVariantBurden(anyList(), any(), any(), any(), any()))
            .thenReturn(new DnaerysClient.VariantBurden("[]", "{}", "{}"));

        when(meta.countSamplesByPopulation(any(), any())).thenReturn(1);
        when(meta.selectSamplesByPopulation(any(), any(), any(), any())).thenReturn(List.of("HG00096"));
        when(meta.kinship(anyString(), anyString())).thenReturn("FIRST_DEGREE");
        when(meta.getSampleMeta(anyList())).thenReturn(List.of(new SampleMeta("NA12891", "1463", "male", "NA0001",
            "NA0002", "father", List.of("NA12878"), "CEU", "EUR", "Utah", "Europe", "TRUE")));
        when(meta.listPopulations()).thenReturn(List.of(new PopulationInfo("GBR", "British", "EUR", "Europe", 91)));
        when(meta.listSuperpopulations())
            .thenReturn(List.of(new SuperpopulationInfo("EUR", "Europe", 633, List.of("GBR"))));
        when(meta.getPopulationStats(anyList())).thenReturn(List.of(GBR));
        when(meta.getSuperpopulationSummary(anyList()))
            .thenReturn(List.of(new SuperpopulationSummary("EUR", "Europe", 633, 305, 328, 503, 107, List.of(GBR))));
    }
}
