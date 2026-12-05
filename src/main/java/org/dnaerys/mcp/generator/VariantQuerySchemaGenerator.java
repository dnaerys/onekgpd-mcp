package org.dnaerys.mcp.generator;

import io.quarkiverse.mcp.server.OutputSchemaGenerator;
import jakarta.enterprise.context.ApplicationScoped;
import java.lang.reflect.Type;
import java.util.Map;

import static org.dnaerys.mcp.generator.JsonSchema.array;
import static org.dnaerys.mcp.generator.JsonSchema.integer;
import static org.dnaerys.mcp.generator.JsonSchema.number;
import static org.dnaerys.mcp.generator.JsonSchema.string;

/**
 * Output schema for cohort-wide variant queries (findVariants).
 * Wrapper object: totalCount is always present; the variants array is
 * present only when countOnly=false.
 */
@ApplicationScoped
public class VariantQuerySchemaGenerator implements OutputSchemaGenerator {

    static final String TOTAL_COUNT_DESC =
        "Total number of variants matching the criteria that exist in the database. " +
        "If it is greater than the number of returned variants, use skip/limit pagination to retrieve the rest.";

    /**
     * One variant; shared with {@link VariantBySampleQuerySchemaGenerator}. Keys and their order match
     * {@link VariantView.VariantSerializer}.
     */
    static JsonSchema variant() {
        return JsonSchema.object()
            .property("chr", string().description("Chromosome (1-22, X, Y)"))
            .property("pos", integer().description("GRCh38 Position"))
            .property("ref", string())
            .property("alt", string())
            .property("AF", number().description("Allele Frequency in 1000 Genomes dataset"))
            .property("AC", integer().description("Allele Count in 1000 Genomes dataset"))
            .property("AN", integer().description("Total number of alleles in 1000 Genomes dataset"))
            .property("HetSamplesCount", integer().description("Number of samples heterozygous for the ALT allele in 1000 Genomes dataset"))
            .property("HomSamplesCount", integer().description("Number of samples homozygous for the ALT allele in 1000 Genomes dataset"))
            .property("gnomADe", number().description("gnomAD Exomes AF"))
            .property("gnomADg", number().description("gnomAD Genomes AF"))
            .property("AlphaMissense", number().description("AlphaMissense score"))
            .property("HGVSp", string().description("HGVSp notation"))
            .required("chr", "pos", "ref", "alt", "AF", "AC", "AN", "HetSamplesCount", "HomSamplesCount");
    }

    @Override
    public Map<String, Object> generate(Type type) {
        return JsonSchema.object()
            .property("totalCount", integer().description(TOTAL_COUNT_DESC))
            .property("variants", array(variant()))
            .required("totalCount")
            .toMap();
    }
}
