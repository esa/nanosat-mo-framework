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

import esa.mo.com.impl.archive.encoding.BinaryEncoder;
import esa.mo.com.impl.consumer.ArchiveSyncConsumerServiceImpl;
import esa.mo.com.impl.util.COMObjectStructure;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPOutputStream;
import org.ccsds.moims.mo.com.archivesync.ArchiveSyncHelper;
import org.ccsds.moims.mo.com.archivesync.body.GetTimeResponse;
import org.ccsds.moims.mo.com.archivesync.provider.ArchiveSyncInheritanceSkeleton;
import org.ccsds.moims.mo.com.archivesync.provider.RetrieveRangeAgainInteraction;
import org.ccsds.moims.mo.com.archivesync.provider.RetrieveRangeInteraction;
import org.ccsds.moims.mo.com.structures.ObjectType;
import org.ccsds.moims.mo.com.structures.ObjectTypeList;
import org.ccsds.moims.mo.mal.DeliveryTimedoutException;
import org.ccsds.moims.mo.mal.InternalException;
import org.ccsds.moims.mo.mal.MALException;
import org.ccsds.moims.mo.mal.UnknownException;
import org.ccsds.moims.mo.mal.helpertools.connections.ConnectionProvider;
import org.ccsds.moims.mo.mal.helpertools.helpers.HelperMisc;
import org.ccsds.moims.mo.mal.provider.MALInteraction;
import org.ccsds.moims.mo.mal.structures.Blob;
import org.ccsds.moims.mo.mal.structures.Identifier;
import org.ccsds.moims.mo.mal.structures.IntegerList;
import org.ccsds.moims.mo.mal.structures.StringList;
import org.ccsds.moims.mo.mal.structures.Time;
import org.ccsds.moims.mo.mal.structures.UInteger;
import org.ccsds.moims.mo.mal.structures.UIntegerList;
import org.ccsds.moims.mo.mal.structures.UOctet;
import org.ccsds.moims.mo.mal.structures.UShort;
import org.junit.After;
import org.junit.AfterClass;
import org.junit.Assert;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

/**
 * Tests that no answer of an ArchiveSync provider makes the consumer wait
 * without end, use up its memory, or free objects that it does not have.
 */
public class ArchiveSyncFaultyProviderTest {

    private static final Long TICKET = 1L;
    private static final long MAX_INDEX = 4294967295L;

    private static final ConnectionProvider connection = new ConnectionProvider();
    private static final FaultyProvider provider = new FaultyProvider();
    private static ArchiveSyncConsumerServiceImpl consumer;

    @BeforeClass
    public static void setUpClass() throws Exception {
        System.setProperty("esa.nmf.archive.sync.timeout", "1");
        System.setProperty("org.ccsds.moims.mo.mal.transport.gen.fastInProcessMessages", "false");
        HelperMisc.loadPropertiesFile();
        ConnectionProvider.resetURILinksFile();
        connection.startService(ArchiveSyncHelper.ARCHIVESYNC_SERVICE, false, provider);
        consumer = new ArchiveSyncConsumerServiceImpl(connection.getConnectionDetails());
    }

    @AfterClass
    public static void tearDownClass() {
        connection.closeAll();
    }

    @Before
    public void answerWithoutFaults() throws Exception {
        provider.answers = new Answers();
        provider.requestsAgain.set(0);
        provider.freed.set(0);
    }

    @After
    public void releaseTheProvider() {
        provider.answers.released.countDown();
    }

    @Test(timeout = 20000)
    public void theObjectsOfAProviderWithoutFaultsAreRetrieved() {
        assertRetrieved("rmi://localhost/provider");
        Assert.assertEquals("times freed", 1, provider.freed.get());
    }

    @Test(timeout = 20000)
    public void aProviderThatDoesNotAnswerIsNotWaitedForWithoutEnd() throws Exception {
        provider.answers = new Answers() {
            @Override
            void toRetrieveRange(RetrieveRangeInteraction interaction) throws MALException {
                waitForTheEndOfTheTest();
            }
        };

        Assert.assertNull(retrieve());
    }

    @Test(timeout = 20000)
    public void anErrorEndsTheRetrieval() throws Exception {
        provider.answers = new Answers() {
            @Override
            void toRetrieveRange(RetrieveRangeInteraction interaction) throws MALException {
                interaction.sendAcknowledgement(TICKET);
                interaction.sendError(new InternalException("The archive could not be read"));
            }
        };

        Assert.assertNull(retrieve());
        Assert.assertEquals("requests for missing chunks", 0, provider.requestsAgain.get());
        Assert.assertEquals("times freed", 0, provider.freed.get());
    }

    /**
     * The timeout of the MAL is for the whole transfer, which can take long.
     */
    @Test(timeout = 20000)
    public void aTimeoutOfTheTransferDoesNotEndTheRetrieval() throws Exception {
        provider.answers = new Answers() {
            @Override
            void toRetrieveRange(RetrieveRangeInteraction interaction) throws MALException {
                interaction.sendAcknowledgement(TICKET);
                interaction.sendUpdate(new Blob(chunks.get(0)), new UInteger(0));
                interaction.sendError(new DeliveryTimedoutException("The transfer takes too long"));
            }

            @Override
            void toRetrieveRangeAgain(UIntegerList indexes, RetrieveRangeAgainInteraction interaction)
                    throws MALException {
                interaction.sendAcknowledgement();

                for (int i = (int) indexes.get(0).getValue(); i < chunks.size(); i++) {
                    interaction.sendUpdate(new Blob(chunks.get(i)), new UInteger(i));
                }

                interaction.sendResponse();
            }
        };

        assertRetrieved("rmi://localhost/provider");
        Assert.assertEquals("requests for missing chunks", 1, provider.requestsAgain.get());
    }

    @Test(timeout = 20000)
    public void anUnknownTicketEndsTheRetrieval() throws Exception {
        provider.answers = new Answers() {
            @Override
            void toRetrieveRange(RetrieveRangeInteraction interaction) throws MALException {
                interaction.sendAcknowledgement(TICKET);
                interaction.sendUpdate(new Blob(chunks.get(0)), new UInteger(0));
                interaction.sendResponse(new UInteger(chunks.size()));
            }

            @Override
            void toRetrieveRangeAgain(UIntegerList indexes, RetrieveRangeAgainInteraction interaction)
                    throws UnknownException, MALException {
                throw new UnknownException("The ticket is not known");
            }
        };

        Assert.assertNull(retrieve());
        Assert.assertEquals("requests for missing chunks", 1, provider.requestsAgain.get());
        Assert.assertEquals("times freed", 0, provider.freed.get());
    }

    @Test(timeout = 20000)
    public void chunksThatNeverComeAreNotAskedForWithoutEnd() throws Exception {
        provider.answers = new Answers() {
            @Override
            void toRetrieveRange(RetrieveRangeInteraction interaction) throws MALException {
                interaction.sendAcknowledgement(TICKET);
                interaction.sendUpdate(new Blob(chunks.get(0)), new UInteger(0));
                interaction.sendResponse(new UInteger(chunks.size()));
            }

            @Override
            void toRetrieveRangeAgain(UIntegerList indexes, RetrieveRangeAgainInteraction interaction)
                    throws MALException {
                interaction.sendAcknowledgement();
                interaction.sendUpdate(new Blob(chunks.get(0)), new UInteger(0)); // Not new
                interaction.sendResponse();
            }
        };

        Assert.assertNull(retrieve());
        Assert.assertEquals("requests for missing chunks", 3, provider.requestsAgain.get());
        Assert.assertEquals("times freed", 0, provider.freed.get());
    }

    @Test(timeout = 20000)
    public void aHugeNumberOfChunksDoesNotUseUpTheMemory() throws Exception {
        final List<Integer> askedFor = new ArrayList<>();
        provider.answers = new Answers() {
            @Override
            void toRetrieveRange(RetrieveRangeInteraction interaction) throws MALException {
                interaction.sendAcknowledgement(TICKET);
                interaction.sendResponse(new UInteger(MAX_INDEX));
            }

            @Override
            void toRetrieveRangeAgain(UIntegerList indexes, RetrieveRangeAgainInteraction interaction)
                    throws MALException {
                askedFor.add(indexes.size());
                interaction.sendAcknowledgement();
                interaction.sendResponse();
            }
        };

        Assert.assertNull(retrieve());
        Assert.assertEquals("chunks asked for in each request", Arrays.asList(1000, 1000, 1000), askedFor);
        Assert.assertEquals("times freed", 0, provider.freed.get());
    }

    @Test(timeout = 20000)
    public void uselessChunksAreIgnored() throws Exception {
        provider.answers = new Answers() {
            @Override
            void toRetrieveRange(RetrieveRangeInteraction interaction) throws MALException {
                interaction.sendAcknowledgement(TICKET);
                interaction.sendUpdate(null, new UInteger(0));
                interaction.sendUpdate(new Blob(new byte[0]), new UInteger(1));
                interaction.sendUpdate(new Blob(new byte[10]), null);
                interaction.sendUpdate(new Blob(new byte[10]), new UInteger(chunks.size()));
                interaction.sendUpdate(new Blob(new byte[10]), new UInteger(MAX_INDEX));

                for (int i = chunks.size() - 1; i >= 0; i--) {
                    interaction.sendUpdate(new Blob(chunks.get(i)), new UInteger(i));
                }

                interaction.sendUpdate(new Blob(new byte[10]), new UInteger(0)); // The first one counts
                interaction.sendResponse(new UInteger(chunks.size()));
            }
        };

        assertRetrieved("rmi://localhost/provider");
    }

    @Test(timeout = 20000)
    public void damagedObjectsAreNotFreed() throws Exception {
        provider.answers.chunks.get(3)[5] ^= 1;

        Assert.assertNull(retrieve());
        Assert.assertEquals("times freed", 0, provider.freed.get());
    }

    /**
     * The provider of 6.0 sends no chunks when it cannot encode one of the
     * objects, and it deletes all of them when the consumer frees them.
     */
    @Test(timeout = 20000)
    public void anAnswerWithoutObjectsIsNotFreed() throws Exception {
        provider.answers.chunks.clear();

        Assert.assertEquals(0, retrieve().size());
        Assert.assertEquals("times freed", 0, provider.freed.get());
    }

    @Test(timeout = 20000)
    public void theObjectsAreReturnedAlsoWhenTheProviderDoesNotConfirmTheFree() throws Exception {
        provider.answers = new Answers() {
            @Override
            void toFree() {
                waitForTheEndOfTheTest();
            }
        };

        assertRetrieved("rmi://localhost/provider");
    }

    @Test(timeout = 20000)
    public void theDictionaryIsNotWaitedForWithoutEnd() throws Exception {
        provider.answers = new Answers() {
            @Override
            StringList toGetDictionary(IntegerList wordIds) {
                waitForTheEndOfTheTest();
                return new StringList();
            }
        };

        Assert.assertNull(retrieve());
        Assert.assertEquals("times freed", 0, provider.freed.get());
    }

    /**
     * The provider numbers the words of its dictionary again after a restart.
     */
    @Test(timeout = 20000)
    public void theDictionaryOfAnEarlierRetrievalIsNotUsed() throws Exception {
        assertRetrieved("rmi://localhost/provider");

        provider.answers = new Answers() {
            @Override
            StringList toGetDictionary(IntegerList wordIds) {
                StringList words = new StringList();
                words.add("rmi://localhost/another");
                return words;
            }
        };

        assertRetrieved("rmi://localhost/another");
    }

    private static List<COMObjectStructure> retrieve() {
        return consumer.retrieveCOMObjects(new Time(0), Time.now(), new ObjectTypeList());
    }

    private static void assertRetrieved(String providerURI) {
        List<COMObjectStructure> objects = retrieve();
        Assert.assertNotNull("Nothing was retrieved", objects);
        Assert.assertEquals(Answers.NUMBER_OF_OBJECTS, objects.size());

        for (int i = 0; i < objects.size(); i++) {
            Assert.assertEquals(Long.valueOf(i + 1), objects.get(i).getObjId());
            Assert.assertEquals(new Identifier("object " + i), objects.get(i).getObject());
            Assert.assertEquals(providerURI, objects.get(i).getProviderURI().getValue());
        }
    }

    private static class FaultyProvider extends ArchiveSyncInheritanceSkeleton {

        private final AtomicInteger requestsAgain = new AtomicInteger();
        private final AtomicInteger freed = new AtomicInteger();
        private volatile Answers answers;

        @Override
        public GetTimeResponse getTime(MALInteraction interaction) {
            return new GetTimeResponse(Time.now(), new Time(0));
        }

        @Override
        public void retrieveRange(Time from, Time until, ObjectTypeList objectTypes, Identifier compression,
                RetrieveRangeInteraction interaction) throws MALException {
            answers.toRetrieveRange(interaction);
        }

        @Override
        public void retrieveRangeAgain(Long interactionTicket, UIntegerList missingIndexes,
                RetrieveRangeAgainInteraction interaction) throws UnknownException, MALException {
            requestsAgain.incrementAndGet();
            answers.toRetrieveRangeAgain(missingIndexes, interaction);
        }

        @Override
        public StringList getDictionary(IntegerList wordIds, MALInteraction interaction) {
            return answers.toGetDictionary(wordIds);
        }

        @Override
        public void free(Long transactionTicket, MALInteraction interaction) {
            freed.incrementAndGet();
            answers.toFree();
        }
    }

    /**
     * The answers of a provider without faults. A test overrides what goes wrong.
     */
    private static class Answers {

        private static final int NUMBER_OF_OBJECTS = 20;
        private static final int CHUNK_SIZE = 20;

        protected final List<byte[]> chunks = new ArrayList<>();
        private final CountDownLatch released = new CountDownLatch(1);

        Answers() throws IOException, MALException {
            byte[] data = encodeObjects();

            for (int from = 0; from < data.length; from += CHUNK_SIZE) {
                chunks.add(Arrays.copyOfRange(data, from, Math.min(from + CHUNK_SIZE, data.length)));
            }
        }

        void toRetrieveRange(RetrieveRangeInteraction interaction) throws MALException {
            interaction.sendAcknowledgement(TICKET);

            for (int i = 0; i < chunks.size(); i++) {
                interaction.sendUpdate(new Blob(chunks.get(i)), new UInteger(i));
            }

            interaction.sendResponse(new UInteger(chunks.size()));
        }

        void toRetrieveRangeAgain(UIntegerList indexes, RetrieveRangeAgainInteraction interaction)
                throws UnknownException, MALException {
            interaction.sendAcknowledgement();

            for (UInteger index : indexes) {
                interaction.sendUpdate(new Blob(chunks.get((int) index.getValue())), index);
            }

            interaction.sendResponse();
        }

        StringList toGetDictionary(IntegerList wordIds) {
            StringList words = new StringList();
            words.add("rmi://localhost/provider");
            return words;
        }

        void toFree() {
        }

        void waitForTheEndOfTheTest() {
            try {
                released.await(30, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }

        /**
         * Encodes objects as the provider does: compressed, after their uncompressed size.
         */
        private static byte[] encodeObjects() throws IOException, MALException {
            ByteArrayOutputStream uncompressed = new ByteArrayOutputStream();
            BinaryEncoder encoder = new BinaryEncoder(uncompressed);

            for (int i = 0; i < NUMBER_OF_OBJECTS; i++) {
                Identifier object = new Identifier("object " + i);
                ByteArrayOutputStream body = new ByteArrayOutputStream();
                BinaryEncoder bodyEncoder = new BinaryEncoder(body);
                bodyEncoder.encodeLong(object.getTypeId().getTypeId());
                bodyEncoder.encodeNullableElement(object);

                encoder.encodeShort((short) 1); // The word of the provider in the dictionary
                encoder.encodeElement(new ObjectType(
                        new UShort(200), new UShort(1), new UOctet((short) 1), new UShort(1)));
                encoder.encodeNullableLong(null);
                encoder.encodeNullableBlob(new Blob(body.toByteArray()));
                encoder.encodeLong(i + 1L);
                encoder.encodeTime(Time.now());
            }

            ByteArrayOutputStream compressed = new ByteArrayOutputStream();
            new DataOutputStream(compressed).writeInt(uncompressed.size());

            try (GZIPOutputStream gzip = new GZIPOutputStream(compressed)) {
                gzip.write(uncompressed.toByteArray());
            }

            return compressed.toByteArray();
        }
    }
}
