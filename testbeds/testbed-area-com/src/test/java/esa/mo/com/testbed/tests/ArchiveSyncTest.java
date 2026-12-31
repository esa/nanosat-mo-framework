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

import esa.mo.com.impl.archive.db.COMObjectEntity;
import esa.mo.com.impl.consumer.ArchiveSyncConsumerServiceImpl;
import esa.mo.com.impl.provider.ArchiveManager;
import esa.mo.com.impl.provider.ArchiveSyncProviderServiceImpl;
import esa.mo.com.impl.util.COMObjectStructure;
import esa.mo.com.impl.util.COMServicesProvider;
import esa.mo.com.testbed.SetUpCOMServices;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongPredicate;
import org.ccsds.moims.mo.com.archivesync.ArchiveSyncServiceInfo;
import org.ccsds.moims.mo.com.archivesync.consumer.ArchiveSyncAdapter;
import org.ccsds.moims.mo.com.archivesync.provider.RetrieveRangeAgainInteraction;
import org.ccsds.moims.mo.com.archivesync.provider.RetrieveRangeInteraction;
import org.ccsds.moims.mo.com.structures.ArchiveDetails;
import org.ccsds.moims.mo.com.structures.ArchiveDetailsList;
import org.ccsds.moims.mo.com.structures.ArchiveQuery;
import org.ccsds.moims.mo.com.structures.ObjectType;
import org.ccsds.moims.mo.com.structures.ObjectTypeList;
import org.ccsds.moims.mo.com.structures.QueryFilter;
import org.ccsds.moims.mo.mal.MALDecoder;
import org.ccsds.moims.mo.mal.MALEncoder;
import org.ccsds.moims.mo.mal.MALException;
import org.ccsds.moims.mo.mal.MOErrorException;
import org.ccsds.moims.mo.mal.TypeId;
import org.ccsds.moims.mo.mal.UnknownException;
import org.ccsds.moims.mo.mal.helpertools.connections.ConfigurationProviderSingleton;
import org.ccsds.moims.mo.mal.helpertools.connections.ConnectionProvider;
import org.ccsds.moims.mo.mal.helpertools.connections.SingleConnectionDetails;
import org.ccsds.moims.mo.mal.provider.MALInteraction;
import org.ccsds.moims.mo.mal.structures.Blob;
import org.ccsds.moims.mo.mal.structures.Composite;
import org.ccsds.moims.mo.mal.structures.Element;
import org.ccsds.moims.mo.mal.structures.HeterogeneousList;
import org.ccsds.moims.mo.mal.structures.Identifier;
import org.ccsds.moims.mo.mal.structures.IdentifierList;
import org.ccsds.moims.mo.mal.structures.LongList;
import org.ccsds.moims.mo.mal.structures.Time;
import org.ccsds.moims.mo.mal.structures.UInteger;
import org.ccsds.moims.mo.mal.structures.UIntegerList;
import org.ccsds.moims.mo.mal.structures.UOctet;
import org.ccsds.moims.mo.mal.structures.URI;
import org.ccsds.moims.mo.mal.structures.UShort;
import org.ccsds.moims.mo.mal.transport.MALMessage;
import org.ccsds.moims.mo.mal.transport.MALMessageHeader;
import org.ccsds.moims.mo.platform.structures.NearbyPosition;
import org.ccsds.moims.mo.platform.structures.Position;
import org.junit.After;
import org.junit.AfterClass;
import org.junit.Assert;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

/**
 * Tests that ArchiveSync brings all the objects of the provider's archive to the
 * consumer, or else leaves them in that archive. The provider is the real one,
 * behind a link that loses messages.
 */
public class ArchiveSyncTest {

    private static final ObjectType TYPE = new ObjectType(
            new UShort(200), new UShort(1), new UOctet((short) 1), new UShort(1));
    private static final int NUMBER_OF_OBJECTS = 300;
    private static final String CHUNK_SIZE_PROPERTY = "esa.nmf.archive.sync.chunk.size";

    private static final SetUpCOMServices harness = new SetUpCOMServices();
    private static ProviderBehindALossyLink provider;
    private static ArchiveSyncConsumerServiceImpl consumer;
    private static ArchiveWithADamagedObject archive;
    private static IdentifierList domain;

    private HeterogeneousList bodies;
    private LongList ids;

    @BeforeClass
    public static void setUpClass() throws Exception {
        System.setProperty("esa.nmf.archive.persistence.jdbc.url", "jdbc:sqlite::memory:");
        System.setProperty("esa.nmf.archive.sync.timeout", "1");
        // Within one process, the transport hands the messages over without encoding them
        System.setProperty("org.ccsds.moims.mo.mal.transport.gen.fastInProcessMessages", "false");
        harness.setUp();
        COMServicesProvider services = harness.getCOMServicesProvider();
        archive = new ArchiveWithADamagedObject();
        archive.init();
        // This runs after the start of the database: no object can be stored before
        archive.getTransactionsProcessor().submitExternalTransactionExecutorTask(() -> null).get();
        domain = ConfigurationProviderSingleton.getDomain();
        provider = new ProviderBehindALossyLink(services.getArchiveService().getConnection().getConnectionDetails());
        provider.init(archive);
        consumer = new ArchiveSyncConsumerServiceImpl(ConnectionProvider.getGlobalProvidersDetailsPrimary()
                .get(ArchiveSyncServiceInfo.ARCHIVESYNC_SERVICE_NAME));
    }

    @AfterClass
    public static void tearDownClass() {
        provider.close();
        harness.tearDown();
    }

    @Before
    public void storeObjects() throws MALException {
        provider.reset();
        archive.damagedObject = null;
        bodies = new HeterogeneousList();
        Random random = new Random(1);

        for (int i = 0; i < NUMBER_OF_OBJECTS; i++) {
            byte[] body = new byte[120];
            random.nextBytes(body); // This does not compress: 300 objects are almost 200 chunks
            bodies.add(new Blob(body));
        }

        ids = store(bodies);
    }

    @After
    public void deleteObjects() {
        archive.removeEntries(TYPE, domain, archive.getAllObjIds(TYPE, domain), null);
    }

    @Test(timeout = 20000)
    public void allTheObjectsAreRetrieved() {
        assertAllRetrieved(retrieve());
    }

    @Test(timeout = 20000)
    public void lostChunksAreRetrievedAgain() {
        provider.lostUpdates = index -> index % 10 == 0;

        assertAllRetrieved(retrieve());
    }

    @Test(timeout = 20000)
    public void theLostEndOfTheTransferIsRetrievedAgain() {
        provider.lostUpdates = index -> index == 7 || index > 100;
        provider.responseIsLost = true;

        assertAllRetrieved(retrieve());
    }

    @Test(timeout = 20000)
    public void aLostResponseIsNotWaitedForWithoutEnd() {
        provider.responseIsLost = true;

        assertAllRetrieved(retrieve());
    }

    /**
     * The provider deletes the objects once the consumer frees the transaction.
     */
    @Test(timeout = 20000)
    public void theObjectsStayInTheArchiveWhenTheyDoNotArrive() {
        provider.lostUpdates = index -> index == 3;
        provider.lostUpdatesAgain = index -> index == 3;

        Assert.assertNull(retrieve());
        Assert.assertEquals("times freed", 0, provider.freed.get());
        Assert.assertEquals(NUMBER_OF_OBJECTS, archive.getAllObjIds(TYPE, domain).size());
    }

    /**
     * The definition of an aggregation is stored without a provider once it has
     * been updated. One such object was enough for the provider to send none of
     * them, and the consumer then let it delete them all.
     */
    @Test(timeout = 20000)
    public void anObjectWithoutAProviderIsSentLikeTheOthers() {
        ArchiveDetailsList details = new ArchiveDetailsList();
        details.add(new ArchiveDetails(ids.get(100), null, Time.now(), null));
        HeterogeneousList body = new HeterogeneousList();
        body.add(bodies.get(100));
        archive.updateEntries(TYPE, domain, details, body, null);

        List<COMObjectStructure> objects = retrieve();
        Assert.assertNotNull("Nothing was retrieved", objects);
        Assert.assertEquals(NUMBER_OF_OBJECTS, objects.size());
        Assert.assertEquals("objects left in the archive", 0, archive.getAllObjIds(TYPE, domain).size());
    }

    /**
     * No service of the Platform area runs in this process, and its data types
     * are only known once its area is loaded.
     */
    @Test(timeout = 20000)
    public void theBodiesOfAllTheAreasOfTheNmfAreDecoded() throws MALException {
        NearbyPosition position = new NearbyPosition(new Identifier("Darmstadt"), "ESOC", 100f,
                new Position(49.87f, 8.62f, 144f));
        HeterogeneousList body = new HeterogeneousList();
        body.add(position);
        Long id = store(body).get(0);

        List<COMObjectStructure> objects = retrieve();
        Assert.assertNotNull("Nothing was retrieved", objects);
        Assert.assertEquals(NUMBER_OF_OBJECTS + 1, objects.size());
        COMObjectStructure last = objects.get(NUMBER_OF_OBJECTS);
        Assert.assertEquals(id, last.getObjId());
        Assert.assertEquals(position, last.getObject());
    }

    @Test(timeout = 20000)
    public void anObjectThatCannotBeEncodedStaysInTheArchive() {
        archive.damagedObject = ids.get(100);

        List<COMObjectStructure> objects = retrieve();
        Assert.assertNotNull("Nothing was retrieved", objects);
        Assert.assertEquals(NUMBER_OF_OBJECTS - 1, objects.size());
        LongList left = new LongList();
        left.add(ids.get(100));
        Assert.assertEquals("objects left in the archive", left, archive.getAllObjIds(TYPE, domain));
    }

    /**
     * A mission can have data types that the ground software does not know. It
     * cannot decode them, so the archive has the only copy of their values.
     */
    @Test(timeout = 20000)
    public void theObjectsStayInTheArchiveWhenABodyCannotBeDecoded() throws MALException {
        HeterogeneousList body = new HeterogeneousList();
        body.add(new TypeOfAMission());
        Long unknown = store(body).get(0);

        List<COMObjectStructure> objects = retrieve();
        Assert.assertNotNull("Nothing was retrieved", objects);
        Assert.assertEquals(NUMBER_OF_OBJECTS, objects.size());
        Assert.assertTrue(objects.stream().noneMatch(object -> object.getObjId().equals(unknown)));
        Assert.assertEquals("times freed", 0, provider.freed.get());
        Assert.assertEquals(NUMBER_OF_OBJECTS + 1, archive.getAllObjIds(TYPE, domain).size());
    }

    @Test(timeout = 20000)
    public void aChunkIsTheSameWhenItIsSentAgain() throws Exception {
        CollectedAgain again = retrieveAgain(0, 1, 2, 50);

        Assert.assertEquals(4, again.chunks.size());
        assertSentBefore(again, 0, 1, 2, 50);
    }

    @Test(timeout = 20000)
    public void aChunkAboveTheRangeOfAShortIsSentAgain() throws Exception {
        String chunkSize = System.getProperty(CHUNK_SIZE_PROPERTY);
        System.setProperty(CHUNK_SIZE_PROPERTY, "1");

        try {
            provider.lostUpdates = index -> true; // Only to save time
            CollectedAgain again = retrieveAgain(32767, 32768, 32769);

            Assert.assertTrue("Only " + provider.sent.size() + " chunks", provider.sent.size() > 32769);
            Assert.assertEquals(3, again.chunks.size());
            assertSentBefore(again, 32767, 32768, 32769);
        } finally {
            if (chunkSize == null) {
                System.clearProperty(CHUNK_SIZE_PROPERTY);
            } else {
                System.setProperty(CHUNK_SIZE_PROPERTY, chunkSize);
            }
        }
    }

    @Test(timeout = 20000)
    public void anIndexThatDoesNotExistIsLeftOut() throws Exception {
        CollectedAgain again = retrieveAgain(5, 1000000, 4294967295L, 6);

        Assert.assertNull("error", again.error);
        Assert.assertEquals(2, again.chunks.size());
        assertSentBefore(again, 5, 6);
    }

    private static void assertSentBefore(CollectedAgain again, long... indexes) {
        for (long index : indexes) {
            Assert.assertArrayEquals("chunk " + index, provider.sent.get(index), again.chunks.get(index));
        }
    }

    private void assertAllRetrieved(List<COMObjectStructure> objects) {
        Assert.assertNotNull("Nothing was retrieved", objects);
        Assert.assertEquals(NUMBER_OF_OBJECTS, objects.size());

        for (int i = 0; i < NUMBER_OF_OBJECTS; i++) {
            Assert.assertEquals("id of object " + i, ids.get(i), objects.get(i).getObjId());
            Assert.assertEquals("body of object " + i, bodies.get(i), objects.get(i).getObject());
        }

        Assert.assertEquals("times freed", 1, provider.freed.get());
        Assert.assertEquals("objects left in the archive", 0, archive.getAllObjIds(TYPE, domain).size());
    }

    private static List<COMObjectStructure> retrieve() {
        return consumer.retrieveCOMObjects(new Time(0), inAMinute(), types());
    }

    /**
     * Retrieves the range, and then the chunks with the given indexes again.
     */
    private static CollectedAgain retrieveAgain(long... indexes) throws Exception {
        CollectedAgain collected = new CollectedAgain();
        UIntegerList missing = new UIntegerList();

        for (long index : indexes) {
            missing.add(new UInteger(index));
        }

        Long ticket = consumer.getArchiveSyncStub().retrieveRange(
                new Time(0), inAMinute(), types(), new Identifier(""), collected);
        Assert.assertTrue("The transfer did not end", collected.first.await(15, TimeUnit.SECONDS));
        consumer.getArchiveSyncStub().asyncRetrieveRangeAgain(ticket, missing, collected);
        Assert.assertTrue("The second transfer did not end", collected.again.await(5, TimeUnit.SECONDS));
        return collected;
    }

    private static LongList store(HeterogeneousList bodies) throws MALException {
        ArchiveDetailsList details = new ArchiveDetailsList();

        for (int i = 0; i < bodies.size(); i++) {
            details.add(new ArchiveDetails(0L, null, Time.now(), new URI("rmi://localhost/provider")));
        }

        return archive.insertEntries(TYPE, domain, details, bodies, null);
    }

    private static ObjectTypeList types() {
        ObjectTypeList types = new ObjectTypeList();
        types.add(TYPE);
        return types;
    }

    private static Time inAMinute() {
        return new Time(System.currentTimeMillis() + 60000);
    }

    /**
     * An archive with an object whose provider is not known any more, if the test selects one.
     */
    private static class ArchiveWithADamagedObject extends ArchiveManager {

        private volatile Long damagedObject;

        @Override
        public ArrayList<COMObjectEntity> queryCOMObjectEntity(ObjectTypeList types, ArchiveQuery query,
                QueryFilter filter) {
            ArrayList<COMObjectEntity> objects = super.queryCOMObjectEntity(types, query, filter);
            objects.replaceAll(object -> object.getObjectId().equals(damagedObject) ? damaged(object) : object);
            return objects;
        }

        private static COMObjectEntity damaged(COMObjectEntity object) {
            return new COMObjectEntity(object.getObjectTypeId(), object.getDomainId(), object.getObjectId(),
                    object.getTimestamp().getValue(), 1000000, object.getRelatedLink(), object.getObjectEncoded());
        }
    }

    /**
     * The real provider, behind a link that loses the messages the test selects.
     */
    private static class ProviderBehindALossyLink extends ArchiveSyncProviderServiceImpl {

        private final Map<Long, byte[]> sent = new ConcurrentHashMap<>();
        private final AtomicInteger freed = new AtomicInteger();
        private volatile LongPredicate lostUpdates;
        private volatile LongPredicate lostUpdatesAgain;
        private volatile boolean responseIsLost;

        ProviderBehindALossyLink(SingleConnectionDetails connectionToArchiveService) {
            super(connectionToArchiveService);
        }

        void reset() {
            sent.clear();
            freed.set(0);
            lostUpdates = index -> false;
            lostUpdatesAgain = index -> false;
            responseIsLost = false;
        }

        @Override
        public void retrieveRange(Time from, Time until, ObjectTypeList objectTypes, Identifier compression,
                RetrieveRangeInteraction interaction) throws MALException {
            super.retrieveRange(from, until, objectTypes, compression,
                    new RetrieveRangeInteraction(interaction.getInteraction()) {
                @Override
                public MALMessage sendUpdate(Blob chunk, UInteger index) throws MALException {
                    sent.put(index.getValue(), chunk.getValue().clone());
                    return lostUpdates.test(index.getValue()) ? null : super.sendUpdate(chunk, index);
                }

                @Override
                public MALMessage sendResponse(UInteger numberOfChunks) throws MALException {
                    return responseIsLost ? null : super.sendResponse(numberOfChunks);
                }
            });
        }

        @Override
        public void retrieveRangeAgain(Long transactionTicket, UIntegerList missingIndexes,
                RetrieveRangeAgainInteraction interaction) throws UnknownException, MALException {
            super.retrieveRangeAgain(transactionTicket, missingIndexes,
                    new RetrieveRangeAgainInteraction(interaction.getInteraction()) {
                @Override
                public MALMessage sendUpdate(Blob chunk, UInteger index) throws MALException {
                    return lostUpdatesAgain.test(index.getValue()) ? null : super.sendUpdate(chunk, index);
                }
            });
        }

        @Override
        public void free(Long transactionTicket, MALInteraction interaction) throws UnknownException, MALException {
            freed.incrementAndGet();
            super.free(transactionTicket, interaction);
        }
    }

    /**
     * Collects the chunks that are sent again.
     */
    private static class CollectedAgain extends ArchiveSyncAdapter {

        private final Map<Long, byte[]> chunks = new ConcurrentHashMap<>();
        private final CountDownLatch first = new CountDownLatch(1);
        private final CountDownLatch again = new CountDownLatch(1);
        private volatile MOErrorException error;

        @Override
        public void retrieveRangeResponseReceived(MALMessageHeader msgHeader, UInteger numberOfChunks,
                Map qosProperties) {
            first.countDown();
        }

        @Override
        public void retrieveRangeAgainUpdateReceived(MALMessageHeader msgHeader, Blob chunk, UInteger index,
                Map qosProperties) {
            chunks.put(index.getValue(), chunk.getValue());
        }

        @Override
        public void retrieveRangeAgainResponseReceived(MALMessageHeader msgHeader, Map qosProperties) {
            again.countDown();
        }

        @Override
        public void retrieveRangeAgainUpdateErrorReceived(MALMessageHeader msgHeader, MOErrorException error,
                Map qosProperties) {
            this.error = error;
            again.countDown();
        }

        @Override
        public void retrieveRangeAgainResponseErrorReceived(MALMessageHeader msgHeader, MOErrorException error,
                Map qosProperties) {
            this.error = error;
            again.countDown();
        }
    }

    /**
     * A data type of an area that the consumer does not know.
     */
    private static class TypeOfAMission implements Composite {

        @Override
        public Element createElement() {
            return new TypeOfAMission();
        }

        @Override
        public TypeId getTypeId() {
            return new TypeId(200, 1, 1, 1);
        }

        @Override
        public void encode(MALEncoder encoder) throws MALException {
            encoder.encodeString("a value that only the archive has");
        }

        @Override
        public Element decode(MALDecoder decoder) throws MALException {
            throw new MALException("The consumer does not know this type");
        }
    }
}
