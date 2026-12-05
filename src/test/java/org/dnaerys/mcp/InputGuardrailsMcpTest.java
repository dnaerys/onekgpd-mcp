package org.dnaerys.mcp;

import io.quarkiverse.mcp.server.ToolResponse;
import io.quarkiverse.mcp.server.test.McpAssured;
import io.quarkiverse.mcp.server.test.McpAssured.McpStreamableTestClient;
import io.quarkiverse.mcp.server.test.McpAssured.ToolsPage;
import io.quarkus.test.InjectMock;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import org.dnaerys.client.DnaerysClient;
import org.dnaerys.client.MetaClient;
import org.dnaerys.mcp.OneKGPdMCPServer.GenomicRegion;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Input normalisation and validation through MCP tools/call (guardrails do not run on direct Java calls).
 * Every rejection asserts the exact message and that neither backend client was called.
 */
@QuarkusTest
@DisplayName("Input guardrails (MCP tools/call)")
class InputGuardrailsMcpTest {

    static final String EXAMPLE = "e.g. regions: [{\"chromosome\":\"17\",\"start\":43044295,\"end\":43125364}]";
    static final String MIGRATION = "Invalid parameter: region fields are no longer separate lists. " +
        "Pass 'regions', a list with one object per region, " + EXAMPLE;
    static final String NOT_ARRAY = "Invalid parameter: 'regions' must be a JSON array of region objects, " + EXAMPLE;
    static final String EMPTY = "Invalid parameter: 'regions' must contain at least one region";

    /** Valid non-region arguments of findVariants in count mode. */
    static final String FV = "\"countOnly\":true,\"selectHet\":true,\"selectHom\":true";
    static final String R17 = "{\"chromosome\":\"17\",\"start\":100,\"end\":200}";

    @InjectMock
    DnaerysClient client;

    @InjectMock
    MetaClient meta;

    McpStreamableTestClient mcp;

    @BeforeEach
    void setUp() {
        reset(client, meta);
        when(client.countVariants(anyList(), anyBoolean(), anyBoolean(), any())).thenReturn(7);
        when(client.countVariantsInSamples(anyList(), anyList(), anyBoolean(), anyBoolean(), any())).thenReturn(3);
        when(client.computeVariantBurden(anyList(), any(), anyBoolean(), anyBoolean(), any()))
            .thenReturn(new DnaerysClient.VariantBurden("h", "a", "b"));
        when(client.computeAlphaMissenseAvg(anyList())).thenReturn(new DnaerysClient.AlphaMissenseAvg(0.5, 0.1, 2));
        mcp = McpAssured.newConnectedStreamableClient();
    }

    // --- helpers ------------------------------------------------------------------------------------------

    private ToolResponse call(String tool, Map<String, Object> arguments) {
        AtomicReference<ToolResponse> response = new AtomicReference<>();
        mcp.when().toolsCall(tool, arguments, response::set).thenAssertResults();
        return response.get();
    }

    /** tools/call with the arguments given as JSON object text. */
    private ToolResponse call(String tool, String argumentsJson) {
        return call(tool, new JsonObject(argumentsJson).getMap());
    }

    private ToolResponse findVariants(String extra) {
        return call("findVariants", "{" + FV + "," + extra + "}");
    }

    /** The single text item of an {@code isError: true} result. */
    static String errorText(ToolResponse r) {
        assertThat(r.isError()).as("isError, got: %s", r).isTrue();
        assertThat(r.content()).hasSize(1);
        return r.content().get(0).asText().text();
    }

    /** The structuredContent of a successful result. */
    static JsonObject structured(ToolResponse r) {
        assertThat(r.isError()).as("success, got: %s", r.content()).isFalse();
        return (JsonObject) r.structuredContent();
    }

    private void assertRejected(ToolResponse r, String message) {
        assertThat(errorText(r)).isEqualTo(message);
        verifyNoInteractions(client, meta);
    }

    @SuppressWarnings("unchecked")
    private List<GenomicRegion> countVariantsRegions() {
        ArgumentCaptor<List<GenomicRegion>> captor = ArgumentCaptor.forClass(List.class);
        verify(client).countVariants(captor.capture(), eq(true), eq(true), any());
        return captor.getValue();
    }

    // =========================================================================================================
    // regions (all five region tools: the parameter type List<GenomicRegion>)
    // =========================================================================================================

    @Nested
    @DisplayName("regions: rejections")
    class RegionsRejections {

        @Test
        @DisplayName("old-style flat lists, regions absent -> migration message")
        void oldFlatCall() {
            assertRejected(findVariants("\"chromosome\":[\"17\"],\"start\":[100],\"end\":[200]"), MIGRATION);
        }

        @Test
        @DisplayName("old-style flat call on the coordinate tool -> migration message")
        void oldFlatCallCoordinateTool() {
            assertRejected(call("computeAlphaMissenseAvg", "{\"chromosome\":[\"17\"],\"start\":[100],\"end\":[200]}"),
                MIGRATION);
        }

        @Test
        @DisplayName("a single old flat key (refAllele only) also triggers the migration message")
        void oldFlatSingleKey() {
            assertRejected(findVariants("\"refAllele\":[\"A\"]"), MIGRATION);
        }

        @Test
        @DisplayName("regions absent, no old keys -> framework 'Missing required argument: regions'")
        void regionsAbsent() {
            assertRejected(call("findVariants", "{" + FV + "}"), "Missing required argument: regions");
        }

        @ParameterizedTest(name = "regions: {0}")
        @CsvSource(delimiter = '|', value = {
            "\"17:100-200\"",
            "\"42\"",
            "5",
            "true",
        })
        @DisplayName("not a list, an object or a JSON string of one -> must be a JSON array")
        void regionsNotArray(String regions) {
            assertRejected(findVariants("\"regions\":" + regions), NOT_ARRAY);
        }

        @ParameterizedTest(name = "regions: {0}")
        @CsvSource(delimiter = '|', value = {"[]", "\"[]\""})
        @DisplayName("empty list, also as a JSON string -> at least one region")
        void regionsEmpty(String regions) {
            assertRejected(findVariants("\"regions\":" + regions), EMPTY);
        }

        @Test
        @DisplayName("item is not an object -> regions[i] must be an object (index reported)")
        void itemNotObject() {
            assertThat(errorText(findVariants("\"regions\":[\"17\"]")))
                .isEqualTo("Invalid parameter: regions[0] must be an object with chromosome, start and end");
            assertRejected(findVariants("\"regions\":[" + R17 + ",5]"),
                "Invalid parameter: regions[1] must be an object with chromosome, start and end");
        }

        @Test
        @DisplayName("unknown field -> named, with the allowed fields")
        void unknownField() {
            assertRejected(findVariants("\"regions\":[{\"chromosome\":\"17\",\"start\":1,\"end\":2,\"gene\":\"BRCA1\"}]"),
                "Invalid parameter: regions[0] has unknown field 'gene'. " +
                "Allowed fields: chromosome, start, end, refAllele, altAllele");
        }

        @Test
        @DisplayName("an allele on the coordinate tool is an unknown field; coordinate fields listed")
        void unknownFieldCoordinateTool() {
            assertRejected(call("computeAlphaMissenseAvg",
                    "{\"regions\":[" + R17 + ",{\"chromosome\":\"7\",\"start\":1,\"end\":2,\"refAllele\":\"A\"}]}"),
                "Invalid parameter: regions[1] has unknown field 'refAllele'. Allowed fields: chromosome, start, end");
        }

        @ParameterizedTest(name = "{0} -> missing ''{1}''")
        @CsvSource(delimiter = '|', value = {
            "{\"start\":1,\"end\":2}                         | chromosome",
            "{\"chromosome\":\"17\",\"end\":2}               | start",
            "{\"chromosome\":\"17\",\"start\":1}             | end",
            "{\"chromosome\":\"17\",\"start\":1,\"end\":null} | end",
            "{}                                              | chromosome",
            "{\"end\":2}                                     | chromosome",
        })
        @DisplayName("missing or null required field -> first missing in order chromosome, start, end")
        void missingField(String region, String field) {
            assertRejected(findVariants("\"regions\":[" + R17 + "," + region + "]"),
                "Invalid parameter: regions[1] is missing required field '" + field + "'");
        }

        @Test
        @DisplayName("coordinate given as a list -> single value per region")
        void coordinateAsList() {
            assertRejected(findVariants("\"regions\":[{\"chromosome\":\"17\",\"start\":[1,5],\"end\":[2,6]}]"),
                "Invalid parameter: regions[0].start must be a single value, " +
                "not a list or object. Use one region object per interval");
        }

        @Test
        @DisplayName("refAllele as a list -> single string, one region per REF/ALT pair")
        void refAlleleList() {
            assertRejected(findVariants("\"regions\":[{\"chromosome\":\"17\",\"start\":1,\"end\":1,\"refAllele\":[\"A\",\"G\"]}]"),
                "Invalid parameter: regions[0].refAllele must be a single string. " +
                "To query several alleles, use one region object per REF/ALT pair");
        }

        @Test
        @DisplayName("altAllele as a number -> single string")
        void altAlleleNumber() {
            assertRejected(findVariants("\"regions\":[" + R17 + ",{\"chromosome\":\"17\",\"start\":1,\"end\":1,\"altAllele\":5}]"),
                "Invalid parameter: regions[1].altAllele must be a single string. " +
                "To query several alleles, use one region object per REF/ALT pair");
        }

        @Test
        @DisplayName("findSamples and computeVariantBurden are covered too (by parameter type)")
        void otherRegionTools() {
            assertThat(errorText(call("findSamples", "{" + FV + ",\"regions\":[]}"))).isEqualTo(EMPTY);
            assertRejected(call("computeVariantBurden", "{\"selectHet\":true,\"selectHom\":true,\"regions\":[]}"), EMPTY);
        }

        @Test
        @DisplayName("invalid chromosome passes the guardrail; DnaerysClient still rejects it")
        void chromosomeValidationStaysInClient() {
            when(client.countVariants(anyList(), anyBoolean(), anyBoolean(), any()))
                .thenThrow(new RuntimeException("Invalid Chromosome"));
            assertThat(errorText(findVariants("\"regions\":[{\"chromosome\":\"99\",\"start\":1,\"end\":2}]")))
                .contains("Invalid Chromosome");
        }
    }

    @Nested
    @DisplayName("regions: accepted inputs")
    class RegionsAccepted {

        @Test
        @DisplayName("regions as a JSON string is decoded")
        void stringified() {
            String s = "[{\\\"chromosome\\\":\\\"17\\\",\\\"start\\\":100,\\\"end\\\":200}," +
                "{\\\"chromosome\\\":\\\"X\\\",\\\"start\\\":5,\\\"end\\\":6,\\\"refAllele\\\":\\\"A\\\"}]";
            assertThat(structured(findVariants("\"regions\":\"" + s + "\"")).getInteger("totalCount")).isEqualTo(7);
            assertThat(countVariantsRegions()).containsExactly(
                new GenomicRegion("17", 100, 200, null, null),
                new GenomicRegion("X", 5, 6, "A", null));
        }

        @Test
        @DisplayName("a single object instead of a list is wrapped")
        void singleObject() {
            assertThat(structured(findVariants("\"regions\":" + R17)).getInteger("totalCount")).isEqualTo(7);
            assertThat(countVariantsRegions()).containsExactly(new GenomicRegion("17", 100, 200, null, null));
        }

        @Test
        @DisplayName("a single object sent as a JSON string is decoded and wrapped")
        void singleObjectStringified() {
            structured(findVariants("\"regions\":\"{\\\"chromosome\\\":\\\"17\\\",\\\"start\\\":100,\\\"end\\\":200}\""));
            assertThat(countVariantsRegions()).containsExactly(new GenomicRegion("17", 100, 200, null, null));
        }

        @Test
        @DisplayName("alleles filter their own region only; order preserved; blank or null allele = no filter")
        void mixedAlleles() {
            structured(findVariants("\"regions\":[" +
                "{\"chromosome\":\"2\",\"start\":100,\"end\":100,\"refAllele\":\"A\",\"altAllele\":\"T\"}," +
                "{\"chromosome\":\"2\",\"start\":200,\"end\":200}," +
                "{\"chromosome\":\"1\",\"start\":50,\"end\":60,\"refAllele\":\"\",\"altAllele\":\"G\"}," +
                "{\"chromosome\":\"3\",\"start\":7,\"end\":8,\"refAllele\":null,\"altAllele\":\" \"}]"));
            assertThat(countVariantsRegions()).containsExactly(
                new GenomicRegion("2", 100, 100, "A", "T"),
                new GenomicRegion("2", 200, 200, null, null),
                new GenomicRegion("1", 50, 60, null, "G"),
                new GenomicRegion("3", 7, 8, null, null));
        }

        @Test
        @DisplayName("blank allele = no filter also for Java callers (the record normalises it)")
        void blankAlleleDirect() {
            GenomicRegion r = new GenomicRegion("1", 50, 60, "", "  ");
            assertThat(r.refAllele()).isNull();
            assertThat(r.altAllele()).isNull();
        }

        @Test
        @DisplayName("framework coercion: numeric chromosome -> string, string start -> integer")
        void frameworkCoercion() {
            structured(findVariants("\"regions\":[{\"chromosome\":17,\"start\":\"100\",\"end\":200}]"));
            assertThat(countVariantsRegions()).containsExactly(new GenomicRegion("17", 100, 200, null, null));
        }

        @Test
        @DisplayName("coordinate tool receives coordinate-only regions")
        void coordinateTool() {
            ToolResponse r = call("computeAlphaMissenseAvg",
                "{\"regions\":[" + R17 + ",{\"chromosome\":\"7\",\"start\":5,\"end\":9}]}");
            assertThat(structured(r).getInteger("variantCount")).isEqualTo(2);
            verify(client).computeAlphaMissenseAvg(List.of(
                new GenomicRegion("17", 100, 200, null, null),
                new GenomicRegion("7", 5, 9, null, null)));
        }
    }

    // =========================================================================================================
    // String lists (every List<String> parameter): brief section 3.2, every row for every key
    // =========================================================================================================

    static final String SAMPLES_TYPE =
        "Invalid parameter: 'samples' must be a list of sample ID strings, e.g. [\"HG00096\",\"NA12878\"].";

    /** The five string-list parameters with their exact §3.2 texts. */
    enum ListParam {
        FIND_IN_SAMPLES("findVariantsInSamples", "samples",
            "{" + FV + ",\"regions\":[" + R17 + "]}", List.of("HG00096", "NA12878"), true,
            SAMPLES_TYPE,
            "Invalid parameter: 'samples' is empty. List at least one sample ID, e.g. [\"HG00096\",\"NA12878\"]. " +
                "To find variants across all samples, use findVariants instead.",
            "must be a sample ID string, e.g. \"HG00096\"."),
        BURDEN("computeVariantBurden", "samples",
            "{\"selectHet\":true,\"selectHom\":true,\"regions\":[" + R17 + "]}", List.of("HG00096", "NA12878"), false,
            SAMPLES_TYPE,
            "Invalid parameter: 'samples' is empty. To compute the burden for specific samples, list their IDs, " +
                "e.g. [\"HG00096\",\"NA12878\"]. To compute the burden over all 3,202 samples, call " +
                "computeVariantBurden again without the 'samples' parameter.",
            "must be a sample ID string, e.g. \"HG00096\"."),
        SAMPLE_IDS("getSampleMetadata", "sampleIds", "{}", List.of("HG00096", "NA12878"), true,
            "Invalid parameter: 'sampleIds' must be a list of sample ID strings, e.g. [\"HG00096\",\"NA12878\"].",
            "Invalid parameter: 'sampleIds' is empty. List at least one sample ID, e.g. [\"HG00096\",\"NA12878\"].",
            "must be a sample ID string, e.g. \"HG00096\"."),
        POPULATIONS("getPopulationStats", "populations", "{}", List.of("GBR", "YRI"), true,
            "Invalid parameter: 'populations' must be a list of population code or name strings, e.g. [\"GBR\",\"YRI\"].",
            "Invalid parameter: 'populations' is empty. List at least one population code or name, e.g. [\"GBR\",\"YRI\"].",
            "must be a population code or name string, e.g. \"GBR\"."),
        SUPERPOPULATIONS("getSuperpopulationSummary", "superpopulations", "{}", List.of("EUR", "EAS"), true,
            "Invalid parameter: 'superpopulations' must be a list of superpopulation code or name strings, " +
                "e.g. [\"EUR\",\"EAS\"].",
            "Invalid parameter: 'superpopulations' is empty. List at least one superpopulation code or name, " +
                "e.g. [\"EUR\",\"EAS\"].",
            "must be a superpopulation code or name string, e.g. \"EUR\".");

        final String tool;
        final String key;
        final String otherArgs;
        final List<String> valid;
        final boolean required;
        final String typeMessage;
        final String emptyMessage;
        final String elementMessage;

        ListParam(String tool, String key, String otherArgs, List<String> valid, boolean required,
                  String typeMessage, String emptyMessage, String elementMessage) {
            this.tool = tool;
            this.key = key;
            this.otherArgs = otherArgs;
            this.valid = valid;
            this.required = required;
            this.typeMessage = typeMessage;
            this.emptyMessage = emptyMessage;
            this.elementMessage = elementMessage;
        }

        String element(int i, String got) {
            return "Invalid parameter: '" + key + "[" + i + "]' " + elementMessage + got;
        }
    }

    /** Calls the tool of {@code p} with its other arguments and {@code key = value} (omitted if absent). */
    private ToolResponse callWith(ListParam p, Object value, boolean present) {
        Map<String, Object> args = new LinkedHashMap<>(new JsonObject(p.otherArgs).getMap());
        if (present) {
            args.put(p.key, value);
        }
        return call(p.tool, args);
    }

    private ToolResponse callWith(ListParam p, Object value) {
        return callWith(p, value, true);
    }

    /** What the backend received for the list parameter of {@code p}. */
    @SuppressWarnings("unchecked")
    private List<String> received(ListParam p) {
        ArgumentCaptor<List<String>> c = ArgumentCaptor.forClass(List.class);
        switch (p) {
            case FIND_IN_SAMPLES -> verify(client).countVariantsInSamples(anyList(), c.capture(), eq(true), eq(true), any());
            case BURDEN -> verify(client).computeVariantBurden(anyList(), c.capture(), eq(true), eq(true), any());
            case SAMPLE_IDS -> verify(meta).getSampleMeta(c.capture());
            case POPULATIONS -> verify(meta).getPopulationStats(c.capture());
            case SUPERPOPULATIONS -> verify(meta).getSuperpopulationSummary(c.capture());
        }
        return c.getValue();
    }

    static Stream<Arguments> rejections() {
        List<Arguments> out = new ArrayList<>();
        for (ListParam p : ListParam.values()) {
            String v0 = p.valid.get(0);
            Map<String, Object> object = Map.of("id", v0);
            Object[][] rows = {
                {"[]", List.of(), p.emptyMessage},
                {"\"\"", "", p.emptyMessage},
                {"\" , \"", " , ", p.emptyMessage},
                {"\"[]\"", "[]", p.emptyMessage},
                {"5", 5, p.typeMessage + " Got the number 5."},
                {"true", true, p.typeMessage + " Got the boolean true."},
                {"an object", object, p.typeMessage},
                {"unparseable \"[" + v0 + "\"", "[" + v0, p.typeMessage},
                {"\"[1,2]\"", "[1,2]", p.typeMessage},
                {"[v, 5]", Arrays.asList(v0, 5), p.element(1, " Got the number 5.")},
                {"[v, true]", Arrays.asList(v0, true), p.element(1, " Got the boolean true.")},
                {"[v, \"\"]", Arrays.asList(v0, ""), "Invalid parameter: '" + p.key + "[1]' is blank."},
                {"[v, \"  \"]", Arrays.asList(v0, "  "), "Invalid parameter: '" + p.key + "[1]' is blank."},
                {"[\"\", v]", Arrays.asList("", v0), "Invalid parameter: '" + p.key + "[0]' is blank."},
                {"[v, null]", Arrays.asList(v0, null), p.element(1, " Got null.")},
                {"[v, {object}]", Arrays.asList(v0, object), p.element(1, "")},
            };
            for (Object[] row : rows) {
                out.add(Arguments.of(p, row[0], row[1], row[2]));
            }
        }
        return out.stream();
    }

    static Stream<Arguments> repairs() {
        List<Arguments> out = new ArrayList<>();
        for (ListParam p : ListParam.values()) {
            String v0 = p.valid.get(0);
            String v1 = p.valid.get(1);
            out.add(Arguments.of(p, "list", p.valid, p.valid));
            out.add(Arguments.of(p, "single string", v0, List.of(v0)));
            out.add(Arguments.of(p, "CSV", v0 + ", " + v1, p.valid));
            out.add(Arguments.of(p, "CSV with stray commas", " " + v0 + ",, " + v1 + ", ", p.valid));
            out.add(Arguments.of(p, "stringified list", new JsonArray(p.valid).encode(), p.valid));
        }
        return out.stream();
    }

    @Nested
    @DisplayName("string lists")
    class StringLists {

        @ParameterizedTest(name = "{0} {1} -> rejected")
        @MethodSource("org.dnaerys.mcp.InputGuardrailsMcpTest#rejections")
        @DisplayName("empty, wrong type or bad element -> exact message, backend not called")
        void rejected(ListParam p, String label, Object value, String message) {
            assertRejected(callWith(p, value), message);
        }

        @ParameterizedTest(name = "{0} {1} -> repaired")
        @MethodSource("org.dnaerys.mcp.InputGuardrailsMcpTest#repairs")
        @DisplayName("shape repairs: the backend receives the list")
        void repaired(ListParam p, String label, Object value, List<String> expected) {
            structured(callWith(p, value));
            assertThat(received(p)).containsExactlyElementsOf(expected);
        }

        @ParameterizedTest(name = "{0} omitted")
        @EnumSource(value = ListParam.class, names = "BURDEN", mode = EnumSource.Mode.EXCLUDE)
        @DisplayName("required list omitted -> framework 'Missing required argument'")
        void requiredOmitted(ListParam p) {
            assertRejected(callWith(p, null, false), "Missing required argument: " + p.key);
        }

        @ParameterizedTest(name = "{0} null")
        @EnumSource(value = ListParam.class, names = "BURDEN", mode = EnumSource.Mode.EXCLUDE)
        @DisplayName("required list null -> framework 'Missing required argument'")
        void requiredNull(ListParam p) {
            assertRejected(callWith(p, null), "Missing required argument: " + p.key);
        }

        @Test
        @DisplayName("computeVariantBurden, samples omitted -> whole cohort (backend receives null)")
        void burdenOmitted() {
            structured(callWith(ListParam.BURDEN, null, false));
            assertThat(received(ListParam.BURDEN)).isNull();
        }

        @Test
        @DisplayName("computeVariantBurden, samples null -> same as omitted")
        void burdenNull() {
            structured(callWith(ListParam.BURDEN, null));
            assertThat(received(ListParam.BURDEN)).isNull();
        }

        @Test
        @DisplayName("§3.2 literal: samples: 5 on findVariantsInSamples")
        void literalNumber() {
            assertRejected(callWith(ListParam.FIND_IN_SAMPLES, 5),
                "Invalid parameter: 'samples' must be a list of sample ID strings, e.g. [\"HG00096\",\"NA12878\"]. " +
                "Got the number 5.");
        }

        @Test
        @DisplayName("§3.2 literal: list elements")
        void literalElements() {
            assertRejected(callWith(ListParam.FIND_IN_SAMPLES, Arrays.asList("HG00096", 5)),
                "Invalid parameter: 'samples[1]' must be a sample ID string, e.g. \"HG00096\". Got the number 5.");
            assertThat(errorText(callWith(ListParam.FIND_IN_SAMPLES, Arrays.asList("HG00096", ""))))
                .isEqualTo("Invalid parameter: 'samples[1]' is blank.");
        }

        @Test
        @DisplayName("both guardrails on one call: stringified regions + CSV samples")
        @SuppressWarnings("unchecked")
        void bothGuardrails() {
            structured(call("computeVariantBurden",
                "{\"selectHet\":true,\"selectHom\":true," +
                "\"regions\":\"[{\\\"chromosome\\\":\\\"17\\\",\\\"start\\\":100,\\\"end\\\":200}]\"," +
                "\"samples\":\"HG00096,NA12878\"}"));
            ArgumentCaptor<List<GenomicRegion>> regions = ArgumentCaptor.forClass(List.class);
            ArgumentCaptor<List<String>> samples = ArgumentCaptor.forClass(List.class);
            verify(client).computeVariantBurden(regions.capture(), samples.capture(), eq(true), eq(true), any());
            assertThat(regions.getValue()).containsExactly(new GenomicRegion("17", 100, 200, null, null));
            assertThat(samples.getValue()).containsExactly("HG00096", "NA12878");
        }

        @Test
        @DisplayName("every string-list parameter in tools/list is covered here, with its own wording")
        void everyStringListCovered() {
            AtomicReference<ToolsPage> page = new AtomicReference<>();
            mcp.when().toolsList(page::set).thenAssertResults();
            Set<String> advertised = new TreeSet<>();
            for (var tool : page.get().tools()) {
                JsonObject props = tool.inputSchema().getJsonObject("properties");
                for (String name : props.fieldNames()) {
                    JsonObject items = props.getJsonObject(name).getJsonObject("items");
                    if (items != null && "string".equals(items.getString("type"))) {
                        advertised.add(tool.name() + "." + name);
                        assertThat(errorText(call(tool.name(), Map.of(name, List.of()))))
                            .as("%s.%s has specific wording", tool.name(), name)
                            .doesNotContain("List at least one value.");
                    }
                }
            }
            Set<String> tested = new TreeSet<>();
            for (ListParam p : ListParam.values()) {
                tested.add(p.tool + "." + p.key);
            }
            assertThat(advertised).isEqualTo(tested);
        }

        @Test
        @DisplayName("scalar type mistakes keep the framework message (out of scope)")
        void scalarTypeMistakeUntouched() {
            assertThat(errorText(call("findVariants",
                "{\"countOnly\":true,\"selectHet\":{\"x\":1},\"selectHom\":true,\"regions\":[" + R17 + "]}")))
                .contains("Invalid argument [selectHet]");
        }
    }
}
