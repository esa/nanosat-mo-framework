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
import esa.mo.com.impl.provider.ArchiveProviderServiceImpl;
import java.io.File;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import org.ccsds.moims.mo.com.DuplicateException;
import org.ccsds.moims.mo.com.structures.ArchiveDetails;
import org.ccsds.moims.mo.com.structures.ArchiveDetailsList;
import org.ccsds.moims.mo.com.structures.ObjectType;
import org.ccsds.moims.mo.mal.MALContextFactory;
import org.ccsds.moims.mo.mal.MALException;
import org.ccsds.moims.mo.mal.MALHelper;
import org.ccsds.moims.mo.mal.MOErrorException;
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

/**
 * Tests that every stored object has an id of its own. The database refuses a
 * second object with the same id, after the store operation has returned: the
 * object is lost.
 */
public class ArchiveObjectIdTest {

    private static final String DATABASE_PROPERTY = "esa.nmf.archive.persistence.jdbc.url";
    private static final ObjectType TYPE = new ObjectType(
            new UShort(200), new UShort(1), new UOctet((short) 1), new UShort(1));

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private final IdentifierList domain = new IdentifierList();
    private final TreeMap<Long, Object> stored = new TreeMap<>();
    private int numberOfBodies = 0;
    private String previousDatabase;
    private ArchiveProviderServiceImpl archive;

    @Before
    public void setUp() throws Exception {
        MALContextFactory.getElementsRegistry().loadFullArea(MALHelper.MAL_AREA);
        domain.add(new Identifier("test"));
        previousDatabase = System.getProperty(DATABASE_PROPERTY);
        System.setProperty(DATABASE_PROPERTY, "jdbc:sqlite:" + new File(folder.getRoot(), "archive.db"));
        startArchive();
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

    @Test(timeout = 20000)
    public void objectsWithTheHighestIds() throws Exception {
        store(0, 0);
        store(Long.MAX_VALUE);
        store(0, 0);
        store(Long.MAX_VALUE - 1);
        store(0, 0);
        restartArchive();
        store(0, 0);
        assertAllStored();
    }

    @Test(timeout = 20000)
    public void anObjectWithANegativeId() throws Exception {
        store(-3);
        store(0, 0, 0, 0);
        restartArchive();
        store(0, 0, 0, 0);
        assertAllStored();
    }

    /**
     * Each of them takes the middle of the free ids after the last new one,
     * until none is left there.
     */
    @Test(timeout = 20000)
    public void manyObjectsWithHighIds() throws Exception {
        for (int i = 0; i < 150; i++) {
            long last = store(0).get(0);
            Long next = stored.higherKey(last);
            long middle = last + ((next == null ? Long.MAX_VALUE : next) - last) / 2;

            if (middle != last) {
                store(middle);
            }
            if (i == 100) {
                restartArchive();
            }
        }

        store(0, 0, 0);
        assertAllStored();
    }

    @Test(timeout = 20000)
    public void aGivenIdAfterADeletion() throws Exception {
        LongList ids = store(0, 0, 0);
        delete(ids.get(1));
        store(ids.get(1));
        store(0, 0);
        assertAllStored();
    }

    @Test(timeout = 20000)
    public void aGivenIdAfterARestart() throws Exception {
        LongList ids = store(0, 0, 0);
        delete(ids.get(1));
        restartArchive();
        store(ids.get(1));
        store(0, 0);
        assertAllStored();
    }

    @Test(timeout = 20000)
    public void aGivenIdNextToAGeneratedOne() throws Exception {
        store(0, 1, 0); // The archive is empty
        long last = store(0).get(0);
        store(0, last + 1, 0, last + 2, last + 3);
        assertAllStored();
    }

    /**
     * ArchiveSync and the Directory service delete objects while others store
     * them, and the database does all of this later, one after the other.
     */
    @Test(timeout = 20000)
    public void aDeletionBeforeTheLastObjectIsWritten() throws Exception {
        ArchiveManager manager = archive.getArchiveManager();
        Long first = store(0).get(0);
        waitForDatabase();
        CountDownLatch deleted = new CountDownLatch(1);
        manager.getTransactionsProcessor().submitExternalTransactionExecutorTask(() -> {
            deleted.await();
            return null;
        });

        try {
            store(0);
            LongList ids = new LongList();
            ids.add(first);
            manager.removeEntries(TYPE, domain, ids, null);
            stored.remove(first);
            store(0);
        } finally {
            deleted.countDown();
        }

        assertAllStored();
    }

    @Test(timeout = 20000)
    public void theSameIdTwice() throws Exception {
        for (long id : new long[]{7, 1L << 32, Long.MAX_VALUE}) {
            try {
                store(id, id);
                Assert.fail("Two objects with the id " + id + " were accepted");
            } catch (DuplicateException ex) {
                // This is the declared error
            }
        }

        store(7, 7 + (1L << 32)); // The lower 32 bits are the same
        assertAllStored();
    }

    @Test(timeout = 20000)
    public void noIdWithoutTheDatabase() throws Exception {
        store(0);
        restartArchive();
        archive.getArchiveManager().getDbBackend().getConnection().close();

        try {
            store(0);
            Assert.fail("The object has an id, but it cannot be stored");
        } catch (MALException ex) {
            // The consumer gets an error
        }
    }

    /**
     * Stores one object with each of the given ids. An id of 0 asks for a new one.
     */
    private LongList store(final long... ids) throws MOErrorException, MALException {
        ArchiveDetailsList details = new ArchiveDetailsList();
        HeterogeneousList bodies = new HeterogeneousList();

        for (long id : ids) {
            details.add(new ArchiveDetails(id, null, Time.now(), new URI("rmi://localhost/provider")));
            bodies.add(new Identifier("Object " + ++numberOfBodies));
        }

        LongList returned = archive.store(true, TYPE, domain, details, bodies, null);
        Assert.assertEquals(ids.length, returned.size());

        for (int i = 0; i < ids.length; i++) {
            long id = returned.get(i);
            Assert.assertTrue("The new id is " + id, (ids[i] == 0) ? id > 0 : id == ids[i]);
            Assert.assertNull("Two objects have the id " + id, stored.put(id, bodies.get(i)));
        }

        return returned;
    }

    private void delete(final Long id) throws MOErrorException, MALException {
        LongList ids = new LongList();
        ids.add(id);
        archive.delete(TYPE, domain, ids, null);
        stored.remove(id);
    }

    private void assertAllStored() {
        for (Map.Entry<Long, Object> object : stored.entrySet()) {
            ArchivePersistenceObject found = archive.getArchiveManager()
                    .getPersistenceObject(TYPE, domain, object.getKey());
            Assert.assertNotNull("The object with the id " + object.getKey() + " is lost", found);
            Assert.assertEquals(object.getValue(), found.getObject());
        }

        Assert.assertEquals(stored.size(), archive.getArchiveManager().getAllObjIds(TYPE, domain).size());
    }

    private void restartArchive() throws Exception {
        stopArchive();
        startArchive();
    }

    private void startArchive() throws Exception {
        archive = new ArchiveProviderServiceImpl();
        archive.getArchiveManager().init();
        waitForDatabase();
    }

    private void stopArchive() throws Exception {
        waitForDatabase();
        archive.getArchiveManager().getDbBackend().getConnection().close();
    }

    private void waitForDatabase() throws ExecutionException, InterruptedException {
        archive.getArchiveManager().getTransactionsProcessor()
                .submitExternalTransactionExecutorTask(() -> null).get();
    }
}
