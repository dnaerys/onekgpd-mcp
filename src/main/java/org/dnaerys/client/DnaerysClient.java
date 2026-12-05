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

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.dnaerys.client.entity.*;
import org.dnaerys.cluster.grpc.DnaerysServiceGrpc;
import org.dnaerys.cluster.grpc.*;

import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.ApplicationScoped;
import io.quarkus.grpc.GrpcClient;
import org.dnaerys.mcp.OneKGPdMCPServer.SelectByAnnotations;
import org.dnaerys.mcp.OneKGPdMCPServer.GenomicRegion;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

@ApplicationScoped
public class DnaerysClient {

    private static final Logger LOG = Logger.getLogger(DnaerysClient.class);
    private static final String DATASETID = "2026-10-10-variants-138044723-samples-3202";

    @GrpcClient("dnaerys")
    DnaerysServiceGrpc.DnaerysServiceBlockingStub blockingStub;

    @ConfigProperty(name = "quarkus.grpc.clients.dnaerys.host")
    String host;

    @ConfigProperty(name = "quarkus.grpc.clients.dnaerys.port")
    int port;

    @PostConstruct
    void init() {
        LOG.infof("gRPC client initialized. Connecting to: %s:%d", host, port);
    }

    private static final Integer MAX_RETURNED_ITEMS = 50;
    private static final Integer MAX_RECEIVED_ITEMS = 5000;
    private static final Integer TOTAL_SAMPLES = 3202;

    public enum Gender { MALE, FEMALE, BOTH }

    public record DatasetInfo(int variantsTotal, int samplesTotal, int samplesMaleCount, int samplesFemaleCount, String datasetId) {}
    public record VariantsInSample(String sample, List<Variant> variants) {}

    public record AlphaMissenseAvg(double alphaMissenseMean, double alphaMissenseDeviation, int variantCount) {}
    public record VariantBurden(String histogram, String highestBurdenSamples, String secondHighestBurdenSamples) {}

    Annotations composeAnnotations(SelectByAnnotations sbn) {
        if (sbn == null) return Annotations.getDefaultInstance();

        Annotations.Builder builder = Annotations.newBuilder();

        if (sbn.afLessThan() != null && sbn.afLessThan() > 0) {
            builder.setAfLt(sbn.afLessThan());
        } else if (sbn.afLessThan() != null && sbn.afLessThan() < 0) {
            throw new RuntimeException("Invalid parameter: " + sbn.afLessThan());
        }

        if (sbn.afGreaterThan() != null && sbn.afGreaterThan() > 0) {
            builder.setAfGt(sbn.afGreaterThan());
        } else if (sbn.afGreaterThan() != null && sbn.afGreaterThan() < 0) {
            throw new RuntimeException("Invalid parameter: " + sbn.afGreaterThan());
        }

        if (sbn.gnomadGenomeAfLessThan() != null && sbn.gnomadGenomeAfLessThan() > 0) {
            builder.setGnomadGenomesAfLt(sbn.gnomadGenomeAfLessThan());
        } else if (sbn.gnomadGenomeAfLessThan() != null && sbn.gnomadGenomeAfLessThan() < 0) {
            throw new RuntimeException("Invalid parameter: " + sbn.gnomadGenomeAfLessThan());
        }

        if (sbn.gnomadGenomeAfGreaterThan() != null && sbn.gnomadGenomeAfGreaterThan() > 0) {
            builder.setGnomadGenomesAfGt(sbn.gnomadGenomeAfGreaterThan());
        } else if (sbn.gnomadGenomeAfGreaterThan() != null && sbn.gnomadGenomeAfGreaterThan() < 0) {
            throw new RuntimeException("Invalid parameter: " + sbn.gnomadGenomeAfGreaterThan());
        }

        if (sbn.gnomadExomeAfLessThan() != null && sbn.gnomadExomeAfLessThan() > 0) {
            builder.setGnomadExomesAfLt(sbn.gnomadExomeAfLessThan());
        } else if (sbn.gnomadExomeAfLessThan() != null && sbn.gnomadExomeAfLessThan() < 0) {
            throw new RuntimeException("Invalid parameter: " + sbn.gnomadExomeAfLessThan());
        }

        if (sbn.gnomadExomeAfGreaterThan() != null && sbn.gnomadExomeAfGreaterThan() > 0) {
            builder.setGnomadExomesAfGt(sbn.gnomadExomeAfGreaterThan());
        } else if (sbn.gnomadExomeAfGreaterThan() != null && sbn.gnomadExomeAfGreaterThan() < 0) {
            throw new RuntimeException("Invalid parameter: " + sbn.gnomadExomeAfGreaterThan());
        }

        if (sbn.vepImpact() != null && !sbn.vepImpact().isEmpty()) {
            for (String token : sbn.vepImpact().split(",")) {
                Impact element = ImpactMapper.fromString(token);
                if (element != Impact.UNRECOGNIZED) {
                    builder.addImpact(element);
                } else {
                    throw new RuntimeException("Invalid parameter: " + token);
                }
            }
        }

        if (sbn.vepBiotype() != null && !sbn.vepBiotype().isEmpty()) {
            for (String token : sbn.vepBiotype().split(",")) {
                BioType element = BiotypeMapper.fromString(token);
                if (element != BioType.UNRECOGNIZED) {
                    builder.addBioType(element);
                } else {
                    throw new RuntimeException("Invalid parameter: " + token);
                }
            }
        }

        if (sbn.vepFeature() != null && !sbn.vepFeature().isEmpty()) {
            for (String token : sbn.vepFeature().split(",")) {
                FeatureType element = FeatureTypeMapper.fromString(token);
                if (element != FeatureType.UNRECOGNIZED) {
                    builder.addFeatureType(element);
                } else {
                    throw new RuntimeException("Invalid parameter: " + token);
                }
            }
        }

        if (sbn.vepVariantType() != null && !sbn.vepVariantType().isEmpty()) {
            for (String token : sbn.vepVariantType().split(",")) {
                VariantType element = VariantTypeMapper.fromString(token);
                if (element != VariantType.UNRECOGNIZED) {
                    builder.addVariantType(element);
                } else {
                    throw new RuntimeException("Invalid parameter: " + token);
                }
            }
        }

        if (sbn.vepConsequences() != null && !sbn.vepConsequences().isEmpty()) {
            for (String token : sbn.vepConsequences().split(",")) {
                Consequence element = ConsequencesMapper.fromString(token);
                if (element != Consequence.UNRECOGNIZED) {
                    builder.addConsequence(element);
                } else {
                    throw new RuntimeException("Invalid parameter: " + token);
                }
            }
        }

        if (sbn.clinSignificance() != null && !sbn.clinSignificance().isEmpty()) {
            for (String token : sbn.clinSignificance().split(",")) {
                ClinSignificance element = ClinSigMapper.fromString(token);
                if (element != ClinSignificance.UNRECOGNIZED) {
                    builder.addClinsgn(element);
                } else {
                    throw new RuntimeException("Invalid parameter: " + token);
                }
            }
        }

        if (sbn.alphaMissenseClass() != null && !sbn.alphaMissenseClass().isEmpty()) {
            for (String token : sbn.alphaMissenseClass().split(",")) {
                AlphaMissense element = AlphaMissenseMapper.fromString(token);
                if (element != AlphaMissense.UNRECOGNIZED) {
                    builder.addAmClass(element);
                } else {
                    throw new RuntimeException("Invalid parameter: " + token);
                }
            }
        }

        if (sbn.alphaMissenseScoreLessThan() != null && sbn.alphaMissenseScoreLessThan() > 0) {
            builder.setAmScoreLt(sbn.alphaMissenseScoreLessThan());
        } else if (sbn.alphaMissenseScoreLessThan() != null && sbn.alphaMissenseScoreLessThan() < 0) {
            throw new RuntimeException("Invalid parameter: " + sbn.alphaMissenseScoreLessThan());
        }

        if (sbn.alphaMissenseScoreGreaterThan() != null && sbn.alphaMissenseScoreGreaterThan() > 0) {
            builder.setAmScoreGt(sbn.alphaMissenseScoreGreaterThan());
        } else if (sbn.alphaMissenseScoreGreaterThan() != null && sbn.alphaMissenseScoreGreaterThan() < 0) {
            throw new RuntimeException("Invalid parameter: " + sbn.alphaMissenseScoreGreaterThan());
        }

        if (sbn.biallelicOnly() != null && sbn.biallelicOnly()) {
            builder.setBiallelicOnly(sbn.biallelicOnly());
        }

        if (sbn.multiallelicOnly() != null && sbn.multiallelicOnly()) {
            builder.setMultiallelicOnly(sbn.multiallelicOnly());
        }

        if (sbn.excludeMales() != null && sbn.excludeMales()) {
            builder.setExcludeMales(sbn.excludeMales());
        }

        if (sbn.excludeFemales() != null && sbn.excludeFemales()) {
            builder.setExcludeFemales(sbn.excludeFemales());
        }

        return builder.build();
    }

    public DatasetInfo getDatasetInfo() {
        DatasetInfoRequest request = DatasetInfoRequest.newBuilder()
            .setReturnSamplesNames(false)
            .build();
        DatasetInfoResponse response = blockingStub.datasetInfo(request);
        return new DatasetInfo(
            response.getVariantsTotal(),
            response.getSamplesTotal(),
            response.getMalesTotal(),
            response.getFemalesTotal(),
            DATASETID
        );
    }

    public List<String> getSampleIds(Gender gender) {
        DatasetInfoRequest request = DatasetInfoRequest.newBuilder()
            .setReturnSamplesNames(true)
            .build();

        DatasetInfoResponse response = blockingStub.datasetInfo(request);
        List<org.dnaerys.cluster.grpc.Cohort> cohorts = response.getCohortsList();

        return cohorts.stream()
            .flatMap(c -> switch (gender) {
                case FEMALE -> c.getFemaleSamplesNamesList().stream();
                case MALE   -> c.getMaleSamplesNamesList().stream();
                case BOTH   -> Stream.concat(
                    c.getFemaleSamplesNamesList().stream(),
                    c.getMaleSamplesNamesList().stream());
            })
            .toList();
    }

    public int countVariants(List<GenomicRegion> regions, boolean selectHom, boolean selectHet,
                             SelectByAnnotations sbn) {
        paramValidation(regions, sbn);
        Annotations annotations = composeAnnotations(sbn);

        var builder = CountAllelesInMultiRegionsRequest.newBuilder();

        regions.forEach(r -> {
            builder.addChr(ContigsMapping.contigName2GrpcChr(r.chromosome()));
            builder.addStart(r.start());
            builder.addEnd(r.end());
            builder.addRef(r.refAllele() == null ? "" : r.refAllele());
            builder.addAlt(r.altAllele() == null ? "" : r.altAllele());
        });

        if (sbn != null && sbn.minVariantLengthBp() != null) builder.setVariantMinLength(sbn.minVariantLengthBp());
        if (sbn != null && sbn.maxVariantLengthBp() != null) builder.setVariantMaxLength(sbn.maxVariantLengthBp());

        CountAllelesInMultiRegionsRequest request = builder
            .setAssembly(RefAssembly.GRCh38)
            .setHom(selectHom)
            .setHet(selectHet)
            .setAnn(annotations)
            .build();

        return (int) blockingStub.countVariantsInMultiRegions(request).getCount();
    }

    public List<Variant> selectVariants(List<GenomicRegion> regions, boolean selectHom, boolean selectHet,
                                        SelectByAnnotations sbn, Integer skip, Integer limit) {
        paramValidation(regions, sbn, skip, limit);
        Annotations annotations = composeAnnotations(sbn);

        var builder = AllelesInMultiRegionsRequest.newBuilder();

        regions.forEach(r -> {
            builder.addChr(ContigsMapping.contigName2GrpcChr(r.chromosome()));
            builder.addStart(r.start());
            builder.addEnd(r.end());
            builder.addRef(r.refAllele() == null ? "" : r.refAllele());
            builder.addAlt(r.altAllele() == null ? "" : r.altAllele());
        });

        if (sbn != null && sbn.minVariantLengthBp() != null) builder.setVariantMinLength(sbn.minVariantLengthBp());
        if (sbn != null && sbn.maxVariantLengthBp() != null) builder.setVariantMaxLength(sbn.maxVariantLengthBp());
        if (skip != null) builder.setSkip(skip);
        if (limit != null) {
            builder.setLimit(limit);
        } else {
            builder.setLimit(MAX_RETURNED_ITEMS);
        }

        AllelesInMultiRegionsRequest request = builder
            .setAssembly(RefAssembly.GRCh38)
            .setHom(selectHom)
            .setHet(selectHet)
            .setAnn(annotations)
            .build();

        Set<Variant> results = new HashSet<>();
        Iterator<AllelesResponse> responseStream = blockingStub.selectVariantsInMultiRegions(request);

        while (responseStream.hasNext()) {
            results.addAll(responseStream.next().getVariantsList());
        }

        // the nodes' replies arrive in no guaranteed order: return them in genomic order
        return ResultOrder.genomic(results);
    }

    public int countVariantsInSamples(List<GenomicRegion> regions, List<String> samples, boolean selectHom,
                                      boolean selectHet, SelectByAnnotations sbn) {
        return countVariantsInSamples(regions, samples, selectHom, selectHet, sbn, true);
    }

    public int countVariantsInSamples(List<GenomicRegion> regions, List<String> samples, boolean selectHom,
                                      boolean selectHet, SelectByAnnotations sbn, boolean validateParameters) {
        if (validateParameters) {
            if (samples == null || samples.isEmpty()) {
                throw new RuntimeException("Samples ID must not be empty");
            } else {
                List<String> allSamples = getSampleIds(DnaerysClient.Gender.BOTH);
                for (String sample : samples) {
                    if (!allSamples.contains(sample)) {
                        throw new RuntimeException(String.format(
                            "Invalid parameter: sample '%s' does not exist", sample));
                    }
                }
                paramValidation(regions, sbn);
            }
        }

        Annotations annotations = composeAnnotations(sbn);

        var builder = CountAllelesInMultiRegionsInSamplesRequest.newBuilder();

        regions.forEach(r -> {
            builder.addChr(ContigsMapping.contigName2GrpcChr(r.chromosome()));
            builder.addStart(r.start());
            builder.addEnd(r.end());
            builder.addRef(r.refAllele() == null ? "" : r.refAllele());
            builder.addAlt(r.altAllele() == null ? "" : r.altAllele());
        });

        samples.forEach(sample -> {
            builder.addSamples(sample);
        });

        if (sbn != null && sbn.minVariantLengthBp() != null) builder.setVariantMinLength(sbn.minVariantLengthBp());
        if (sbn != null && sbn.maxVariantLengthBp() != null) builder.setVariantMaxLength(sbn.maxVariantLengthBp());

        CountAllelesInMultiRegionsInSamplesRequest request = builder
            .setAssembly(RefAssembly.GRCh38)
            .setHom(selectHom)
            .setHet(selectHet)
            .setAnn(annotations)
            .build();

        return (int) blockingStub.countVariantsInMultiRegionsInSamples(request).getCount();
    }

    /**
     * Variants per sample: samples in sample-ID order (a {@link SortedMap}), each sample's variants in genomic
     * order (see {@link ResultOrder}).
     */
    public SortedMap<String, List<Variant>> selectVariantsInSamples(
            List<GenomicRegion> regions, List<String> samples, boolean selectHom,
            boolean selectHet, SelectByAnnotations sbn, Integer skip, Integer limit) {
        if (samples == null || samples.isEmpty()) {
            throw new RuntimeException("Samples ID must not be empty");
        } else {
            List<String> allSamples = getSampleIds(DnaerysClient.Gender.BOTH);
            for (String sample : samples) {
                if (!allSamples.contains(sample)) {
                    throw new RuntimeException(String.format(
                        "Invalid parameter: sample '%s' does not exist", sample));
                }
            }
        }

        paramValidation(regions, sbn, skip, limit);
        Annotations annotations = composeAnnotations(sbn);

        SortedMap<String, List<Variant>> variantsInSamples = new TreeMap<>(ResultOrder.SAMPLE_ID);

        for (String sample : samples) {
            var builder = AllelesInMultiRegionsInSamplesRequest.newBuilder();

            regions.forEach(r -> {
                builder.addChr(ContigsMapping.contigName2GrpcChr(r.chromosome()));
                builder.addStart(r.start());
                builder.addEnd(r.end());
                builder.addRef(r.refAllele() == null ? "" : r.refAllele());
                builder.addAlt(r.altAllele() == null ? "" : r.altAllele());
            });

            if (sbn != null && sbn.minVariantLengthBp() != null) builder.setVariantMinLength(sbn.minVariantLengthBp());
            if (sbn != null && sbn.maxVariantLengthBp() != null) builder.setVariantMaxLength(sbn.maxVariantLengthBp());
            if (skip != null) builder.setSkip(skip);
            if (limit != null) {
                builder.setLimit(limit);
            } else {
                builder.setLimit(MAX_RETURNED_ITEMS);
            }

            AllelesInMultiRegionsInSamplesRequest request = builder
                .setAssembly(RefAssembly.GRCh38)
                .setHom(selectHom)
                .setHet(selectHet)
                .addSamples(sample)
                .setAnn(annotations)
                .build();

            Set<Variant> results = new HashSet<>();
            Iterator<AllelesResponse> responseStream = blockingStub.selectVariantsInMultiRegionsInSamples(request);

            while (responseStream.hasNext()) {
                results.addAll(responseStream.next().getVariantsList());
            }
            variantsInSamples.put(sample, ResultOrder.genomic(results));
        }

        return variantsInSamples;
    }

    public int countSamples(List<GenomicRegion> regions, boolean selectHom, boolean selectHet,
                            SelectByAnnotations sbn) {
        paramValidation(regions, sbn);
        Annotations annotations = composeAnnotations(sbn);

        var builder = SamplesInMultiRegionsRequest.newBuilder();

        regions.forEach(r -> {
            builder.addChr(ContigsMapping.contigName2GrpcChr(r.chromosome()));
            builder.addStart(r.start());
            builder.addEnd(r.end());
            builder.addRef(r.refAllele() == null ? "" : r.refAllele());
            builder.addAlt(r.altAllele() == null ? "" : r.altAllele());
        });

        if (sbn != null && sbn.minVariantLengthBp() != null) builder.setVariantMinLength(sbn.minVariantLengthBp());
        if (sbn != null && sbn.maxVariantLengthBp() != null) builder.setVariantMaxLength(sbn.maxVariantLengthBp());

        SamplesInMultiRegionsRequest request = builder
            .setAssembly(RefAssembly.GRCh38)
            .setHom(selectHom)
            .setHet(selectHet)
            .setAnn(annotations)
            .build();

        return blockingStub.countSamplesInMultiRegions(request).getCount();
    }

    public List<String> selectSamples(List<GenomicRegion> regions, boolean selectHom, boolean selectHet,
                                      SelectByAnnotations sbn) {
        paramValidation(regions, sbn);
        Annotations annotations = composeAnnotations(sbn);

        var builder = SamplesInMultiRegionsRequest.newBuilder();

        regions.forEach(r -> {
            builder.addChr(ContigsMapping.contigName2GrpcChr(r.chromosome()));
            builder.addStart(r.start());
            builder.addEnd(r.end());
            builder.addRef(r.refAllele() == null ? "" : r.refAllele());
            builder.addAlt(r.altAllele() == null ? "" : r.altAllele());
        });

        if (sbn != null && sbn.minVariantLengthBp() != null) builder.setVariantMinLength(sbn.minVariantLengthBp());
        if (sbn != null && sbn.maxVariantLengthBp() != null) builder.setVariantMaxLength(sbn.maxVariantLengthBp());

        SamplesInMultiRegionsRequest request = builder
            .setAssembly(RefAssembly.GRCh38)
            .setHom(selectHom)
            .setHet(selectHet)
            .setAnn(annotations)
            .build();

        // merged from several nodes: sample-ID order, so local paging over the list is stable
        return ResultOrder.sampleIds(blockingStub.selectSamplesInMultiRegions(request).getSamplesList());
    }

    public int countSamplesHomozygousReference(String chromosome, int position) {
        Chromosome chr = ContigsMapping.contigName2GrpcChr(chromosome);
        if (chr.equals(Chromosome.UNRECOGNIZED))
            throw new RuntimeException("Invalid Chromosome");

        if (position <= 0)
            throw new RuntimeException("Invalid parameter: 'position' must be >= 0");

        SamplesHomRefRequest request = SamplesHomRefRequest.newBuilder()
            .setAssembly(RefAssembly.GRCh38)
            .setChr(chr)
            .setPosition(position)
            .build();

        return blockingStub.countSamplesHomReference(request).getCount();
    }

    public List<String> selectSamplesHomozygousReference(String chromosome, int position) {
        Chromosome chr = ContigsMapping.contigName2GrpcChr(chromosome);
        if (chr.equals(Chromosome.UNRECOGNIZED))
            throw new RuntimeException("Invalid Chromosome");

        if (position <= 0)
            throw new RuntimeException("Invalid parameter: 'position' must be >= 0");

        SamplesHomRefRequest request = SamplesHomRefRequest.newBuilder()
            .setAssembly(RefAssembly.GRCh38)
            .setChr(chr)
            .setPosition(position)
            .build();

        return ResultOrder.sampleIds(blockingStub.selectSamplesHomReference(request).getSamplesList());
    }

    public AlphaMissenseAvg computeAlphaMissenseAvg(List<GenomicRegion> regions) {
        // count vars
        boolean selectHom = true;
        boolean selectHet = true;
        SelectByAnnotations sbn = SelectByAnnotations.withAlphaMissenseScore(42f);

        int amTotal = countVariants(regions, selectHom, selectHet, sbn);
        if (amTotal > MAX_RECEIVED_ITEMS) {
            throw new RuntimeException(String.format(
                "Total number of selected variants exceeds %s. Try to reduce the number of regions or ranges.",
                MAX_RECEIVED_ITEMS));
        }

        Annotations annotations = composeAnnotations(sbn);

        // collect vars
        int pageNumber = 0;
        final int pageSize = 100;
        int lastSize = 0;
        boolean keepGoing = true;
        Set<Variant> results = new HashSet<>((int)amTotal);

        while (keepGoing) {
            int skip = pageNumber * pageSize;

            var builder = AllelesInMultiRegionsRequest.newBuilder();
            regions.forEach(r -> {
                builder.addChr(ContigsMapping.contigName2GrpcChr(r.chromosome()));
                builder.addStart(r.start());
                builder.addEnd(r.end());
                builder.addRef(r.refAllele() == null ? "" : r.refAllele());
                builder.addAlt(r.altAllele() == null ? "" : r.altAllele());
            });

            AllelesInMultiRegionsRequest request = builder
                .setAssembly(RefAssembly.GRCh38)
                .setHom(selectHom)
                .setHet(selectHet)
                .setAnn(annotations)
                .setSkip(skip)
                .setLimit(pageSize)
                .build();

            Iterator<AllelesResponse> responseStream = blockingStub.selectVariantsInMultiRegions(request);

            while (responseStream.hasNext()) {
                // somehow responseStream returns duplicated elements, hence Set
                results.addAll(responseStream.next().getVariantsList());
            }

            if (results.size() > lastSize) {
                lastSize = results.size();
            } else {
                keepGoing = false; // no new variants in the last query --> we've retrieved all variants from all nodes
                if (lastSize > amTotal) {
                    LOG.errorf("Internal data inconsistency. Counted AM vars: %d, retrieved AM vars: %d", amTotal, lastSize);
                }
            }
            pageNumber++;
        }

        // floating-point sums depend on the order of the terms: sum in genomic order, never in arrival order
        return alphaMissenseAvg(ResultOrder.genomic(results));
    }

    AlphaMissenseAvg alphaMissenseAvg(List<Variant> variants) {
        if (variants.isEmpty()) {
            return new AlphaMissenseAvg(0d, 0d, 0);
        }

        // Calculate mean
        int count = 0;
        double sum = 0.0;

        for (Variant variant : variants) {
            sum += variant.getAmScore();
            count++;
        }

        double mean = sum / count;

        // Calculate sum of squared differences
        double sumSquaredDiff = 0.0;

        for (Variant variant : variants) {
            double diff = variant.getAmScore() - mean;
            sumSquaredDiff += diff * diff;
        }

        // Population standard deviation
        double variance = sumSquaredDiff / count;
        double stdDev = Math.sqrt(variance);

        return new AlphaMissenseAvg(mean, stdDev, count);
    }

    public VariantBurden computeVariantBurden(List<GenomicRegion> regions, List<String> samples,
                                              Boolean selectHom, Boolean selectHet, SelectByAnnotations sbn) {
        Instant startTimestamp = Instant.now();
        Integer zeroVarSamples = 0;

        paramValidation(regions, sbn);

        // null = the whole cohort; an empty list is a caller error, never a silent cohort-wide query
        if (samples != null && samples.isEmpty()) {
            throw new RuntimeException(
                "Invalid parameter: 'samples' is empty. Pass null to compute the burden over all samples.");
        }
        if (samples == null) {
            // All samples in the dataset with matching variants
            samples = selectSamples(regions, selectHom, selectHet, sbn);
            zeroVarSamples = TOTAL_SAMPLES - samples.size();
        } else {
            // Parameters validation
            List<String> allSamples = getSampleIds(DnaerysClient.Gender.BOTH);
            for (String sample : samples) {
                if (!allSamples.contains(sample)) {
                    throw new RuntimeException(String.format(
                        "Invalid parameter: sample '%s' does not exist", sample));
                }
            }
        }

        // Calculate variant burden for each sample
        // sample-ID order, so the highest/second-highest sample lists come out in sample-ID order
        Map<String, Integer> sampleBurdens = new TreeMap<>(ResultOrder.SAMPLE_ID);

        for (String sample : samples) {
            int variantCount = countVariantsInSamples(regions, List.of(sample), selectHom, selectHet, sbn, false);
            sampleBurdens.put(sample, variantCount);
        }

        // Generate histogram of variant counts
        String histogram = generateHistogram(sampleBurdens, zeroVarSamples);

        // Find samples with highest and second-highest burden
        String highestBurdenSamplesJson = "";
        String secondHighestBurdenSamplesJson = "";

        if (!sampleBurdens.isEmpty()) {
            List<Integer> sortedUniqueBurdens = sampleBurdens.values().stream()
                .distinct()
                .sorted(Collections.reverseOrder())
                .collect(Collectors.toList());

            if (!sortedUniqueBurdens.isEmpty()) {
                int highestBurden = sortedUniqueBurdens.get(0);

                List<String> highestBurdenSamples = new ArrayList<>();
                for (Map.Entry<String, Integer> entry : sampleBurdens.entrySet()) {
                    if (entry.getValue() == highestBurden) {
                        highestBurdenSamples.add(entry.getKey());
                    }
                }
                highestBurdenSamplesJson = createBurdenSamplesJson(highestBurden, highestBurdenSamples);

                if (sortedUniqueBurdens.size() > 1) {
                    int secondHighestBurden = sortedUniqueBurdens.get(1);
                    List<String> secondHighestBurdenSamples = new ArrayList<>();
                    for (Map.Entry<String, Integer> entry : sampleBurdens.entrySet()) {
                        if (entry.getValue() == secondHighestBurden) {
                            secondHighestBurdenSamples.add(entry.getKey());
                        }
                    }
                    secondHighestBurdenSamplesJson = createBurdenSamplesJson(secondHighestBurden, secondHighestBurdenSamples);
                }
            }
        }

        Instant endTimestamp = Instant.now();
        Duration timeElapsed = Duration.between(startTimestamp, endTimestamp);
        LOG.debugf("VariantBurden duration: %s ms", timeElapsed.toMillis());

        return new VariantBurden(histogram, highestBurdenSamplesJson, secondHighestBurdenSamplesJson);
    }

    private String generateHistogram(Map<String, Integer> sampleBurdens, Integer zeroVarSamples) {
        // Count frequency of each burden value
        Map<Integer, Integer> burdenFrequency = new HashMap<>(); // Map(variantBurden, sampleCount)
        burdenFrequency.put(0, zeroVarSamples);
        for (Integer burden : sampleBurdens.values()) {
            burdenFrequency.merge(burden, 1, Integer::sum);
        }

        // Format as JSON array string
        StringBuilder histogram = new StringBuilder();
        histogram.append("[");

        List<Integer> sortedBurdens = burdenFrequency.keySet().stream()
            .sorted()
            .collect(Collectors.toList());

        for (int i = 0; i < sortedBurdens.size(); i++) {
            Integer burden = sortedBurdens.get(i);
            Integer frequency = burdenFrequency.get(burden);
            if (i > 0) {
                histogram.append(",");
            }
            histogram
                .append("{\"variantCount\":\"").append(burden)
                .append("\",\"samples\":\"").append(frequency).append("\"}");
        }

        histogram.append("]");
        return histogram.toString();
    }

    private String createBurdenSamplesJson(int variantCount, List<String> samples) {
        StringBuilder json = new StringBuilder();
        json.append("{\"variantCount\":\"").append(variantCount).append("\",\"samples\":[");

        for (int i = 0; i < samples.size(); i++) {
            if (i > 0) {
                json.append(",");
            }
            json.append("\"").append(samples.get(i)).append("\"");
        }

        json.append("]}");
        return json.toString();
    }

    private void regionValidation(GenomicRegion region) {
        if (region.chromosome() == null) {
            throw new RuntimeException("Invalid parameter: 'chromosome' must be provided");
        }
        if (region.start() == 0) {
            throw new RuntimeException("Invalid parameter: 'start' must be provided");
        }
        if (region.end() == 0) {
            throw new RuntimeException("Invalid parameter: 'end' must be provided");
        }

        String chromosome =
            region.chromosome().toUpperCase().startsWith("CHR") ? region.chromosome().substring(3) : region.chromosome();

        Chromosome chr = ContigsMapping.contigName2GrpcChr(chromosome);
        if (chr.equals(Chromosome.UNRECOGNIZED))
            throw new RuntimeException("Invalid Chromosome: " + region.chromosome() +
                ". Valid chromosome values: 1,2,...,22,X,Y");

        if (region.start() < 0 || region.end() < region.start()) {
            throw new RuntimeException(String.format(
                "Invalid genomic region: %s:%d-%d. Start must be >= 0 and end must be >= start.",
                region.chromosome(), region.start(), region.end()));
        }
    }

    private void paramValidation(List<GenomicRegion> regions, SelectByAnnotations sbn) {
        paramValidation(regions, sbn, 0, 0);
    }

    private void paramValidation(List<GenomicRegion> regions, SelectByAnnotations sbn, Integer skip, Integer limit) {
        if (regions == null || regions.isEmpty()) {
            throw new RuntimeException("The 'regions' list cannot be empty.");
        }
        Integer varMinLength = sbn == null ? null : sbn.minVariantLengthBp();
        Integer varMaxLength = sbn == null ? null : sbn.maxVariantLengthBp();

        if (varMinLength != null && varMinLength < 0) throw new RuntimeException("Invalid parameter: 'minVariantLengthBp' must be >= 0.");
        if (varMaxLength != null && varMaxLength < 0) throw new RuntimeException("Invalid parameter: 'maxVariantLengthBp' must be >= 0.");
        if (varMinLength != null && varMaxLength != null && varMaxLength < varMinLength) {
            throw new RuntimeException("Invalid parameter: 'minVariantLengthBp' must be <= 'maxVariantLengthBp'.");
        }

        if (skip != null && skip < 0) throw new RuntimeException("Invalid parameter: 'skip' must be >= 0.");
        if (limit != null && (limit < 0 || limit > MAX_RETURNED_ITEMS)) {
            throw new RuntimeException("Invalid parameter: 'limit' must be >= 0 and <= " + MAX_RETURNED_ITEMS);
        }

        for (var region : regions) {
            regionValidation(region);
        }
    }
}
