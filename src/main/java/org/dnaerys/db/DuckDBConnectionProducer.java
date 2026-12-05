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

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import org.jboss.logging.Logger;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

@ApplicationScoped
public class DuckDBConnectionProducer {

    private static final Logger LOG = Logger.getLogger(DuckDBConnectionProducer.class);
    private static final String KGPE_RESOURCE = "kgpe.json";
    private static final String TABLE_NAME = "sample_meta";
    // precomputed offline from kgpe.json pid/mid by scripts/gen_kinship_pairs.py
    private static final String KINSHIP_RESOURCE = "kinship_pairs.json";
    private static final String KINSHIP_TABLE_NAME = "kinship_pairs";

    private Connection connection;
    private final List<Path> tempJsonFiles = new ArrayList<>();

    @PostConstruct
    void init() {
        try {
            connection = DriverManager.getConnection("jdbc:duckdb:");
            loadJsonResource(KGPE_RESOURCE, TABLE_NAME);
            loadJsonResource(KINSHIP_RESOURCE, KINSHIP_TABLE_NAME);
        } catch (Exception e) {
            throw new RuntimeException("Failed to initialize DuckDB", e);
        }
    }

    /**
     * Copies a JSON classpath resource to a temp file (DuckDB reads files, not streams)
     * and creates {@code table} from it via read_json_auto.
     */
    private void loadJsonResource(String resource, String table) throws Exception {
        Path tempJsonFile = Files.createTempFile(table + "-", ".json");
        tempJsonFiles.add(tempJsonFile);
        try (InputStream is = Thread.currentThread()
                .getContextClassLoader()
                .getResourceAsStream(resource)) {
            if (is == null) {
                throw new RuntimeException("Resource not found: " + resource);
            }
            Files.copy(is, tempJsonFile, StandardCopyOption.REPLACE_EXISTING);
        }

        try (Statement stmt = connection.createStatement()) {
            stmt.execute(
                "CREATE TABLE " + table + " AS " +
                "SELECT * FROM read_json_auto('" +
                tempJsonFile.toAbsolutePath() + "')"
            );
        }

        try (Statement stmt = connection.createStatement();
             var rs = stmt.executeQuery("SELECT count(*) FROM " + table)) {
            rs.next();
            LOG.infof("DuckDB initialized: loaded %d records into '%s'",
                rs.getInt(1), table);
        }
    }

    public Connection getConnection() {
        return connection;
    }

    @PreDestroy
    void cleanup() {
        try {
            if (connection != null && !connection.isClosed()) {
                connection.close();
            }
            for (Path tempJsonFile : tempJsonFiles) {
                Files.deleteIfExists(tempJsonFile);
            }
        } catch (Exception e) {
            LOG.warn("Error during DuckDB cleanup", e);
        }
    }
}
