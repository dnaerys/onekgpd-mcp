# Changelog

## All notable changes to this project will be documented in this file.

## Release 1.5.0
### Changed - 2026-12-02 (byte-stable tools/list)

● tools/list is byte-identical across server restarts and JVM settings

  - cause: the 12 hand-written output-schema generators built their schemas with Map.of, whose iteration order
    is randomised per JVM start; the framework serialises the returned map as is. 132 objects inside outputSchema
    changed key order between restarts
  - all output schemas are built with the new org.dnaerys.mcp.generator.JsonSchema builder (LinkedHashMap only):
    keywords in the order type, description, properties, items, required, enum; properties in the key order of the
    tool's response (it already matched the order declared in every generator: no schema needed reordering)
  - no content change: tools/list is JSON-equal to the previous build; input schemas and all descriptions are
    untouched; tool responses are byte-identical (29 goldens)
  - guard: OutputSchemaStabilityTest rejects any non-LinkedHashMap map in a tool's input or output schema, checks
    the keyword order, and compares each schema's property order with a live response of its tool

### Changed - 2026-12-02 (deterministic order, paging contract)

● Same request, same bytes: every list whose order depended on the backend stream or on hash ordering is sorted

  - variants (findVariants, findVariantsInSamples): genomic order — chromosome 1..22, X, Y, then position, REF,
    ALT (ties on all four broken by end position, then the serialized variant, so the order is total)
  - findVariantsInSamples: samples in sample-ID order (lexicographic), each sample's variants in genomic order,
    in both structuredContent (variantsBySample) and the text content
  - findSamples, findSamplesHomozygousReference: sample IDs in sample-ID order before local paging, so pages are
    stable (the backend already returned them sorted in every observed response; now guaranteed)
  - computeAlphaMissenseAvg: mean and deviation summed in genomic order, never arrival order
  - computeVariantBurden: highestBurdenSamples / secondHighestBurdenSamples in sample-ID order
  - result wrappers have a fixed key order: totalCount first, then the list; {sample, variants} per sample.
    Map.of iteration order varied between server restarts
  - no change to which items, counts or values are returned (all 29 goldens equal as a set; AlphaMissense values
    bit-identical); only the order of variant lists changed in 4 of them
  - previously the order came from a HashSet of protobuf messages (hash includes the descriptor's identity hash):
    stable within one server process, but different between builds and JVM settings

● findVariants, findVariantsInSamples: skip/limit descriptions state the paging contract

  - Dnaerys applies skip and limit on every node, so a page can hold more than `limit` items
  - skip: "pagination offset: 0 for the first page, then add 'limit' for each next page (not the number of items
    received). Default 0"
  - limit: "page size. A page can contain more than 'limit' items. Fewer than 'limit' items means it is the last
    page. Ignored when countOnly=true"
  - findSamples, findSamplesHomozygousReference and findSamplesByPopulation page locally (exact page sizes) and
    keep their descriptions

### Changed - 2026-12-02 (string lists, cohort-wide burden)

● BREAKING (tool input): computeVariantBurden computes the whole cohort only when `samples` is not provided

  - `samples` is now optional: omitted or null = all 3,202 samples. An empty list ([], "", " , ", "[]") is an
    error instead of a silent cohort-wide burden that could be reported as a per-sample result:
    "Invalid parameter: 'samples' is empty. To compute the burden for specific samples, list their IDs, e.g.
    ["HG00096","NA12878"]. To compute the burden over all 3,202 samples, call computeVariantBurden again without
    the 'samples' parameter."
  - descriptions: computeVariantBurden.samples "Sample IDs, e.g. ["HG00096","NA12878"]. Not provided: all 3,202
    KGP samples. Empty list: error."; findVariantsInSamples.samples "Sample IDs, e.g. ["HG00096","NA12878"]. At
    least one. For all samples use findVariants."; computeVariantBurden no longer lists `samples` as required.
    No other schema change; the cohort result is byte-identical to the old `samples: []` result
  - DnaerysClient.computeVariantBurden: null = cohort, an empty list throws (second line of defence)

● String-list arguments (`samples`, `sampleIds`, `populations`, `superpopulations`): shape repair only

  - accepted and repaired: a list, a single string, a comma-separated string (pieces trimmed, empty pieces
    dropped), a JSON list sent as a string
  - rejected with a specific message, before any backend call: an empty list after repair ("'K' is empty. List
    at least one …"); a number or boolean instead of a list (no longer turned into ["5"]/["true"]; the type
    message ends "Got the number 5." / "Got the boolean true."); an object, an unparseable "[…" or a stringified
    list of non-strings ("Invalid parameter: 'K' must be a list of sample ID strings, e.g. [...]."); a number,
    boolean, null or object element ("'K[i]' must be a sample ID string, e.g. "HG00096". Got the number 5.");
    a blank element ("'K[i]' is blank.")
  - previously, list elements were not checked: a blank or null element reached the backend ("sample '' does
    not exist", "An unexpected processing error occurred.")

● Internal (no model-facing change): one region definition, no tool-name registries

  - OneKGPdMCPServer.GenomicRegion is the tool parameter type, the schema source and the DnaerysClient type;
  - computeAlphaMissenseAvg's coordinate-only schema is derived from GenomicRegion (CoordinateRegionsSchema)
  - both input guardrails are @GlobalGuardrail beans that select parameters by type (List<GenomicRegion>,
    List<String>) and read field rules from the advertised input schema; @ToolGuardrails, COORDINATE_TOOL and
    KEYS_BY_TOOL are gone. StringListArgsGuardrail → StringListInputGuardrail; message wording per parameter
    comes from @StringListArg
  - InputSchemaWarmup generates every tool's input schema once at startup: schema generation in the framework
    is lazy and not thread-safe, and the regions guardrail reads the schema per call
  - tests: McpAssured (quarkus-mcp-server-test, BOM-managed) replaces the hand-written JSON-RPC test client;
    RegionMappingTest removed; RegionsSchemaContractTest → InputSchemaContractTest
  - build: quarkus-junit5/-mockito → quarkus-junit/-mockito (relocation warning gone)

### Changed - 2026-12-02 (regions)

● BREAKING (tool input): region tools take one `regions` list of objects instead of five parallel lists

  - findVariants, findVariantsInSamples, findSamples, computeVariantBurden: `chromosome`, `start`, `end`,
    `refAllele`, `altAllele` (index-aligned lists) → `regions: [{chromosome, start, end, refAllele?, altAllele?}]`;
    computeAlphaMissenseAvg: `chromosome`, `start`, `end` → `regions: [{chromosome, start, end}]`.
    findSamplesHomozygousReference is unchanged. No compatibility shim: old-style calls get a migration message
  - motivation: length mismatches between the parallel lists were 188 of 275 non-kinship tool-call failures
    in the kgpBench corpus
  - each region's alleles filter only that region (same set semantics as the old index pairing, never a
    Cartesian product); an omitted, null or blank allele means no filter, so filtered and unfiltered regions
    can now be mixed in one call
  - the nested schema carries per-field descriptions, a nested `required` list and declared field order,
    via Jackson annotations + com.github.victools:jsonschema-module-jackson (new dependency, BOM-managed);
    all other tools' schemas, all output schemas and all tool descriptions are unchanged
  - `regions` sent as a JSON string or a single object is repaired; malformed regions are rejected with indexed
    messages (e.g. "regions[1] is missing required field 'chromosome'")
  - removed: OneKGPdMCPServer.getGenomicRegions and its three length-mismatch errors

### Changed - 2026-12-02 (Quarkus Upgrade)

● Upgrade Quarkus 3.31.2 → 3.40.1.2 (LTS) and quarkus-mcp-server 1.9.1 → 2.1.0

  - picks up Quarkus security fixes only shipped on LTS/current streams and the mcp-server 2.0.0
    DNS-rebinding Origin-check fix; 3.40 LTS is supported until about September 2027
  - config: quarkus.mcp.server.sse.root-path → quarkus.mcp.server.http.root-path (2.0.0 removed the sse.*
    fallbacks); endpoint is still /mcp. Dead test key %test.quarkus.mcp.sse.enabled removed
  - the 12 OutputSchemaGenerators now override generate(java.lang.reflect.Type) instead of the
    deprecated-for-removal generate(Class)
  - dependency pins: netty-tcnative-boringssl-static, bcprov-jdk18on, gson and javax.annotation-api are now
    managed by the Quarkus BOM (2.0.84.Final, 1.86, 2.14.0, 1.3.2); duckdb_jdbc 1.2.2.0 → 1.5.6.0;
    assertj-core 3.24.2 → 3.27.7; surefire/failsafe 3.5.4 → 3.5.6; compiler plugin 3.14.0 → 3.14.1
  - no tool behaviour change: tools/list is byte-identical; all 24 golden tools/call payloads match once
    the new envelope fields are ignored, except one framework-generated error text (below); evidence in
    docs/briefs/upgrade-evidence/
  - protocol-visible framework changes: every JSON-RPC result now carries "resultType":"complete", and every
    result except initialize carries _meta["io.modelcontextprotocol/serverInfo"] = {name, version}
    (quarkus.mcp.server.response-server-info, default light); a wrong JSON type for an argument now reports
    "Invalid argument [x] - unable to convert value" instead of "... does not match the expected JSON type: array"

● Stateless MCP (MCP specification 2026-07-28), from quarkus-mcp-server 2.0.0

  - on by default on the Streamable HTTP endpoint (/mcp)
  - clients that speak 2026-07-28 send self-contained requests: no initialize handshake, no Mcp-Session-Id, no
    session kept on the server. Any server instance can answer any request, so OneKGPd can scale horizontally
    behind a plain (non-sticky) load balancer, and a restart or redeploy no longer drops client sessions
  - stateful clients (protocol 2025-11-25 and earlier, which includes today's MCP clients) keep working on the
    same endpoint, unchanged; the server picks the mode per request from the MCP-Protocol-Version header
  - in stateless mode the GET (SSE) stream and DELETE return 405, and ping, logging/setLevel and
    resources/subscribe are not available; OneKGPd's tools are plain request/response and use none of them
  - stdio stays stateful

● Other protocol-visible change in quarkus-mcp-server 2.0.0: JSON-RPC batch requests are no longer accepted
  (batching was removed from the MCP specification)

● getKinshipDegree is now based on the documented 1000 Genomes pedigree instead of Dnaerys genetic kinship

  - Relationships (parent-child, full/half siblings, grandparents, avuncular, half-avuncular) are precomputed
    offline from kgpe.json pid/mid into src/main/resources/kinship_pairs.json
    (1227 pairs: 1215 FIRST, 11 SECOND, 1 THIRD) and loaded into DuckDB table 'kinship_pairs' at startup
  - MetaClient.kinship replaces DnaerysClient.kinship (removed); no gRPC call for kinship
  - UNRELATED now means "no documented pedigree relationship"; cryptic relatedness and monozygotic twins
    are not detected; TWINS_MONOZYGOTIC removed from the output schema enum
  - identical sample IDs are rejected ("sample1 and sample2 must be different")
  - NA18914/NA19240 (half-avuncular) is THIRD_DEGREE by pedigree; genetic kinship reports SECOND_DEGREE
  - new KinshipPairsConsistencyTest guards kinship_pairs.json against kgpe.json

● getSampleMetadata: children lists now include single-parent children

  - the children join excluded any child with an unknown ("0") parent, so HG02569, NA18913, NA19913, NA20318,
    NA20355 and NA20362 were missing from their parent's list; the placeholder guard now applies to the matched
    parent (s.externalIDs NOT IN ('0', '')) instead

## Release 1.2.11
### Changed - 2026-02-24

● Sample Metainformation in DuckDB

New Tools: listPopulations, listSuperpopulations, getPopulationStats, getSuperpopulationSummary,
 getSampleMetadata, selectSamplesByPopulation

## Release 1.2.10
### Changed - 2026-02-15

● Method signature refactoring
● Summary of the changes made across test files:

  OneKGPdMCPServerTest.java - Updated all method calls:
  - countVariants: List<GenomicRegion> + SelectByAnnotations → 5 region params (chromosome, start, end, refAllele,
  altAllele) + 2 zygosity booleans + 21 individual annotation params
  - selectVariants: Same expansion + skip, limit at the end
  - countSamples / selectSamples: Same region + annotation expansion
  - computeAlphaMissenseAvg: List<GenomicRegion> → List<String> chromosome, List<Integer> start, List<Integer> end
  - testParameterPassthrough (MCP-003): Expanded SelectByAnnotations constructor args into individual params
  - testNullOptionalParameters (MCP-004): Changed isNull() assertion to any() since the server now constructs a
  SelectByAnnotations with all-null fields
  - Removed unused SelectByAnnotations import

  OneKGPdMCPServerIT.java - Updated testJsonResponseStructure:
  - selectVariants call expanded from GenomicRegion to individual list params + 21 annotation nulls
  - Removed unused GenomicRegion import

## Release 1.2.9
### Changed - 2026-02-14

● Method names refactoring
● Method signature refactoring
● Summary of the changes made across test files:

  OneKGPdMCPServerTest.java (unit tests):
  - countVariantsInMultipleRegions → countVariants (server calls)
  - countVariantsInMultiRegions → countVariants (mock client calls)
  - selectVariantsInRegion(GenomicRegion, ...) → selectVariants(List<GenomicRegion>, ...)
  - countSamplesWithVariants → countSamples
  - selectSamplesWithVariants(GenomicRegion, ...) → selectSamples(List<GenomicRegion>, ...)
  - selectSamplesInRegion → selectSamples (mock client)
  - countSamplesInMultiRegions → countSamples (mock client)
  - Return types: Long/long → Integer/int for all count results

  DnaerysClientTest.java (unit tests):
  - countVariantsInMultiRegions → countVariants
  - selectVariantsInRegion(GenomicRegion, ...) → selectVariants(List<GenomicRegion>, ...)
  - countVariantsInMultiRegionsInSample(regions, String, ...) → countVariantsInSamples(regions, List<String>, ...)
  - AllelesInRegionRequest → AllelesInMultiRegionsRequest
  - Fixed verify stubs: selectVariants → selectVariantsInMultiRegions (gRPC method)

  DnaerysClientIT.java (integration tests):
  - countVariantsInMultiRegions → countVariants, long → int
  - selectVariantsInRegion(GenomicRegion, ...) → selectVariants(List<GenomicRegion>, ...)
  - countVariantsInSample(regions, String, ...) → countVariantsInSamples(regions, List<String>, ...)
  - selectVariantsInRegionInSample(region, String, ...) → selectVariantsInSamples(List<region>, List<String>, ...) with
  Map<String, Set<Variant>> return type
  - Added Map and Set imports

  OneKGPdMCPServerIT.java (integration tests):
  - selectVariantsInRegion(GenomicRegion, ...) → selectVariants(List<GenomicRegion>, ...)
  - Map<String, Long> → Map<String, Integer> for HomRef count result

  WireMock gRPC stub method names updates to match the renamed gRPC RPCs:
  - SelectVariantsInRegion → SelectVariantsInMultiRegions (in both DnaerysClientIT and OneKGPdMCPServerIT)
  - SelectVariantsInRegionInSamples → SelectVariantsInMultiRegionsInSamples (in DnaerysClientIT)

## Release 1.2.8
### Changed - 2026-02-08

- New methods/tools
  - computeVariantBurden
- Quarkus upgrade to 3.31.2
- Refactoring

## Release 1.2.7

### Changed - 2026-02-07
#### Prod code has been updated with method signature changes. Test updates to follow.

Method signatures in OneKGPdMCPServer and DnaerysClient were refactored to use two new records:
 - GenomicRegion(chromosome, start, end, refAllele, altAllele) — replaces individual chr/start/end/ref/alt params
 - SelectByAnnotations(afLessThan, afGreaterThan, gnomadExomeAfLessThan, gnomadExomeAfGreaterThan, gnomadGenomeAfLessThan,
   gnomadGenomeAfGreaterThan, clinSignificance, vepImpact, vepFeature, vepBiotype, vepVariantType, vepConsequences,
   alphaMissenseClass, alphaMissenseScoreLessThan, alphaMissenseScoreGreaterThan, biallelicOnly, multiallelicOnly,
   excludeMales, excludeFemales, minVariantLengthBp, maxVariantLengthBp) — replaces 19-21 individual filter params

New methods:
 - OneKGPdMCPServer.java: computeAlphaMissenseStat
 - DnaerysClient.java: computeAlphaMissenseStat, alphaMissenseStat, paramValidation

● Summary of all test changes:

  Files modified:

  1. OneKGPdMCPServerTest.java — Updated all mock setups, server method calls, and verify() calls to use the new signatures:
    - countVariantsInMultipleRegions(regions, het, hom, annotations) (4 params)
    - selectVariantsInRegion(region, het, hom, annotations, skip, limit) (6 params)
    - countSamplesWithVariants(regions, het, hom, annotations) (4 params)
    - selectSamplesWithVariants(region, het, hom, annotations) (4 params)
    - Added SelectByAnnotations import
  2. DnaerysClientTest.java — Updated composeAnnotations() calls from 19 positional params to SelectByAnnotations,
     input validation calls from expanded params to GenomicRegion + SelectByAnnotations, and disabled pagination tests.
     Added NO_ANNOTATIONS helper constant. Carefully handled the field reordering (gnomad exome/genome swap,
     clinSig/impact/biotype position changes).
  3. DnaerysClientIT.java — Updated all countVariantsInMultiRegions, selectVariantsInRegion, countVariantsInMultiRegionsInSample,
     and selectVariantsInRegionInSample calls to use SelectByAnnotations and GenomicRegion.
  4. OneKGPdMCPServerIT.java — Updated selectVariantsInRegion call to use GenomicRegion.

● Summary of all test changes:
  File: TestConstants.java
  Changes: Added GenomicRegion import + 6 region constants
  ────────────────────────────────────────
  File: DnaerysClientTest.java
  Changes: Updated 8 tests for new API signatures, updated 6 error message assertions,
  replaced testVariantLengthNormalization → testNegativeMinVariantLengthThrows, added 4 new validation tests +
  2 AlphaMissenseStat record tests, fixed testInvalidValuesFiltered → testInvalidValuesThrow and testNegativeAfNotSet →
  testNegativeAfThrows to expect exceptions
  ────────────────────────────────────────
  File: DnaerysClientIT.java
  Changes: Renamed 2 WireMock stubs, updated 12 method calls to use List<GenomicRegion>
  ────────────────────────────────────────
  File: OneKGPdMCPServerTest.java
  Changes: Updated 12 tests (mock patterns + server calls), added 4 new AlphaMissenseStat tests
  Results: 409 tests pass, 0 failures, 0 errors.

## Release 1.2.6

### Changed - 2026-01-29
#### Extending WireMock gRPC Implementation for Integration Tests

  Changes Made

  1. pom.xml - Failsafe Plugin Configuration

  Added WireMock gRPC server properties to redirect the packaged app to use the mock server:

```
  <quarkus.grpc.clients.dnaerys.host>localhost</quarkus.grpc.clients.dnaerys.host>
  <quarkus.grpc.clients.dnaerys.port>8089</quarkus.grpc.clients.dnaerys.port>
  <quarkus.grpc.clients.dnaerys.test-port>8089</quarkus.grpc.clients.dnaerys.test-port>
```

  2. DnaerysClientIT.java

  - Added @QuarkusTestResource(WireMockGrpcResource.class) annotation
  - Added @InjectWireMockGrpc and @InjectWireMockServer field injections
  - Implemented @BeforeEach setupStubs() with gRPC stubs for:
    - DatasetInfo - metadata queries
    - CountVariantsInRegion - region count queries
    - SelectVariantsInRegion - streaming variant selection
    - CountVariantsInRegionInSamples - sample-specific counts
    - SelectVariantsInRegionInSamples - sample-specific streaming
    - KinshipDuo - kinship queries
  - Added helper method generateSampleNames() to create 3202 test samples
  - Changed baseline assertions to informational logging (baselines don't apply to mocked data)
  - Added @Disabled to testPaginationEnforcement (pagination test requiring complex mocking)

  3. OneKGPdMCPServerIT.java

  - Added same @QuarkusTestResource and injection annotations
  - Implemented @BeforeEach setupStubs() with stubs for:
    - DatasetInfo
    - CountSamplesHomReference
    - KinshipDuo
    - SelectVariantsInRegion
  - Added same helper method and baseline logging changes

  Test Results

  - Tests run: 11, Failures: 0, Errors: 0, Skipped: 1
  - 10 tests pass with WireMock gRPC mocking
  - 1 test skipped (testPaginationEnforcement - streaming RPCs not supported by WireMock gRPC 0.11.0))

### Changed - 2026-01-28
#### WireMock gRPC Implementation

  Changes Made

  1. pom.xml
  - Added WireMock 3.13.2 and wiremock-grpc-extension 0.11.0 dependencies
  - Added protobuf-maven-plugin to generate dnaerys-service.dsc descriptor

  2. src/test/java/org/dnaerys/test/WireMockGrpcResource.java (new)
  - Quarkus test resource that starts WireMock gRPC server on port 8089
  - Provides @InjectWireMockGrpc and @InjectWireMockServer annotations
  - Returns config overrides for gRPC client

  3. src/test/resources/application.properties
  - Added quarkus.grpc.clients.dnaerys.test-port=8089 for early gRPC client initialization

  4. src/test/java/org/dnaerys/client/DnaerysClientTest.java
  - Added @QuarkusTestResource(WireMockGrpcResource.class) annotation
  - Converted 10 disabled tests to use WireMock stubbing:
    - KinshipInputValidationTests (5 tests)
    - GrpcErrorHandlingTests (4 tests)
    - testVariantLengthNormalization (1 test)

  5. src/test/resources/wiremock/grpc/dnaerys-service.dsc (generated)
  - Proto descriptor file for WireMock gRPC

  Test Results

  - 392 tests pass (previously 381)
  - 7 tests skipped (PaginationLogicTests - streaming RPCs not supported by WireMock gRPC 0.11.0)
  - 10 tests re-enabled from previously disabled state

### Changed - 2026-01-28
#### CDI Architecture Migration

- DnaerysClient and gRPC implementation has been refactored from manual
  singleton to CDI-managed Quarkus beans.

- Test changes:
  - Use `@Inject DnaerysClient` instead of `new DnaerysClient()`
  - gRPC stub managed by `@GrpcClient("dnaerys")`
  - Configuration in application.properties

- Removed manual singleton pattern
  - Deleted: GrpcChannel.java, TestInjectionHelper.java

- Test infrastructure updated to use CDI
  - 398 tests passing, 17 skipped (gRPC mocking limitation)
  - Integration tests provide full coverage of critical paths

## Release 1.2.4

### Changed - 2026-01-27
#### API Refactoring: Zygosity Parameter Consolidation

Consolidated 12 homozygous/heterozygous-specific methods into 6 unified methods with `selectHet` and `selectHom` boolean parameters.

**Methods Removed (12 total):**
- `countHomozygousVariantsInRegion()`
- `countHeterozygousVariantsInRegion()`
- `selectHomozygousVariantsInRegion()`
- `selectHeterozygousVariantsInRegion()`
- `countHomozygousVariantsInRegionInSample()`
- `countHeterozygousVariantsInRegionInSample()`
- `selectHomozygousVariantsInRegionInSample()`
- `selectHeterozygousVariantsInRegionInSample()`
- `countSamplesWithHomVariants()`
- `countSamplesWithHetVariants()`
- `selectSamplesWithHomVariants()`
- `selectSamplesWithHetVariants()`

**Methods Updated (6 total) - added `selectHet`, `selectHom` parameters:**
- `countVariantsInRegion(chromosome, start, end, selectHet, selectHom, ...)`
- `selectVariantsInRegion(chromosome, start, end, selectHet, selectHom, ...)`
- `countVariantsInRegionInSample(chromosome, start, end, selectHet, selectHom, sampleId, ...)`
- `selectVariantsInRegionInSample(chromosome, start, end, selectHet, selectHom, sampleId, ...)`
- `countSamplesWithVariants(chromosome, start, end, selectHet, selectHom, ...)`
- `selectSamplesWithVariants(chromosome, start, end, selectHet, selectHom, ...)`

#### Test Updates

**OneKGPdMCPServerTest.java:**
- Updated 14 test methods to include `selectHet`, `selectHom` parameters
- Replaced 2 tests (`testCountHomozygousVariantsPassesCorrectFlags`, `testCountHeterozygousVariantsPassesCorrectFlags`) with consolidated versions
- Added 3 new tests for zygosity parameter combinations:
  - `testCountVariantsInRegionHomozygousOnlyFlags` - verifies `selectHet=false, selectHom=true`
  - `testCountVariantsInRegionHeterozygousOnlyFlags` - verifies `selectHet=true, selectHom=false`
  - `testCountVariantsInRegionAllVariantsFlags` - verifies `selectHet=true, selectHom=true`

**OneKGPdMCPServerIT.java:**
- Updated `testJsonResponseStructure()` to include `selectHet`, `selectHom` parameters

### Technical Details - 2026-01-27
- Test methods removed: 2
- Test methods updated: 17
- Test methods added: 3
- Net change: +1 test method
- All 400 unit tests pass
- All 12 integration tests pass
- Total: 412 tests passing


## Release 1.2.3

### Changed - 2026-01-26
#### API Refactoring: DatasetInfo and Homozygous Reference

Refactored all test files to match new API changes in implementation:
- `SampleCounts` record replaced with `DatasetInfo` record
- `getSampleCounts()` and `variantsTotal()` replaced with unified `getDatasetInfo()`
- Inheritance model tools (`deNovoInTrio`, `hetDominantInTrio`, `homRecessiveInTrio`) removed
- New homozygous reference tools added (`countSamplesHomozygousReference`, `selectSamplesHomozygousReference`)

#### Test File Updates

**DnaerysClientTest.java:**
- Replaced `SampleCountsRecordTests` nested class with `DatasetInfoRecordTests`
  - Updated record test to verify `variantsTotal`, `samplesTotal`, `samplesMaleCount`, `samplesFemaleCount` fields
- Replaced `InheritanceModelInputValidationTests` nested class with `HomozygousReferenceInputValidationTests`
  - Added tests: `testCountHomRefInvalidChromosome`, `testCountHomRefInvalidPosition`, `testSelectHomRefInvalidChromosome`, `testSelectHomRefInvalidPosition`
- Updated `GrpcErrorHandlingTests`:
  - `testGrpcConnectionFailureThrowsException` now uses `getDatasetInfo()` instead of `getSampleCounts()`
  - `testGrpcTimeoutThrowsException` now uses `getDatasetInfo()` instead of `getSampleCounts()`

**DnaerysClientIT.java:**
- Updated `testMetadataQueries()` to use `getDatasetInfo()` API
  - Now retrieves `DatasetInfo` record and validates all fields
  - Baseline comparison uses `datasetInfo.samplesTotal()` instead of `client.getSampleCounts().total()`

**OneKGPdMCPServerTest.java:**
- Replaced `MetadataToolsTests` content:
  - Removed `testGetSampleCountsReturnsWrappedResult` and `testGetVariantsTotalReturnsWrappedResult`
  - Added `testGetDatasetInfoReturnsWrappedResult` - validates unified metadata query
- Replaced `InheritanceModelToolsTests` nested class with `HomozygousReferenceToolsTests`
  - Added tests: `testCountSamplesHomRefReturnsMap`, `testSelectSamplesHomRefReturnsMap`, `testCountSamplesHomRefInvalidChromosome`, `testCountSamplesHomRefInvalidPosition`

**OneKGPdMCPServerIT.java:**
- Updated `testMetadataTools()`:
  - Now uses `server.getDatasetInfo()` instead of `server.getSampleCounts()`
  - Validates `DatasetInfo` record fields: `samplesTotal`, `samplesFemaleCount`, `samplesMaleCount`, `variantsTotal`
- Removed inheritance model tests:
  - Removed `testDeNovoInTrio()` (INH-DN-001 to INH-DN-004)
  - Removed `testHetDominantInTrio()` (INH-HD-001 to INH-HD-003)
  - Removed `testHomRecessiveInTrio()` (INH-HR-001 to INH-HR-003)
- Added `testHomozygousReference()` (HOM-REF-001 to HOM-REF-003):
  - Tests `countSamplesHomozygousReference()` with known BRCA1 variant position
  - Includes graceful skip via `Assumptions.assumeTrue(false)` when backend method unavailable
- Updated `testJsonResponseStructure()`:
  - Now uses `selectVariantsInRegion()` instead of removed `hetDominantInTrio()`

#### Documentation Updates

**docs/TEST_SPECIFICATION.md:**
- Updated version to 1.3 (from 1.2)
- Added deprecation notice at document top
- Updated tool categories table (Section 2.1.1):
  - Metadata/Sample tools now list `getDatasetInfo`, `countSamplesHomozygousReference`, `selectSamplesHomozygousReference`
  - Inheritance Models marked with **[DEPRECATED]** for removed tools
- Updated DnaerysClient methods table (Section 2.1.2):
  - Added new methods: `getDatasetInfo()`, `countSamplesHomozygousReference()`, `selectSamplesHomozygousReference()`
  - Marked as **[DEPRECATED]**: `selectDeNovo()`, `selectHetDominant()`, `selectHomRecessive()`
- Section 5.4 Inheritance Model Integration Tests:
  - Added deprecation banner
  - Marked 5.4.1 De Novo Tests as **[DEPRECATED]** (INH-DN-001 to INH-DN-005)
  - Marked 5.4.2 Heterozygous Dominant Tests as **[DEPRECATED]** (INH-HD-001 to INH-HD-003)
  - Marked 5.4.3 Homozygous Recessive Tests as **[DEPRECATED]** (INH-HR-001 to INH-HR-003)
  - Added new Section 5.4.5 Homozygous Reference Tests (HOM-REF-001 to HOM-REF-004)
- Section 5.5.1 Unit Tests:
  - Updated MCP-001 to reference `getDatasetInfo()`
  - Added MCP-005 for homozygous reference tools
- Section 5.5.2 Integration Tests:
  - Updated MCP-INT-001 to reference `getDatasetInfo()`
  - Marked MCP-INT-003 as **[DEPRECATED]**
  - Added MCP-INT-005 for homozygous reference integration test
- Updated Phase 3 deliverables and test methods (Section 7)
- Updated Phase 3 success criteria (Section 8.1)
- Added v1.3 changes summary at document end

### Technical Details - 2026-01-26
- Test migration pattern for metadata queries:
  ```java
  // Before:
  SampleCounts counts = client.getSampleCounts();
  int total = counts.total();
  long variants = client.variantsTotal();

  // After:
  DatasetInfo info = client.getDatasetInfo();
  int total = info.samplesTotal();
  int variants = info.variantsTotal();
  ```
- Homozygous reference test includes timeout handling for backend availability
- All 399 unit tests pass
- All 11 integration tests pass (including graceful skip for unavailable backend methods)
- Total: 410 tests passing
- Test execution time unchanged

---

## Release 1.2.2

### Fixed - 2026-01-24
#### Test Fix for McpResponse Dependency Injection Refactoring
- Fixed NPE in all MCP server tests caused by McpResponse refactoring from static calls to DI

- Added `TestInjectionHelper.java` (`src/test/java/org/dnaerys/testdata/TestInjectionHelper.java`)
  - New utility class for reflection-based dependency injection in tests
  - `injectMcpResponse(OneKGPdMCPServer)` - Injects full DI chain: `ObjectMapper` → `JsonUtil` → `McpResponse` → `server.mcpResponse`
  - Enables testing without Quarkus CDI container overhead

- Updated `OneKGPdMCPServerTest.java`
  - Added import for `TestInjectionHelper`
  - Added `TestInjectionHelper.injectMcpResponse(server)` call in `@BeforeEach setUp()`

- Updated `OneKGPdMCPServerIT.java`
  - Added import for `TestInjectionHelper`
  - Added `TestInjectionHelper.injectMcpResponse(server)` call in `@BeforeAll setUp()`

### Technical Details - 2026-01-24
- Problem: McpResponse changed from static methods to instance methods with `@Inject` dependencies
  - Before: `return McpResponse.success(Map.of("count", count));`
  - After: `@Inject McpResponse mcpResponse;` then `mcpResponse.success(...)`
- Tests using `new OneKGPdMCPServer()` had null `mcpResponse` field, causing NPE in all 24 tool methods
- Solution uses reflection to inject the dependency chain without requiring Quarkus CDI
- All 28 unit tests pass after fix
- Test execution time unchanged (~7 seconds for unit tests)

---

### Changed - 2026-01-23
#### Test Refactoring for DnaerysClient Exception Handling
- Refactored all test files to work with new DnaerysClient behavior (methods now throw RuntimeException instead of catching/returning defaults)

- `DnaerysClientTest.java` - Updated 25+ tests
  - `InputValidationTests` - Tests now expect `RuntimeException` for invalid chromosome, region, sample ID
  - `InheritanceModelInputValidationTests` - Tests now expect `RuntimeException` for null/empty parent/proband IDs
  - `KinshipInputValidationTests` - Tests now expect `RuntimeException` for non-existent samples (requires mocking)
  - `GrpcErrorHandlingTests` - Tests now expect `RuntimeException` for gRPC connection failures
  - Added mock setup for tests that need gRPC responses (kinship validation, variant length normalization)
  - Removed "MT" from invalid chromosome test values (it's valid, maps to CHR_MT)

- `DnaerysClientIT.java` - Updated 1 test
  - `testSampleQuery` - Invalid sample test now handles both exception and 0-count scenarios

- `OneKGPdMCPServerTest.java` - Updated 6 tests
  - `testCountVariantsInRegionInvalidChromosome` - Now expects `ToolCallException`
  - `testSelectVariantsInRegionInvalidRegion` - Now expects `ToolCallException`
  - `testDeNovoInTrioNullParent` - Now expects `ToolCallException`
  - `ErrorHandlingTests` (3 tests) - Now expect `ToolCallException` for gRPC errors

- `OneKGPdMCPServerIT.java` - No changes needed (uses valid parameters only)

### Technical Details - 2026-01-23 (Exception Handling)
- DnaerysClient methods now throw `RuntimeException` for:
  - Invalid region coordinates (`start < 0` or `end < start`)
  - Invalid/unrecognized chromosome
  - Empty/null sample ID
  - Empty/null parent/proband IDs in inheritance methods
  - Non-existent sample IDs in kinship method
- MCP Server layer catches exceptions and converts to `ToolCallException` via `McpResponse.handle()`
- All 411 unit tests pass after refactoring
- Test execution time: ~10 seconds for full unit test suite

---

### Changed - 2026-01-23
#### MCP Tool Method Refactoring
- Refactored all 27 MCP Tool methods in `OneKGPdMCPServer.java` to return `ToolResponse` with structured content
  - Methods now use `McpResponse.success()` wrapper for consistent response format
  - Error handling uses `McpResponse.handle(e)` to throw `ToolCallException` with proper error messages
  - Affected methods: `getSampleCounts`, `getSampleIds`, `getFemaleSamplesIds`, `getMaleSamplesIds`, `getVariantsTotal`, `countVariantsInRegion`, `countHomozygousVariantsInRegion`, `countHeterozygousVariantsInRegion`, `selectVariantsInRegion`, `selectHomozygousVariantsInRegion`, `selectHeterozygousVariantsInRegion`, `countVariantsInRegionInSample`, `countHomozygousVariantsInRegionInSample`, `countHeterozygousVariantsInRegionInSample`, `selectVariantsInRegionInSample`, `selectHomozygousVariantsInRegionInSample`, `selectHeterozygousVariantsInRegionInSample`, `countSamplesWithVariants`, `countSamplesWithHomVariants`, `countSamplesWithHetVariants`, `selectSamplesWithVariants`, `selectSamplesWithHomVariants`, `selectSamplesWithHetVariants`, `deNovoInTrio`, `hetDominantInTrio`, `homRecessiveInTrio`, `getKinshipDegree`

- Added `McpResponse` utility class (`src/main/java/org/dnaerys/mcp/util/McpResponse.java`)
  - `success(Object)` - Wraps response in `ToolResponse.structuredSuccess()`
  - `handle(Throwable)` - Converts exceptions to `ToolCallException` with user-friendly messages
  - Special handling for gRPC `StatusRuntimeException` (UNAVAILABLE, NOT_FOUND)

- Updated test files to work with new `ToolResponse` return type
  - `OneKGPdMCPServerTest.java` - Extract results via `toolResponse.structuredContent()`
  - `OneKGPdMCPServerIT.java` - Extract results via `toolResponse.structuredContent()`
  - Fixed kinship tests to mock `datasetInfo` response for sample validation
  - Updated kinship null/empty sample tests to expect `ToolCallException`

### Technical Details - 2026-01-23
- Refactoring pattern applied to all MCP Tool methods:
  ```java
  public ToolResponse methodName(...) {
      try {
          return McpResponse.success(<original return value>);
      } catch (Exception e) {
          throw McpResponse.handle(e);
      }
  }
  ```
- All 31 unit tests pass after refactoring
- Integration tests compile successfully
- No breaking changes to MCP protocol - responses remain structured JSON

---

### Added - 2026-01-22
#### Unit Tests with Mocking (Phase 4)
- DnaerysClient unit tests (`DnaerysClientTest.java`) - 61 test cases
  - `AnnotationBuildingTests` (11 tests) - Filter annotation composition for AF, impact, consequence, clinSig
  - `InputValidationTests` (15 tests) - Region validation, frequency bounds, allele format
  - `InheritanceModelInputValidationTests` (14 tests) - Sample ID validation for de novo, het dominant, hom recessive
  - `KinshipInputValidationTests` (6 tests) - Sample pair validation for kinship queries
  - `GrpcErrorHandlingTests` (4 tests) - gRPC NOT_FOUND/UNAVAILABLE error mapping
  - `PaginationLogicTests` (11 tests) - MAX_RETURNED_ITEMS (50) enforcement

- OneKGPdMCPServer unit tests (`OneKGPdMCPServerTest.java`) - 31 test cases
  - `MetadataToolsTests` (5 tests) - getSampleCounts, getVariantsTotal, getSampleIds
  - `VariantCountToolsTests` (4 tests) - countVariantsInRegion with filters
  - `VariantSelectToolsTests` (2 tests) - selectVariantsInRegion response mapping
  - `SampleToolsTests` (4 tests) - Sample-specific variant queries
  - `ParameterPassthroughTests` (3 tests) - Filter parameters passed to client correctly
  - `InheritanceModelToolsTests` (5 tests) - De novo, het dominant, hom recessive delegation
  - `KinshipToolsTests` (5 tests) - Kinship degree calculation and KinshipResult format
  - `ErrorHandlingTests` (3 tests) - gRPC exceptions propagated to MCP layer

### Technical Details - 2026-01-22 (Phase 4)
- Unit tests use Mockito mockStatic for GrpcChannel singleton mocking
- No network access required - all gRPC calls mocked
- Test execution time: ~1.6 seconds for 92 unit tests
- Total unit tests: 407 (314 mapper + 61 DnaerysClientTest + 31 OneKGPdMCPServerTest + 1 existing)
- Total tests: 419 (407 unit + 12 integration)
- Zero failures, zero errors
- All 4 phases complete

---

### Added - 2026-01-22
#### MCP Tool Integration Tests (Phase 3)
- OneKGPdMCPServer integration tests (`OneKGPdMCPServerIT.java`) - 7 test methods
  - `testMetadataTools()` - getSampleCounts validation (3202 samples) (MCP-INT-001)
  - `testVariantQueryTools()` - getSampleIds, getFemaleSamplesIds, getMaleSamplesIds (MCP-INT-002)
  - `testDeNovoInTrio()` - De novo inheritance in CFTR region (INH-DN-001 to INH-DN-004)
  - `testHetDominantInTrio()` - Heterozygous dominant inheritance (INH-HD-001 to INH-HD-003)
  - `testHomRecessiveInTrio()` - Homozygous recessive inheritance (INH-HR-001 to INH-HR-003)
  - `testKinship()` - Kinship degree calculation (INH-KIN-001 to INH-KIN-004)
  - `testJsonResponseStructure()` - VariantView JSON structure validation

- Kinship validation results:
  - Parent-child (HG00403↔HG00405): FIRST_DEGREE
  - Unrelated (HG00406↔HG00403): UNRELATED
  - Parent pair (HG00403↔HG00404): UNRELATED

### Technical Details - 2026-01-22 (Phase 3)
- Integration tests run against live db.dnaerys.org:80 (plain gRPC)
- Test execution time: ~25 seconds for 7 MCP integration tests
- Total integration tests: 12 (5 DnaerysClientIT + 7 OneKGPdMCPServerIT)
- Total tests: 327 (315 unit + 12 integration)
- Zero failures, zero errors
- Full suite execution time: ~63 seconds

---

### Added - 2026-01-22
#### Integration Tests (Phase 2)
- DnaerysClient integration tests (`DnaerysClientIT.java`) - 5 test methods
  - `testMetadataQueries()` - Sample counts (3202), variant totals (138M+) (CLI-INT-001 to CLI-INT-007)
  - `testRegionQuery()` - BRCA1 region queries with filters (CLI-INT-010 to CLI-INT-015)
  - `testPaginationEnforcement()` - MAX_RETURNED_ITEMS (50) limit validation (CLI-INT-020 to CLI-INT-023)
  - `testFilterCombinations()` - AF + impact + consequence combined filtering
  - `testSampleQuery()` - Per-sample variant queries using HG00405 (CLI-INT-030 to CLI-INT-034)

- Test baseline management system
  - `TestBaselines.java` - Utility for baseline comparison with configurable thresholds (0.5% warn, 1% fail)
  - `test-baselines.properties` - Auto-generated baselines from first test run:
    - `total.samples=3202`, `total.variants=138044723`
    - `brca1.total.variants=5573`, `brca1.high.impact=8`, `brca1.pathogenic=3`
    - `tp53.total.variants=1206`, `tp53.missense.variants=26`
    - `sample.hg00405.brca1.count=30`
  - Baseline update mode: `./mvnw verify -DskipITs=false -DupdateBaseline=true`

### Technical Details - 2026-01-22
- Integration tests run against live db.dnaerys.org:80 (plain gRPC)
- Test execution time: ~1.6 seconds for all 5 integration tests
- Total tests: 320 (315 unit + 5 integration)
- Zero failures, zero errors
- Pre-flight connectivity check validated

---

### Added - 2026-01-15
#### Test Infrastructure (Phase 1)
- Entity mapper unit tests for all 9 mapper classes (314 test cases total)
  - `ImpactMapperTest` - 24 test cases covering normalization, case handling, and edge cases (IMP-001 to IMP-010)
  - `BiotypeMapperTest` - 41 test cases for 47 biotype values including RNA types, IG/TR genes (BIO-001 to BIO-007)
  - `AlphaMissenseMapperTest` - 27 test cases with AM_ prefix handling (AM-001 to AM-006)
  - `ConsequencesMapperTest` - 57 test cases for 41 consequence types (CON-001 to CON-007)
  - `ClinSigMapperTest` - 37 test cases for 19 clinical significance values
  - `FeatureTypeMapperTest` - 24 test cases for 3 feature types (TRANSCRIPT, REGULATORYFEATURE, MOTIFFEATURE)
  - `VariantTypeMapperTest` - 52 test cases for 34 variant types including SVs
  - `SIFTMapperTest` - 23 test cases for 2 SIFT predictions (TOLERATED, DELETERIOUS)
  - `PolyPhenMapperTest` - 29 test cases for 4 PolyPhen predictions

- Test infrastructure setup
  - `TestConstants.java` - Pre-configured test data with:
    - Dataset constants (3202 samples, 80M+ variants, MAX_RETURNED_ITEMS=100)
    - Genomic regions (BRCA1, TP53, CFTR, HBB, sparse, dense)
    - Sample IDs (SAMPLE_FEMALE=HG00405, SAMPLE_MALE=HG00403, SAMPLE_GENERAL=HG00404)
    - Trio configurations for De Novo, Het Dominant, Hom Recessive inheritance
    - Kinship pairs for parent-child and unrelated tests
  - `application.properties` (test resources) - Test configuration with logging, gRPC settings

- Maven build configuration
  - `skipITs` property (default: true) for test separation
  - Surefire plugin configuration (excludes *IT.java, *IntegrationTest.java)
  - Failsafe plugin configuration (includes *IT.java, *IntegrationTest.java, skipITs=${skipITs})
  - Test dependencies: quarkus-junit5-mockito, assertj-core 3.24.2

### Changed - 2026-01-15
- `pom.xml` - Added test dependencies and plugin configurations for two-tier test architecture

### Technical Details
- All Phase 1 tests run offline (no network required)
- Test execution time: ~1.4 seconds (mapper tests only), ~5 seconds (full suite with Quarkus)
- Total tests: 315 (314 mapper tests + 1 existing GreetingResourceTest)
- Zero failures, zero errors
- Follows specification TEST_SPECIFICATION.md v1.2
- Integration tests properly skipped by default (`./mvnw verify` shows "Tests are skipped")

---
The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).