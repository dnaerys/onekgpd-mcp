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

package org.dnaerys.db;

import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Guard for the precomputed kinship_pairs.json resource.
 *
 * Re-derives every pedigree relationship from sample_meta pid/mid with explicit SQL relationship
 * enumeration (independent of the phi recursion in scripts/gen_kinship_pairs.py) and requires
 * set equality with the loaded 'kinship_pairs' table. Also checks pedigree invariants.
 * If kgpe.json changes without regenerating kinship_pairs.json, this test fails.
 * See docs/kinship-verification.md.
 */
@QuarkusTest
@DisplayName("kinship_pairs consistency with sample_meta pedigree")
class KinshipPairsConsistencyTest {

    @Inject
    DuckDBConnectionProducer duckDB;

    /**
     * CTEs: par(child, parent), anc(x, a, d), fs/hs (ordered sibling pairs), rel(s1, s2, rel, deg)
     * with one row per (unordered pair, relationship), s1 < s2. Unknown parent ('0') = unrelated founder.
     */
    private static final String DERIVE =
        "WITH RECURSIVE " +
        "par AS (SELECT externalIDs AS child, pid AS parent FROM sample_meta WHERE pid <> '0' " +
        "        UNION ALL SELECT externalIDs, mid FROM sample_meta WHERE mid <> '0'), " +
        "anc(x, a, d) AS (SELECT child, parent, 1 FROM par " +
        "        UNION ALL SELECT anc.x, par.parent, anc.d + 1 FROM anc JOIN par ON par.child = anc.a WHERE anc.d < 50), " +
        "fs AS (SELECT a.externalIDs AS x, b.externalIDs AS y FROM sample_meta a JOIN sample_meta b " +
        "        ON a.pid = b.pid AND a.mid = b.mid AND a.pid <> '0' AND a.mid <> '0' AND a.externalIDs <> b.externalIDs), " +
        "hs AS (SELECT DISTINCT p1.child AS x, p2.child AS y FROM par p1 JOIN par p2 " +
        "        ON p1.parent = p2.parent AND p1.child <> p2.child " +
        "        WHERE NOT EXISTS (SELECT 1 FROM fs WHERE fs.x = p1.child AND fs.y = p2.child)), " +
        "ordered(x, y, rel, deg) AS (" +
        "        SELECT child, parent, 'parent-child', 1 FROM par " +
        "  UNION ALL SELECT x, y, 'full-sib', 1 FROM fs " +
        "  UNION ALL SELECT x, y, 'half-sib', 2 FROM hs " +
        "  UNION ALL SELECT x, a, 'grandparent', 2 FROM anc WHERE d = 2 " +
        "  UNION ALL SELECT x, a, 'great-grandparent', 3 FROM anc WHERE d = 3 " +
        "  UNION ALL SELECT x, a, 'ancestor-d' || d, d FROM anc WHERE d > 3 " +
        "  UNION ALL SELECT fs.x, par.child, 'avuncular', 2 FROM fs JOIN par ON par.parent = fs.y " +
        "  UNION ALL SELECT hs.x, par.child, 'half-avuncular', 3 FROM hs JOIN par ON par.parent = hs.y " +
        "  UNION ALL SELECT fs.x, anc.x, 'great-avuncular', 3 FROM fs JOIN anc ON anc.a = fs.y AND anc.d = 2 " +
        "  UNION ALL SELECT hs.x, anc.x, 'half-great-avuncular', 4 FROM hs JOIN anc ON anc.a = hs.y AND anc.d = 2 " +
        "  UNION ALL SELECT p1.child, p2.child, 'first-cousin', 3 FROM fs " +
        "        JOIN par p1 ON p1.parent = fs.x JOIN par p2 ON p2.parent = fs.y " +
        "  UNION ALL SELECT p1.child, p2.child, 'half-first-cousin', 4 FROM hs " +
        "        JOIN par p1 ON p1.parent = hs.x JOIN par p2 ON p2.parent = hs.y " +
        "  UNION ALL SELECT p1.child, anc.x, 'first-cousin-once-removed', 4 FROM fs " +
        "        JOIN par p1 ON p1.parent = fs.x JOIN anc ON anc.a = fs.y AND anc.d = 2), " +
        "rel AS (SELECT DISTINCT least(x, y) AS s1, greatest(x, y) AS s2, rel, deg FROM ordered), " +
        "blood AS (SELECT DISTINCT least(x, a) AS s1, greatest(x, a) AS s2 FROM anc " +
        "        UNION SELECT DISTINCT least(a1.x, a2.x), greatest(a1.x, a2.x) FROM anc a1 " +
        "        JOIN anc a2 ON a1.a = a2.a AND a1.x <> a2.x), " +
        "derived AS (SELECT s1, s2, CASE deg WHEN 1 THEN 'FIRST_DEGREE' WHEN 2 THEN 'SECOND_DEGREE' " +
        "        WHEN 3 THEN 'THIRD_DEGREE' END AS degree, rel FROM rel WHERE deg <= 3) ";

    private long count(String sql) throws Exception {
        try (Statement st = duckDB.getConnection().createStatement(); ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    private List<String> rows(String sql) throws Exception {
        List<String> out = new ArrayList<>();
        try (Statement st = duckDB.getConnection().createStatement(); ResultSet rs = st.executeQuery(sql)) {
            int n = rs.getMetaData().getColumnCount();
            while (rs.next()) {
                StringBuilder b = new StringBuilder();
                for (int i = 1; i <= n; i++) b.append(i > 1 ? "|" : "").append(rs.getString(i));
                out.add(b.toString());
            }
        }
        return out;
    }

    // ---------- set equality ----------

    @Test
    @DisplayName("SQL-derived pairs equal kinship_pairs as a set of (sample1, sample2, degree), both directions")
    void derivedEqualsLoaded() throws Exception {
        assertThat(rows(DERIVE + "SELECT s1, s2, degree FROM derived " +
                        "EXCEPT SELECT sample1, sample2, degree FROM kinship_pairs ORDER BY 1, 2"))
            .as("derived from sample_meta but missing in kinship_pairs (regenerate kinship_pairs.json?)")
            .isEmpty();
        assertThat(rows(DERIVE + "SELECT sample1, sample2, degree FROM kinship_pairs " +
                        "EXCEPT SELECT s1, s2, degree FROM derived ORDER BY 1, 2"))
            .as("in kinship_pairs but not derivable from sample_meta (regenerate kinship_pairs.json?)")
            .isEmpty();
    }

    @Test
    @DisplayName("relationship labels in kinship_pairs agree with the SQL enumeration")
    void labelsAgree() throws Exception {
        assertThat(rows(DERIVE + "SELECT d.s1, d.s2, d.rel, k.relationship FROM derived d " +
                        "JOIN kinship_pairs k ON d.s1 = k.sample1 AND d.s2 = k.sample2 WHERE d.rel <> k.relationship"))
            .isEmpty();
    }

    @Test
    @DisplayName("enumeration is complete and unambiguous; nothing beyond third degree")
    void enumerationCompleteAndUnambiguous() throws Exception {
        assertThat(rows(DERIVE + "SELECT s1, s2 FROM blood EXCEPT SELECT s1, s2 FROM rel"))
            .as("blood-related pairs not covered by any enumerated relationship")
            .isEmpty();
        assertThat(rows(DERIVE + "SELECT s1, s2 FROM rel GROUP BY s1, s2 HAVING count(*) > 1"))
            .as("pairs related through more than one path (degree mapping would need phi)")
            .isEmpty();
        assertThat(rows(DERIVE + "SELECT s1, s2, rel FROM rel WHERE deg > 3"))
            .as("relationships beyond third degree (gen_kinship_pairs.py would reject these)")
            .isEmpty();
    }

    @Test
    @DisplayName("totals: 1227 pairs = 1215 FIRST + 11 SECOND + 1 THIRD; 1210 parent-child, 5 full-sib")
    void totals() throws Exception {
        assertThat(count("SELECT count(*) FROM kinship_pairs")).isEqualTo(1227);
        assertThat(count("SELECT count(*) FROM kinship_pairs WHERE degree = 'FIRST_DEGREE'")).isEqualTo(1215);
        assertThat(count("SELECT count(*) FROM kinship_pairs WHERE degree = 'SECOND_DEGREE'")).isEqualTo(11);
        assertThat(count("SELECT count(*) FROM kinship_pairs WHERE degree = 'THIRD_DEGREE'")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM kinship_pairs WHERE relationship = 'parent-child'")).isEqualTo(1210);
        assertThat(count("SELECT count(*) FROM kinship_pairs WHERE relationship = 'full-sib'")).isEqualTo(5);
    }

    // ---------- kinship_pairs invariants ----------

    @Test
    @DisplayName("kinship_pairs: known IDs, sample1 < sample2, no duplicates, valid degrees")
    void kinshipPairsInvariants() throws Exception {
        assertThat(count("SELECT count(*) FROM kinship_pairs WHERE sample1 NOT IN (SELECT externalIDs FROM sample_meta) " +
                         "OR sample2 NOT IN (SELECT externalIDs FROM sample_meta)")).isZero();
        assertThat(count("SELECT count(*) FROM kinship_pairs WHERE NOT (sample1 < sample2)")).isZero();
        assertThat(count("SELECT count(*) - count(DISTINCT (sample1, sample2)) FROM kinship_pairs")).isZero();
        assertThat(count("SELECT count(*) FROM kinship_pairs WHERE degree IS NULL " +
                         "OR degree NOT IN ('FIRST_DEGREE', 'SECOND_DEGREE', 'THIRD_DEGREE')")).isZero();
    }

    @Test
    @DisplayName("every non-'0' pid/mid link is a FIRST_DEGREE parent-child row, and there are no others")
    void parentChildMatchesLinks() throws Exception {
        long links = count("SELECT count(*) FROM sample_meta WHERE pid <> '0'") +
                     count("SELECT count(*) FROM sample_meta WHERE mid <> '0'");
        assertThat(links).isEqualTo(1210);
        assertThat(count(DERIVE + "SELECT count(*) FROM par WHERE NOT EXISTS (SELECT 1 FROM kinship_pairs k " +
                         "WHERE k.sample1 = least(par.child, par.parent) AND k.sample2 = greatest(par.child, par.parent) " +
                         "AND k.degree = 'FIRST_DEGREE' AND k.relationship = 'parent-child')")).isZero();
        assertThat(count("SELECT count(*) FROM kinship_pairs WHERE relationship = 'parent-child'")).isEqualTo(links);
    }

    @Test
    @DisplayName("full-sib rows are exactly the pairs sharing both non-'0' pid and mid")
    void fullSibsMatchSharedParents() throws Exception {
        assertThat(rows(DERIVE + "SELECT x, y FROM fs WHERE x < y " +
                        "EXCEPT SELECT sample1, sample2 FROM kinship_pairs WHERE relationship = 'full-sib' AND degree = 'FIRST_DEGREE'"))
            .isEmpty();
        assertThat(rows(DERIVE + "SELECT sample1, sample2 FROM kinship_pairs WHERE relationship = 'full-sib' " +
                        "EXCEPT SELECT x, y FROM fs WHERE x < y"))
            .isEmpty();
    }

    // ---------- sample_meta (kgpe.json) pedigree invariants ----------

    @Test
    @DisplayName("sample_meta: unique IDs, internalIDs == externalIDs, pid/mid exist with correct sex, no cycles")
    void pedigreeInvariants() throws Exception {
        assertThat(count("SELECT count(*) - count(DISTINCT externalIDs) FROM sample_meta")).isZero();
        assertThat(count("SELECT count(*) FROM sample_meta WHERE internalIDs IS DISTINCT FROM externalIDs")).isZero();
        assertThat(count("SELECT count(*) FROM sample_meta WHERE pid IS NULL OR mid IS NULL")).isZero();
        assertThat(count("SELECT count(*) FROM sample_meta WHERE pid <> '0' AND pid NOT IN (SELECT externalIDs FROM sample_meta)")).isZero();
        assertThat(count("SELECT count(*) FROM sample_meta WHERE mid <> '0' AND mid NOT IN (SELECT externalIDs FROM sample_meta)")).isZero();
        assertThat(count("SELECT count(*) FROM sample_meta c JOIN sample_meta f ON c.pid = f.externalIDs WHERE f.sex <> '1'")).isZero();
        assertThat(count("SELECT count(*) FROM sample_meta c JOIN sample_meta m ON c.mid = m.externalIDs WHERE m.sex <> '2'")).isZero();
        assertThat(count(DERIVE + "SELECT count(*) FROM anc WHERE x = a")).as("sample is its own ancestor").isZero();
        assertThat(count(DERIVE + "SELECT count(*) FROM anc WHERE d >= 50")).as("pedigree depth/cycle guard").isZero();
    }

    @Test
    @DisplayName("sample_meta: 602 children with both parents, 6 with one")
    void parentCounts() throws Exception {
        assertThat(count("SELECT count(*) FROM sample_meta WHERE pid <> '0' AND mid <> '0'")).isEqualTo(602);
        assertThat(count("SELECT count(*) FROM sample_meta WHERE (pid <> '0') <> (mid <> '0')")).isEqualTo(6);
    }
}
