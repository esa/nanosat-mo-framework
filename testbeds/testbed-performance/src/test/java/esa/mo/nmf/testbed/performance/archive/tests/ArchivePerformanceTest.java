/* ----------------------------------------------------------------------------
 * Copyright (C) 2026      European Space Agency
 *                         European Space Operations Centre
 *                         Darmstadt
 *                         Germany
 * ----------------------------------------------------------------------------
 * System                : ESA NanoSat MO Framework
 * ----------------------------------------------------------------------------
 * Licensed under European Space Agency Public License (ESA-PL) Weak Copyleft – v2.4
 * You may not use this file except in compliance with the License.
 *
 * Except as expressly set forth in this License, the Software is provided to
 * You on an "as is" basis and without warranties of any kind, including without
 * limitation merchantability, fitness for a particular purpose, absence of
 * defects or errors, accuracy or non-infringement of intellectual property rights.
 *
 * See the License for the specific language governing permissions and
 * limitations under the License.
 * ----------------------------------------------------------------------------
 */
package esa.mo.nmf.testbed.performance.archive.tests;

import esa.mo.com.impl.provider.ArchiveManager;
import esa.mo.nmf.testbed.performance.PerformanceResults;
import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.ccsds.moims.mo.com.structures.ArchiveDetails;
import org.ccsds.moims.mo.com.structures.ArchiveDetailsList;
import org.ccsds.moims.mo.com.structures.ObjectType;
import org.ccsds.moims.mo.mal.structures.Identifier;
import org.ccsds.moims.mo.mal.structures.IdentifierList;
import org.ccsds.moims.mo.mal.structures.Time;
import org.ccsds.moims.mo.mal.structures.UOctet;
import org.ccsds.moims.mo.mal.structures.URI;
import org.ccsds.moims.mo.mal.structures.UShort;
import org.junit.Test;

/**
 * Measures how fast the COM Archive assigns and looks up the ids of domains,
 * object types and provider URIs, through the fast indexes of the
 * {@link ArchiveManager}. It fills each index with {@value #NUMBER_OF_OBJECTS}
 * entries, then reads them all back. An entry is written to the database with
 * the first object that needs it, so the test also stores
 * {@value #NUMBER_OF_STORES} objects, each with entries of its own.
 *
 * <p>
 * The archive is written to a temporary database file, which is deleted at the
 * end. The results go to {@code archive-performance-results.txt}, next to the
 * results of the CLI performance test.
 *
 * <p>
 * Moved from the unit tests of nmf-core, where it was ignored as a manual test
 * (first written by Lukasz Stochlak).
 */
public class ArchivePerformanceTest {

    private static final int NUMBER_OF_OBJECTS = 10000;
    private static final int NUMBER_OF_STORES = 1000;

    private static final String PROP_JDBC_URL = "esa.nmf.archive.persistence.jdbc.url";

    private static final String RESULTS_FILE = "archive-performance-results.txt";

    private final Map<String, String> results = new LinkedHashMap<>();

    @Test
    public void fastIndexes() throws Exception {
        Path database = Files.createTempFile("nmf-perf-archive-", ".db");
        String previousUrl = System.setProperty(PROP_JDBC_URL, "jdbc:sqlite:" + database.toAbsolutePath());
        try {
            long testBegin = System.nanoTime();

            ArchiveManager archive = new ArchiveManager();
            long start = System.nanoTime();
            archive.init();
            // init() starts the database and the fast indexes as a task of the
            // archive's single transactions thread: a task queued after it ends
            // only when they are ready
            archive.getTransactionsProcessor().submitExternalTransactionExecutorTask(() -> null).get();
            recordTotal("init", start);

            start = System.nanoTime();
            long time = 0;
            for (int i = 0; i < NUMBER_OF_OBJECTS; i++) {
                IdentifierList domain = domain(i);
                long t = System.nanoTime();
                archive.getFastDomain().getDomainId(domain);
                time += System.nanoTime() - t;
            }
            recordAverage("domain_insert", time);

            time = 0;
            for (int i = 0; i < NUMBER_OF_OBJECTS; i++) {
                ObjectType type = objectType(i);
                long t = System.nanoTime();
                archive.getFastObjectType().getObjectTypeId(type);
                time += System.nanoTime() - t;
            }
            recordAverage("object_type_insert", time);

            time = 0;
            for (int i = 0; i < NUMBER_OF_OBJECTS; i++) {
                URI uri = uri(i);
                long t = System.nanoTime();
                archive.getFastProviderURI().getProviderURIId(uri);
                time += System.nanoTime() - t;
            }
            recordAverage("uri_insert", time);
            recordTotal("filling", start);

            start = System.nanoTime();
            time = 0;
            for (int i = 0; i < NUMBER_OF_OBJECTS; i++) {
                IdentifierList domain = domain(i);
                long t = System.nanoTime();
                archive.getFastDomain().getDomainId(domain);
                time += System.nanoTime() - t;
            }
            recordAverage("domain_read", time);

            time = 0;
            for (int i = 0; i < NUMBER_OF_OBJECTS; i++) {
                ObjectType type = objectType(i);
                long t = System.nanoTime();
                archive.getFastObjectType().getObjectTypeId(type);
                time += System.nanoTime() - t;
            }
            recordAverage("object_type_read", time);

            time = 0;
            for (int i = 0; i < NUMBER_OF_OBJECTS; i++) {
                URI uri = uri(i);
                long t = System.nanoTime();
                archive.getFastProviderURI().getProviderURIId(uri);
                time += System.nanoTime() - t;
            }
            recordAverage("uri_read", time);
            recordTotal("reading", start);

            start = System.nanoTime();
            for (int i = 0; i < NUMBER_OF_STORES; i++) {
                ArchiveDetailsList details = new ArchiveDetailsList();
                details.add(new ArchiveDetails(1L, null, Time.now(), uri(i)));
                archive.insertEntries(objectType(i), domain(i), details, null, null);
            }
            archive.getTransactionsProcessor().submitExternalTransactionExecutorTask(() -> null).get();
            recordTotal("storing_" + NUMBER_OF_STORES, start);

            recordTotal("whole_test", testBegin);
            save();
        } finally {
            if (previousUrl == null) {
                System.clearProperty(PROP_JDBC_URL);
            } else {
                System.setProperty(PROP_JDBC_URL, previousUrl);
            }
            Files.deleteIfExists(database);
        }
    }

    private static IdentifierList domain(int i) {
        IdentifierList domain = new IdentifierList();
        domain.add(new Identifier("test_1_" + i));
        domain.add(new Identifier("test_2_" + i));
        domain.add(new Identifier("test_3_" + i));
        return domain;
    }

    private static ObjectType objectType(int i) {
        return new ObjectType(new UShort(i), new UShort(i), new UOctet((short) (i % 255)), new UShort(i));
    }

    private static URI uri(int i) {
        return new URI("maltcp://test_1_" + i + ".test_2_" + i + ".test_3_" + i);
    }

    /** Records the time since the start, in milliseconds. */
    private void recordTotal(String name, long start) {
        results.put(name + "_ms", Long.toString((System.nanoTime() - start) / 1_000_000));
    }

    /** Records the average time of one operation, in microseconds. */
    private void recordAverage(String name, long totalNanos) {
        results.put(name + "_average_us", String.format("%.1f", totalNanos / 1000.0 / NUMBER_OF_OBJECTS));
    }

    /**
     * Writes the results next to the results of the CLI performance test, or
     * to the working folder when that location is not set.
     */
    private void save() throws IOException {
        String cliResults = System.getProperty(PerformanceResults.PROP_RESULTS);
        File dir = (cliResults != null) ? new File(cliResults).getParentFile() : new File(".");
        dir.mkdirs();
        try (PrintWriter out = new PrintWriter(new File(dir, RESULTS_FILE))) {
            out.println("# NMF COM Archive - Performance Results");
            out.println("# Timestamp: " + Instant.now());
            out.println("# Java: " + System.getProperty("java.version") + " "
                    + System.getProperty("java.vm.name"));
            out.println("# Entries per index: " + NUMBER_OF_OBJECTS);
            out.println();
            for (Map.Entry<String, String> result : results.entrySet()) {
                out.println(result.getKey() + "=" + result.getValue());
            }
        }
    }
}
