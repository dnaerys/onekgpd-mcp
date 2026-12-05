package org.dnaerys.mcp;

import io.quarkiverse.mcp.server.test.McpAssured;
import io.quarkiverse.mcp.server.test.McpAssured.McpStreamableTestClient;
import io.quarkiverse.mcp.server.test.McpAssured.ToolsPage;
import io.quarkus.test.InjectMock;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import org.dnaerys.client.DnaerysClient;
import org.dnaerys.client.MetaClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Contract for the model-facing input schema, read from a live tools/list.
 * <p>
 * Guards against a framework or dependency change silently dropping the nested {@code regions} metadata
 * (descriptions, required, field order): quarkus-mcp-server ignores {@code @ToolArg} on record components, and the
 * nested schema comes from the Jackson annotations on {@code GenomicRegion} plus jsonschema-module-jackson.
 * Also pins the two {@code samples} descriptions, the cohort-wide contract of computeVariantBurden, and the paging
 * texts: the per-node contract on findVariants/findVariantsInSamples, the unchanged texts on the locally paged tools.
 */
@QuarkusTest
@DisplayName("input schema contract (tools/list)")
class InputSchemaContractTest {

    static final String REGIONS_DESC =
        "Genomic regions to query, at least one. One object per region; every object carries its own " +
        "chromosome, start and end. Optional refAllele/altAllele filter that region only. " +
        "To query several specific alleles, use one region object per REF/ALT pair.";
    static final String COORD_REGIONS_DESC =
        "Genomic regions, at least one. One object per region; every object carries its own chromosome, start and end.";
    static final String CHROMOSOME_DESC = "chromosome, values: 1,2,...,22,X,Y";
    static final String START_DESC = "start position in base pairs, 1-based, GRCh38";
    static final String END_DESC = "end position in base pairs, 1-based, GRCh38";
    static final String REGION_REF_DESC =
        "reference allele bases (REF). Optional: a single string; omit for no REF filter in this region";
    static final String REGION_ALT_DESC =
        "alternative allele bases (ALT). Optional: a single string; omit for no ALT filter in this region";

    static final String SAMPLES_IN_SAMPLES_DESC =
        "Sample IDs, e.g. [\"HG00096\",\"NA12878\"]. At least one. For all samples use findVariants.";
    static final String BURDEN_SAMPLES_DESC =
        "Sample IDs, e.g. [\"HG00096\",\"NA12878\"]. Not provided: all 3,202 KGP samples. Empty list: error.";

    // Owner-approved paging contract for the tools paged per node by Dnaerys (brief 2026-12-02, section 4).
    static final String PER_NODE_SKIP_DESC =
        "pagination offset: 0 for the first page, then add 'limit' for each next page " +
        "(not the number of items received). Default 0";
    static final String PER_NODE_LIM_DESC =
        "page size. A page can contain more than 'limit' items. Fewer than 'limit' items means it is the last page. " +
        "Ignored when countOnly=true";
    // Locally paged tools (exact page sizes): unchanged.
    static final String LOCAL_SKIP_DESC = "items to skip (pagination). Default 0";
    static final String LOCAL_LIM_DESC = "items limit (pagination). Ignored when countOnly=true";

    static final List<String> OLD_FLAT = List.of("chromosome", "start", "end", "refAllele", "altAllele");

    @InjectMock
    DnaerysClient client;

    @InjectMock
    MetaClient meta;

    ToolsPage tools;

    @BeforeEach
    void listTools() {
        McpStreamableTestClient mcp = McpAssured.newConnectedStreamableClient();
        AtomicReference<ToolsPage> page = new AtomicReference<>();
        mcp.when().toolsList(page::set).thenAssertResults();
        tools = page.get();
    }

    private JsonObject inputSchema(String tool) {
        return tools.findByName(tool).inputSchema();
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"findVariants", "findVariantsInSamples", "findSamples", "computeVariantBurden"})
    @DisplayName("allele-capable tools: regions items carry all five described fields")
    void alleleTools(String tool) {
        JsonObject regions = regionsSchema(tool);
        assertThat(regions.getString("description")).isEqualTo(REGIONS_DESC);

        JsonObject props = regions.getJsonObject("items").getJsonObject("properties");
        assertThat(List.copyOf(props.fieldNames()))
            .as("declared field order").containsExactly("chromosome", "start", "end", "refAllele", "altAllele");
        assertField(props, "chromosome", "string", CHROMOSOME_DESC);
        assertField(props, "start", "integer", START_DESC);
        assertField(props, "end", "integer", END_DESC);
        assertField(props, "refAllele", "string", REGION_REF_DESC);
        assertField(props, "altAllele", "string", REGION_ALT_DESC);
    }

    @Test
    @DisplayName("computeAlphaMissenseAvg: regions items carry coordinates only, no allele fields")
    void coordinateTool() {
        JsonObject regions = regionsSchema("computeAlphaMissenseAvg");
        assertThat(regions.getString("description")).isEqualTo(COORD_REGIONS_DESC);

        JsonObject props = regions.getJsonObject("items").getJsonObject("properties");
        assertThat(List.copyOf(props.fieldNames())).containsExactly("chromosome", "start", "end");
        assertField(props, "chromosome", "string", CHROMOSOME_DESC);
        assertField(props, "start", "integer", START_DESC);
        assertField(props, "end", "integer", END_DESC);
    }

    @Test
    @DisplayName("findVariantsInSamples: samples is required, with the at-least-one description")
    void samplesInSamples() {
        JsonObject input = inputSchema("findVariantsInSamples");
        assertThat(input.getJsonObject("properties").getJsonObject("samples").getString("description"))
            .isEqualTo(SAMPLES_IN_SAMPLES_DESC);
        assertThat(input.getJsonArray("required").getList()).contains("samples");
    }

    @Test
    @DisplayName("computeVariantBurden: samples is optional (omitted = whole cohort), with the cohort description")
    void burdenSamples() {
        JsonObject input = inputSchema("computeVariantBurden");
        JsonObject samples = input.getJsonObject("properties").getJsonObject("samples");
        assertThat(samples.getString("description")).isEqualTo(BURDEN_SAMPLES_DESC);
        assertThat(samples.getString("type")).isEqualTo("array");
        assertThat(samples.getJsonObject("items").getString("type")).isEqualTo("string");
        assertThat(input.getJsonArray("required").getList())
            .containsExactly("regions", "selectHet", "selectHom");
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"findVariants", "findVariantsInSamples"})
    @DisplayName("paged per node by Dnaerys: skip/limit carry the per-node paging contract")
    void perNodePaging(String tool) {
        JsonObject props = inputSchema(tool).getJsonObject("properties");
        assertThat(props.getJsonObject("skip").getString("description")).isEqualTo(PER_NODE_SKIP_DESC);
        assertThat(props.getJsonObject("limit").getString("description")).isEqualTo(PER_NODE_LIM_DESC);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"findSamples", "findSamplesHomozygousReference"})
    @DisplayName("paged locally (exact page sizes): skip/limit descriptions unchanged")
    void localPaging(String tool) {
        JsonObject props = inputSchema(tool).getJsonObject("properties");
        assertThat(props.getJsonObject("skip").getString("description")).isEqualTo(LOCAL_SKIP_DESC);
        assertThat(props.getJsonObject("limit").getString("description")).isEqualTo(LOCAL_LIM_DESC);
    }

    /** Shared checks; returns the 'regions' property schema. */
    private JsonObject regionsSchema(String tool) {
        JsonObject input = inputSchema(tool);
        assertThat(input.encode()).as("inline schema, no $ref/$defs").doesNotContain("$ref").doesNotContain("$defs");

        JsonObject props = input.getJsonObject("properties");
        for (String old : OLD_FLAT) {
            assertThat(props.containsKey(old)).as("old flat property '%s' removed", old).isFalse();
        }
        assertThat(input.getJsonArray("required").getList()).as("regions is required").contains("regions");

        JsonObject regions = props.getJsonObject("regions");
        assertThat(regions).as("regions property").isNotNull();
        assertThat(regions.getString("type")).isEqualTo("array");

        JsonObject items = regions.getJsonObject("items");
        assertThat(items.getString("type")).isEqualTo("object");
        JsonArray required = items.getJsonArray("required");
        assertThat(required).as("items.required").isNotNull();
        assertThat(required.getList()).containsExactly("chromosome", "start", "end");
        return regions;
    }

    private static void assertField(JsonObject props, String name, String type, String description) {
        JsonObject f = props.getJsonObject(name);
        assertThat(f).as(name).isNotNull();
        assertThat(f.getString("type")).as(name + ".type").isEqualTo(type);
        assertThat(f.getString("description")).as(name + ".description").isEqualTo(description);
    }
}
