package org.dnaerys.mcp;

import io.quarkiverse.mcp.server.ToolResponse;
import io.quarkiverse.mcp.server.test.McpAssured;
import io.quarkiverse.mcp.server.test.McpAssured.McpStreamableTestClient;
import io.quarkus.test.InjectMock;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import org.dnaerys.client.DnaerysClient;
import org.dnaerys.client.MetaClient;
import org.dnaerys.cluster.grpc.Chromosome;
import org.dnaerys.cluster.grpc.Variant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

/**
 * Response order on the wire (tools/call through MCP): fixed key order in the result wrappers ({@code totalCount}
 * first), the client's list order kept as is, and findVariantsInSamples in sample-ID order in both the structured
 * content and the text content. The list orders themselves are made in DnaerysClient ({@code DnaerysClientOrderTest}).
 */
@QuarkusTest
@DisplayName("response order on the wire")
class ResponseOrderMcpTest {

    static final Map<String, Object> R = Map.of(
        "regions", List.of(Map.of("chromosome", "17", "start", 100, "end", 200)),
        "selectHet", true, "selectHom", true);

    static final Variant V1 = variant(43_044_346, "C", "T");
    static final Variant V2 = variant(43_044_390, "T", "C");
    static final Variant V3 = variant(43_044_390, "T", "TG");

    @InjectMock
    DnaerysClient client;

    @InjectMock
    MetaClient meta;

    McpStreamableTestClient mcp;

    /** Text content of the last successful call. */
    String lastText;

    static Variant variant(int pos, String ref, String alt) {
        return Variant.newBuilder().setChr(Chromosome.CHR17).setStart(pos).setEnd(pos).setRef(ref).setAlt(alt)
            .setAn(6404).build();
    }

    @BeforeEach
    void setUp() {
        reset(client, meta);
        mcp = McpAssured.newConnectedStreamableClient();
    }

    private JsonObject structured(String tool, Map<String, Object> extra) {
        Map<String, Object> args = new LinkedHashMap<>(R);
        args.putAll(extra);
        AtomicReference<ToolResponse> response = new AtomicReference<>();
        mcp.when().toolsCall(tool, args, response::set).thenAssertResults();
        ToolResponse r = response.get();
        assertThat(r.isError()).as("success, got: %s", r.content()).isFalse();
        lastText = r.content().get(0).asText().text();
        return (JsonObject) r.structuredContent();
    }

    @Test
    @DisplayName("findVariants: {totalCount, variants}, variants in the order DnaerysClient returns them")
    void findVariants() {
        when(client.countVariants(anyList(), anyBoolean(), anyBoolean(), any())).thenReturn(3);
        when(client.selectVariants(anyList(), anyBoolean(), anyBoolean(), any(), any(), any()))
            .thenReturn(List.of(V1, V2, V3));

        JsonObject s = structured("findVariants", Map.of("countOnly", false));
        assertThat(List.copyOf(s.fieldNames())).containsExactly("totalCount", "variants");
        JsonArray vs = s.getJsonArray("variants");
        assertThat(vs.stream().map(o -> ((JsonObject) o).getInteger("pos") + ((JsonObject) o).getString("alt")))
            .containsExactly("43044346T", "43044390C", "43044390TG");
        assertThat(lastText).startsWith("[{\"chr\":\"17\",\"pos\":43044346,");
    }

    @Test
    @DisplayName("findVariantsInSamples: {totalCount, variantsBySample}, {sample, variants}, sample-ID order")
    void findVariantsInSamples() {
        SortedMap<String, List<Variant>> bySample = new TreeMap<>();
        bySample.put("NA12878", List.of(V2, V3));
        bySample.put("HG00096", List.of(V1));
        when(client.countVariantsInSamples(anyList(), anyList(), anyBoolean(), anyBoolean(), any())).thenReturn(3);
        when(client.selectVariantsInSamples(anyList(), anyList(), anyBoolean(), anyBoolean(), any(), any(), any()))
            .thenReturn(bySample);

        JsonObject s = structured("findVariantsInSamples",
            Map.of("countOnly", false, "samples", List.of("NA12878", "HG00096")));
        assertThat(List.copyOf(s.fieldNames())).containsExactly("totalCount", "variantsBySample");
        JsonArray groups = s.getJsonArray("variantsBySample");
        assertThat(groups.stream().map(g -> ((JsonObject) g).getString("sample")))
            .containsExactly("HG00096", "NA12878");
        for (Object g : groups) {
            assertThat(List.copyOf(((JsonObject) g).fieldNames())).containsExactly("sample", "variants");
        }
        assertThat(groups.getJsonObject(1).getJsonArray("variants").stream()
            .map(o -> ((JsonObject) o).getString("alt"))).containsExactly("C", "TG");

        // text content: the same order, as a {sample: [variants]} object
        assertThat(List.copyOf(new JsonObject(lastText).fieldNames())).containsExactly("HG00096", "NA12878");
    }

    @Test
    @DisplayName("findSamples / findSamplesHomozygousReference / findSamplesByPopulation: {totalCount, samples}")
    void sampleTools() {
        when(client.selectSamples(anyList(), anyBoolean(), anyBoolean(), any()))
            .thenReturn(List.of("HG00096", "NA12878"));
        assertThat(List.copyOf(structured("findSamples", Map.of("countOnly", false)).fieldNames()))
            .containsExactly("totalCount", "samples");

        when(client.countSamplesHomozygousReference(any(), anyInt())).thenReturn(2);
        when(client.selectSamplesHomozygousReference(any(), anyInt())).thenReturn(List.of("HG00096", "NA12878"));
        AtomicReference<ToolResponse> r = new AtomicReference<>();
        mcp.when().toolsCall("findSamplesHomozygousReference",
            Map.of("countOnly", false, "chromosome", "17", "position", 150), r::set).thenAssertResults();
        assertThat(List.copyOf(((JsonObject) r.get().structuredContent()).fieldNames()))
            .containsExactly("totalCount", "samples");

        when(meta.countSamplesByPopulation(any(), any())).thenReturn(2);
        when(meta.selectSamplesByPopulation(any(), any(), any(), any())).thenReturn(List.of("HG00096", "NA12878"));
        mcp.when().toolsCall("findSamplesByPopulation",
            Map.of("countOnly", false, "population", "GBR"), r::set).thenAssertResults();
        assertThat(List.copyOf(((JsonObject) r.get().structuredContent()).fieldNames()))
            .containsExactly("totalCount", "samples");
    }
}
