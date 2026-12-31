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
package esa.mo.com.testbed.tests;

import esa.mo.com.impl.provider.ArchiveManager;
import esa.mo.com.impl.provider.ArchivePersistenceObject;
import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;
import java.util.TreeSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;

import org.ccsds.moims.mo.com.structures.ArchiveQuery;
import org.ccsds.moims.mo.com.structures.ArchiveDetails;
import org.ccsds.moims.mo.com.structures.ArchiveDetailsList;
import org.ccsds.moims.mo.com.structures.ObjectType;
import org.ccsds.moims.mo.mal.MALContextFactory;
import org.ccsds.moims.mo.mal.MALException;
import org.ccsds.moims.mo.mal.MALHelper;
import org.ccsds.moims.mo.mal.structures.HeterogeneousList;
import org.ccsds.moims.mo.mal.structures.Identifier;
import org.ccsds.moims.mo.mal.structures.IdentifierList;
import org.ccsds.moims.mo.mal.structures.LongList;
import org.ccsds.moims.mo.mal.structures.Time;
import org.ccsds.moims.mo.mal.structures.UOctet;
import org.ccsds.moims.mo.mal.structures.URI;
import org.ccsds.moims.mo.mal.structures.UShort;
import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.rules.Timeout;

/**
 * NMF-2026-022: tests that a write that fails takes no other objects with it,
 * and that every stored object stays in its domain, with its type and its
 * provider. What is stored is read with a second connection, as another process
 * or the next start of the Archive sees it.
 */
public class ArchiveFailedWriteTest {

    private static final String DATABASE_PROPERTY = "esa.nmf.archive.persistence.jdbc.url";
    private static final ObjectType TYPE = type(1);
    private static final ObjectType OTHER_TYPE = type(2);
    private static final URI PROVIDER = new URI("rmi://localhost/provider");
    private static final URI OTHER_PROVIDER = new URI("rmi://localhost/other");

    /** For the clean-up as well: it waits for the database too. */
    @Rule
    public final Timeout timeout = Timeout.seconds(20);
    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private final IdentifierList domain = domain("test");
    private final IdentifierList otherDomain = domain("other");
    private String previousDatabase;
    private String database;
    private ArchiveManager archive;

    @Before
    public void setUp() throws Exception {
        MALContextFactory.getElementsRegistry().loadFullArea(MALHelper.MAL_AREA);
        previousDatabase = System.getProperty(DATABASE_PROPERTY);
        database = "jdbc:sqlite:" + new File(folder.getRoot(), "archive.db");
        startArchive();
        waitForDatabase();
    }

    @After
    public void tearDown() throws Exception {
        stopArchive();

        if (previousDatabase == null) {
            System.clearProperty(DATABASE_PROPERTY);
        } else {
            System.setProperty(DATABASE_PROPERTY, previousDatabase);
        }
    }

    @Test
    public void onlyTheRefusedObjectIsLost() throws Exception {
        store(TYPE, domain, PROVIDER, "first", 1, 2, 3);
        store(TYPE, domain, PROVIDER, "second", 4, 5, 2, 6, 7);
        assertStored(1, 2, 3, 4, 5, 6, 7);
        Assert.assertEquals("first 2", body(TYPE, domain, 2));
        Assert.assertEquals("second 7", body(TYPE, domain, 7));
    }

    @Test
    public void theOtherStoresOfTheSameTransactionAreNotLost() throws Exception {
        store(TYPE, domain, PROVIDER, "first", 1);
        inOneTransaction(() -> {
            store(TYPE, domain, PROVIDER, "second", 2, 3);
            store(TYPE, domain, PROVIDER, "third", 1);
            store(OTHER_TYPE, otherDomain, OTHER_PROVIDER, "fourth", 4);
        });
        assertStored(1, 2, 3, 4);
        Assert.assertEquals("first 1", body(TYPE, domain, 1));

        // The new type, domain and provider are stored as well
        restartArchive();
        store(type(3), domain("third"), new URI("rmi://localhost/third"), "fifth", 5);
        Assert.assertEquals(ids(4), archive.getAllObjIds(OTHER_TYPE, otherDomain));
        Assert.assertEquals(OTHER_PROVIDER, archive.getArchiveDetails(OTHER_TYPE, otherDomain, 4L).getProvider());
    }

    @Test
    public void onlyTheObjectsOfARefusedDomainAreLost() throws Exception {
        store(TYPE, domain, PROVIDER, "first", 1);
        whileTheDatabaseRefuses("INSERT ON FastDomain", () -> inOneTransaction(() -> {
            store(TYPE, domain, PROVIDER, "second", 2);
            store(TYPE, otherDomain, PROVIDER, "third", 3);
            store(TYPE, domain, PROVIDER, "fourth", 4);
        }));
        assertStored(1, 2, 4);
        store(TYPE, otherDomain, PROVIDER, "fifth", 5);
        assertStored(1, 2, 4, 5);
    }

    @Test
    public void aStoreAfterAFailedOne() throws Exception {
        store(TYPE, domain, PROVIDER, "first", 1);
        whileTheDatabaseIsReadOnly(() -> store(TYPE, domain, PROVIDER, "second", 2));
        store(TYPE, domain, PROVIDER, "third", 3);
        assertStored(1, 3);
    }

    @Test
    public void aDeletionAfterAFailedOne() throws Exception {
        store(TYPE, domain, PROVIDER, "first", 1, 2, 3);
        whileTheDatabaseIsReadOnly(() -> archive.removeEntries(TYPE, domain, ids(1), null));
        assertStored(1, 2, 3);
        assertNoTransactionIsOpen();
        archive.removeEntries(TYPE, domain, ids(2), null);
        assertStored(1, 3);
    }

    @Test
    public void anUpdateAfterAFailedOne() throws Exception {
        store(TYPE, domain, PROVIDER, "first", 1, 2);
        whileTheDatabaseIsReadOnly(() -> update(PROVIDER, "second", 1));
        waitForDatabase();
        assertNoTransactionIsOpen();
        update(PROVIDER, "third", 2);
        Assert.assertEquals("first 1", body(TYPE, domain, 1));
        Assert.assertEquals("third 2", body(TYPE, domain, 2));
    }

    @Test
    public void aNewDomainIsStoredWithItsFirstObject() throws Exception {
        whileTheDatabaseIsReadOnly(() -> store(TYPE, domain, PROVIDER, "lost", 1));
        store(TYPE, domain, PROVIDER, "first", 2);
        restartArchive();
        store(TYPE, otherDomain, PROVIDER, "second", 3);
        Assert.assertEquals("first 2", body(TYPE, domain, 2));
        Assert.assertEquals("The objects of the other domain", ids(3), archive.getAllObjIds(TYPE, otherDomain));
    }

    @Test
    public void anotherNewDomainAfterAFailedOne() throws Exception {
        whileTheDatabaseIsReadOnly(() -> store(TYPE, domain, PROVIDER, "lost", 1));
        store(TYPE, otherDomain, PROVIDER, "first", 2);
        restartArchive();
        Assert.assertEquals("first 2", body(TYPE, otherDomain, 2));
    }

    @Test
    public void aNewTypeIsStoredWithItsFirstObject() throws Exception {
        whileTheDatabaseIsReadOnly(() -> store(TYPE, domain, PROVIDER, "lost", 1));
        store(TYPE, domain, PROVIDER, "first", 2);
        restartArchive();
        store(OTHER_TYPE, domain, PROVIDER, "second", 3);
        Assert.assertEquals("first 2", body(TYPE, domain, 2));
        Assert.assertEquals("The objects of the other type", ids(3), archive.getAllObjIds(OTHER_TYPE, domain));
    }

    @Test
    public void aNewProviderIsStoredWithItsFirstObject() throws Exception {
        store(TYPE, domain, null, "first", 1);
        whileTheDatabaseIsReadOnly(() -> store(TYPE, domain, PROVIDER, "lost", 2));
        store(TYPE, domain, PROVIDER, "second", 3);
        restartArchive();
        store(TYPE, domain, OTHER_PROVIDER, "third", 4);
        Assert.assertEquals(PROVIDER, archive.getArchiveDetails(TYPE, domain, 3L).getProvider());
        Assert.assertEquals(OTHER_PROVIDER, archive.getArchiveDetails(TYPE, domain, 4L).getProvider());
    }

    @Test
    public void aNewProviderIsStoredWithAnUpdate() throws Exception {
        store(TYPE, domain, null, "first", 1);
        update(PROVIDER, "second", 1);
        restartArchive();
        store(TYPE, domain, OTHER_PROVIDER, "third", 2);
        Assert.assertEquals(PROVIDER, archive.getArchiveDetails(TYPE, domain, 1L).getProvider());
        Assert.assertEquals(OTHER_PROVIDER, archive.getArchiveDetails(TYPE, domain, 2L).getProvider());
    }

    @Test
    public void storesAfterAWipe() throws Exception {
        store(TYPE, domain, PROVIDER, "first", 1);
        store(TYPE, otherDomain, PROVIDER, "second", 2);
        archive.wipe();
        store(TYPE, otherDomain, OTHER_PROVIDER, "third", 3);
        store(TYPE, domain, PROVIDER, "fourth", 4);
        restartArchive();
        Assert.assertEquals(ids(3), archive.getAllObjIds(TYPE, otherDomain));
        Assert.assertEquals(ids(4), archive.getAllObjIds(TYPE, domain));
        Assert.assertEquals(OTHER_PROVIDER, archive.getArchiveDetails(TYPE, otherDomain, 3L).getProvider());
        Assert.assertEquals(PROVIDER, archive.getArchiveDetails(TYPE, domain, 4L).getProvider());
    }

    /** The services already use the Archive while it starts. */
    @Test
    public void storesWhileTheArchiveStarts() throws Exception {
        for (int start = 1; start <= 5; start++) {
            stopArchive();
            startArchive();
            store(TYPE, domain("start " + start), PROVIDER, "first", start);
        }

        assertStored(1, 2, 3, 4, 5);
    }

    @Test
    public void aReadWhileTheArchiveStarts() throws Exception {
        store(OTHER_TYPE, otherDomain, OTHER_PROVIDER, "first", 1);
        store(TYPE, domain, PROVIDER, "second", 2);
        stopArchive();
        startArchive();
        Assert.assertEquals(ids(2), archive.getAllObjIds(TYPE, domain));
    }

    @Test
    public void anInterruptedThreadWaitsForTheStartAsWell() throws Exception {
        store(TYPE, otherDomain, PROVIDER, "first", 1);
        store(TYPE, domain, PROVIDER, "second", 2);
        Integer domainId = archive.getFastDomain().getDomainId(domain);
        stopArchive();
        Thread.currentThread().interrupt();
        startArchive();
        Assert.assertEquals(domainId, archive.getFastDomain().getDomainId(domain));
        Assert.assertTrue("The thread must still know that it was interrupted", Thread.interrupted());
    }

    @Test
    public void aQueryStoresNothing() throws Exception {
        store(TYPE, domain, PROVIDER, "first", 1);
        archive.query(TYPE, new ArchiveQuery(otherDomain, OTHER_PROVIDER, 0L, null, null, null, null), null);
        Assert.assertEquals("The stored domains", 1, count("FastDomain"));
        Assert.assertEquals("The stored providers", 1, count("FastProviderURI"));
    }

    /** Another process, such as a backup, can read the file for a longer time. */
    @Test
    public void storesWhileAnotherProcessReads() throws Exception {
        store(TYPE, domain, PROVIDER, "first", 1);
        waitForDatabase();

        try (Connection other = DriverManager.getConnection(database); Statement query = other.createStatement()) {
            other.setAutoCommit(false);
            query.executeQuery("SELECT * FROM COMObjectEntity").next();
            store(TYPE, domain, PROVIDER, "second", 2);
            Thread.sleep(4000); // Longer than the database waits for the other process
            other.rollback();
        }

        store(TYPE, domain, PROVIDER, "third", 3);
        assertStored(1, 2, 3);
    }

    @Test
    public void aWipeThatFailsChangesNothing() throws Exception {
        store(TYPE, domain, PROVIDER, "first", 1);
        whileTheDatabaseRefuses("DELETE ON FastDomain", () -> archive.wipe());
        store(TYPE, otherDomain, PROVIDER, "second", 2);
        restartArchive();
        Assert.assertEquals(ids(1), archive.getAllObjIds(TYPE, domain));
        Assert.assertEquals(ids(2), archive.getAllObjIds(TYPE, otherDomain));
    }

    private interface Write {

        void run() throws Exception;
    }

    /** Every write fails, as with a full disk. */
    private void whileTheDatabaseIsReadOnly(final Write write) throws Exception {
        waitForDatabase();
        execute("PRAGMA query_only = ON");
        write.run();
        waitForDatabase();
        execute("PRAGMA query_only = OFF");
    }

    /** One kind of write fails, such as "INSERT ON FastDomain", the others do not. */
    private void whileTheDatabaseRefuses(final String kind, final Write write) throws Exception {
        waitForDatabase();
        execute("CREATE TRIGGER refuse BEFORE " + kind + " BEGIN SELECT RAISE(ABORT, 'refused'); END");
        write.run();
        waitForDatabase();
        execute("DROP TRIGGER refuse");
    }

    /** The stores that wait for the database are written together, in one transaction. */
    private void inOneTransaction(final Write stores) throws Exception {
        CountDownLatch allWait = new CountDownLatch(1);
        archive.getTransactionsProcessor().submitExternalTransactionExecutorTask(() -> {
            allWait.await();
            return null;
        });

        try {
            stores.run();
        } finally {
            allWait.countDown();
        }
    }

    private void execute(final String sql) throws ExecutionException, InterruptedException {
        archive.getTransactionsProcessor().submitExternalTransactionExecutorTask(() -> {
            try (Statement statement = archive.getDbBackend().getConnection().createStatement()) {
                return statement.execute(sql);
            }
        }).get();
    }

    private void store(final ObjectType type, final IdentifierList domain, final URI provider,
            final String name, final long... ids) throws MALException {
        HeterogeneousList bodies = new HeterogeneousList();
        archive.insertEntries(type, domain, details(provider, name, bodies, ids), bodies, null);
    }

    private void update(final URI provider, final String name, final long... ids) {
        HeterogeneousList bodies = new HeterogeneousList();
        archive.updateEntries(TYPE, domain, details(provider, name, bodies, ids), bodies, null);
    }

    private static ArchiveDetailsList details(final URI provider, final String name,
            final HeterogeneousList bodies, final long... ids) {
        ArchiveDetailsList details = new ArchiveDetailsList();

        for (long id : ids) {
            details.add(new ArchiveDetails(id, null, Time.now(), provider));
            bodies.add(new Identifier(name + " " + id));
        }

        return details;
    }

    private String body(final ObjectType type, final IdentifierList domain, final long id) {
        ArchivePersistenceObject object = archive.getPersistenceObject(type, domain, id);
        Assert.assertNotNull("The object " + id + " is lost", object);
        return object.getObject().toString();
    }

    private void assertStored(final long... ids) throws Exception {
        waitForDatabase();
        TreeSet<Long> stored = new TreeSet<>();

        try (Connection other = DriverManager.getConnection(database); Statement query = other.createStatement();
                ResultSet objects = query.executeQuery("SELECT objId FROM COMObjectEntity")) {
            while (objects.next()) {
                stored.add(objects.getLong(1));
            }
        }

        TreeSet<Long> expected = new TreeSet<>();
        Arrays.stream(ids).forEach(expected::add);
        Assert.assertEquals("The stored objects", expected, stored);
    }

    private int count(final String table) throws Exception {
        waitForDatabase();

        try (Connection other = DriverManager.getConnection(database); Statement query = other.createStatement();
                ResultSet rows = query.executeQuery("SELECT COUNT(*) FROM " + table)) {
            return rows.getInt(1);
        }
    }

    private void assertNoTransactionIsOpen() throws SQLException {
        Assert.assertTrue("The transaction of the failed write is still open",
                archive.getDbBackend().getConnection().getAutoCommit());
    }

    private static LongList ids(final long... ids) {
        LongList list = new LongList();
        Arrays.stream(ids).forEach(list::add);
        return list;
    }

    private static IdentifierList domain(final String name) {
        IdentifierList domain = new IdentifierList();
        domain.add(new Identifier(name));
        return domain;
    }

    private static ObjectType type(final int number) {
        return new ObjectType(new UShort(200), new UShort(1), new UOctet((short) 1), new UShort(number));
    }

    private void restartArchive() throws Exception {
        stopArchive();
        startArchive();
        waitForDatabase();
    }

    /** Returns while the Archive is still starting. */
    private void startArchive() {
        // Each time, because the clean-up of a test that timed out can end during the next test
        System.setProperty(DATABASE_PROPERTY, database);
        archive = new ArchiveManager();
        archive.init();
    }

    private void stopArchive() throws Exception {
        waitForDatabase();
        archive.getDbBackend().getConnection().close();
    }

    private void waitForDatabase() throws ExecutionException, InterruptedException {
        archive.getTransactionsProcessor().submitExternalTransactionExecutorTask(() -> null).get();
    }
}
