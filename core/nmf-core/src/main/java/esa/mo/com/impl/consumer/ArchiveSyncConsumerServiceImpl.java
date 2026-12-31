/* ----------------------------------------------------------------------------
 * Copyright (C) 2021      European Space Agency
 *                         European Space Operations Centre
 *                         Darmstadt
 *                         Germany
 * ----------------------------------------------------------------------------
 * System                : ESA NanoSat MO Framework
 * ----------------------------------------------------------------------------
 * Licensed under European Space Agency Public License (ESA-PL) Weak Copyleft - v2.4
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
package esa.mo.com.impl.consumer;

import org.ccsds.moims.mo.mal.MOErrorException;
import esa.mo.com.impl.sync.Dictionary;
import esa.mo.com.impl.sync.EncodeDecode;
import esa.mo.com.impl.util.COMObjectStructure;
import esa.mo.helpertools.misc.Const;
import java.net.MalformedURLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.ccsds.moims.mo.com.COMHelper;
import org.ccsds.moims.mo.com.archivesync.ArchiveSyncHelper;
import org.ccsds.moims.mo.com.archivesync.consumer.ArchiveSyncAdapter;
import org.ccsds.moims.mo.com.archivesync.consumer.ArchiveSyncStub;
import org.ccsds.moims.mo.com.structures.ObjectType;
import org.ccsds.moims.mo.com.structures.ObjectTypeList;
import org.ccsds.moims.mo.mal.MALContextFactory;
import org.ccsds.moims.mo.mal.MALElementsRegistry;
import org.ccsds.moims.mo.mal.MALException;
import org.ccsds.moims.mo.mal.MALStandardError;
import org.ccsds.moims.mo.mal.consumer.MALConsumer;
import org.ccsds.moims.mo.mal.helpertools.connections.SingleConnectionDetails;
import org.ccsds.moims.mo.mal.helpertools.misc.ConsumerServiceImpl;
import org.ccsds.moims.mo.mal.structures.Blob;
import org.ccsds.moims.mo.mal.structures.Identifier;
import org.ccsds.moims.mo.mal.structures.IntegerList;
import org.ccsds.moims.mo.mal.structures.StringList;
import org.ccsds.moims.mo.mal.structures.Time;
import org.ccsds.moims.mo.mal.transport.MALMessageHeader;
import org.ccsds.moims.mo.mc.MCHelper;
import org.ccsds.moims.mo.platform.PlatformHelper;
import org.ccsds.moims.mo.sm.SMHelper;

/**
 * Consumer of the COM ArchiveSync service.
 *
 * @author Cesar Coelho
 */
public class ArchiveSyncConsumerServiceImpl extends ConsumerServiceImpl {

    private static final Logger LOGGER = Logger.getLogger(ArchiveSyncConsumerServiceImpl.class.getName());

    // How often the missing chunks are requested in a row without getting any
    private static final int MAX_REQUESTS_IN_VAIN = 3;

    private final long timeout;
    private ArchiveSyncStub archiveSyncService = null;

    @Override
    public Object generateServiceStub(MALConsumer tmConsumer) {
        return new ArchiveSyncStub(tmConsumer);
    }

    @Override
    public Object getStub() {
        return this.getArchiveSyncStub();
    }

    /**
     * Returns the ArchiveSync service stub used to invoke operations on the provider.
     *
     * @return the ArchiveSync service stub
     */
    public ArchiveSyncStub getArchiveSyncStub() {
        return archiveSyncService;
    }

    /**
     * Creates the ArchiveSync service consumer with no authentication id nor local name prefix.
     *
     * @param connectionDetails the connection details of the ArchiveSync service provider
     * @throws MALException if the consumer cannot be created
     * @throws MalformedURLException if a provided URI is malformed
     */
    public ArchiveSyncConsumerServiceImpl(SingleConnectionDetails connectionDetails)
            throws MALException, MalformedURLException {
        this(connectionDetails, null, null);
    }

    /**
     * Creates the ArchiveSync service consumer and starts the consumer connection.
     *
     * @param connectionDetails the connection details of the ArchiveSync service provider
     * @param authenticationId the authentication id of the logged in user
     * @param localNamePrefix the prefix for the local name of the consumer
     * @throws MALException if the consumer cannot be created
     * @throws MalformedURLException if a provided URI is malformed
     */
    public ArchiveSyncConsumerServiceImpl(SingleConnectionDetails connectionDetails, Blob authenticationId,
            String localNamePrefix) throws MALException, MalformedURLException {
        this.connectionDetails = connectionDetails;

        // Close old connection
        if (tmConsumer != null) {
            try {
                tmConsumer.close();
            } catch (MALException ex) {
                Logger.getLogger(ArchiveSyncConsumerServiceImpl.class.getName()).log(Level.SEVERE, null, ex);
            }
        }

        tmConsumer = connection.startService(this.connectionDetails.getProviderURI(),
                this.connectionDetails.getBrokerURI(),
                this.connectionDetails.getDomain(),
                ArchiveSyncHelper.ARCHIVESYNC_SERVICE,
                authenticationId, localNamePrefix);

        this.archiveSyncService = new ArchiveSyncStub(tmConsumer);
        this.timeout = readTimeout();

        // The archive holds objects of all the services, also of those that nothing here consumes
        MALElementsRegistry registry = MALContextFactory.getElementsRegistry();
        registry.loadFullArea(COMHelper.COM_AREA);
        registry.loadFullArea(MCHelper.MC_AREA);
        registry.loadFullArea(SMHelper.SM_AREA);
        registry.loadFullArea(PlatformHelper.PLATFORM_AREA);
    }

    /**
     * Returns the longest time to wait for the next answer of the provider, in milliseconds.
     */
    private static long readTimeout() {
        String seconds = System.getProperty(Const.ARCHIVESYNC_TIMEOUT_PROPERTY, Const.ARCHIVESYNC_TIMEOUT_DEFAULT);

        try {
            if (Long.parseLong(seconds) > 0) {
                return TimeUnit.SECONDS.toMillis(Long.parseLong(seconds));
            }
        } catch (NumberFormatException ex) {
            // The default value is used, as for a number that is not positive
        }

        LOGGER.log(Level.WARNING, "The property {0} is not a number of seconds: {1}. Using the default value of {2}",
                new Object[]{Const.ARCHIVESYNC_TIMEOUT_PROPERTY, seconds, Const.ARCHIVESYNC_TIMEOUT_DEFAULT});
        return TimeUnit.SECONDS.toMillis(Long.parseLong(Const.ARCHIVESYNC_TIMEOUT_DEFAULT));
    }

    /**
     * Retrieves the COM objects of the given types created in the given time range from the
     * remote Archive via the ArchiveSync service.
     * <p>
     * Once all the objects are here, the provider is told so, and by default it then deletes them
     * from its Archive: the returned ones can be the only copy. If the retrieval fails, they all
     * stay there.
     * <p>
     * An object is left out if its body cannot be decoded, because its data type is not known here.
     * All the objects then stay in the Archive of the provider as well.
     * <p>
     * If the provider sends nothing new for some time, the missing part is requested again. The
     * retrieval fails when this does not help. The property {@code esa.nmf.archive.sync.timeout}
     * sets this time in seconds, and the default is 60.
     *
     * @param from the start of the time range (inclusive)
     * @param until the end of the time range (inclusive)
     * @param objTypes the COM object types to retrieve
     * @return the retrieved COM objects, or {@code null} if the retrieval failed
     */
    public ArrayList<COMObjectStructure> retrieveCOMObjects(Time from, Time until, ObjectTypeList objTypes) {
        ArchiveSyncGenAdapter adapter = new ArchiveSyncGenAdapter();

        try {
            archiveSyncService.asyncRetrieveRange(from, until, objTypes, new Identifier(""), adapter);
            receiveAllChunks(adapter);

            // The provider numbers the words of its dictionary again after a restart: none is kept here
            StubWithTimeout stub = new StubWithTimeout(tmConsumer, timeout);
            Set<ObjectType> undecodedTypes = new HashSet<>();
            ArrayList<COMObjectStructure> objs = EncodeDecode.decodeFromCompressedByteArrayList(
                    adapter.getReceivedChunks(), new Dictionary(), stub,
                    this.connectionDetails.getDomain(), undecodedTypes);

            if (!undecodedTypes.isEmpty()) {
                LOGGER.log(Level.WARNING, "The objects of these types are left out, because their bodies could "
                        + "not be decoded. All the objects stay in the Archive of the provider: {0}", undecodedTypes);
            } else if (objs != null && !objs.isEmpty()) { // NMF 6.0 sends none if it could not encode them
                free(stub, adapter.getInteractionTicket());
            }

            return objs;
        } catch (MOErrorException ex) {
            LOGGER.log(Level.SEVERE, "The COM objects could not be retrieved", ex);
        } catch (MALException ex) {
            LOGGER.log(Level.SEVERE, "The COM objects could not be retrieved", ex);
        } catch (InterruptedException ex) {
            LOGGER.log(Level.WARNING, "The retrieval of the COM objects was interrupted", ex);
            Thread.currentThread().interrupt();
        } finally {
            adapter.close();
        }

        return null;
    }

    /**
     * Waits for the chunks, and requests the ones that do not arrive again.
     */
    private void receiveAllChunks(ArchiveSyncGenAdapter adapter)
            throws MOErrorException, MALException, InterruptedException {
        int requestsInVain = 0;
        adapter.waitForChunks(timeout);

        while (!adapter.receivedAllChunks()) {
            if (adapter.getError() != null) {
                throw adapter.getError();
            }

            if (adapter.getInteractionTicket() == null) {
                throw new MALException("The provider did not answer within " + timeout + " ms");
            }

            if (requestsInVain == MAX_REQUESTS_IN_VAIN) {
                throw new MALException("The provider did not send the missing chunks");
            }

            LOGGER.log(Level.INFO, "Asking to retransmit the missing chunks.");
            adapter.startRequest();
            archiveSyncService.asyncRetrieveRangeAgain(adapter.getInteractionTicket(),
                    adapter.getMissingIndexes(), adapter);
            adapter.waitForChunks(timeout);
            requestsInVain = adapter.receivedNewChunks() ? 0 : requestsInVain + 1;
        }
    }

    private static void free(ArchiveSyncStub stub, Long interactionTicket) {
        try {
            stub.free(interactionTicket);
        } catch (MOErrorException ex) {
            LOGGER.log(Level.SEVERE, "The provider did not free the retrieved objects", ex);
        } catch (MALException ex) {
            LOGGER.log(Level.SEVERE, "The provider did not free the retrieved objects", ex);
        }
    }

    /**
     * A stub that waits for the answers of the provider for a limited time. The timeout of the MAL
     * is off by default.
     */
    private static class StubWithTimeout extends ArchiveSyncStub {

        private final long timeout;

        StubWithTimeout(MALConsumer consumer, long timeout) {
            super(consumer);
            this.timeout = timeout;
        }

        @Override
        public StringList getDictionary(IntegerList wordIds) throws MALStandardError, MALException {
            Answer answer = new Answer();
            asyncGetDictionary(wordIds, answer);
            return waitFor(answer.words);
        }

        @Override
        public void free(Long transactionTicket) throws MALStandardError, MALException {
            Answer answer = new Answer();
            asyncFree(transactionTicket, answer);
            waitFor(answer.freed);
        }

        private <T> T waitFor(CompletableFuture<T> answer) throws MALException {
            try {
                return answer.get(timeout, TimeUnit.MILLISECONDS);
            } catch (ExecutionException ex) {
                throw new MALException("The provider returned an error", ex.getCause());
            } catch (TimeoutException ex) {
                throw new MALException("The provider did not answer within " + timeout + " ms", ex);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new MALException("Interrupted while waiting for the provider", ex);
            }
        }
    }

    /**
     * The answer to getDictionary or free.
     */
    private static class Answer extends ArchiveSyncAdapter {

        private final CompletableFuture<StringList> words = new CompletableFuture<>();
        private final CompletableFuture<Void> freed = new CompletableFuture<>();

        @Override
        public void getDictionaryResponseReceived(MALMessageHeader msgHeader, StringList words, Map qosProperties) {
            this.words.complete(words);
        }

        @Override
        public void getDictionaryErrorReceived(MALMessageHeader msgHeader, MOErrorException error, Map qosProperties) {
            words.completeExceptionally(error);
        }

        @Override
        public void freeAckReceived(MALMessageHeader msgHeader, Map qosProperties) {
            freed.complete(null);
        }

        @Override
        public void freeErrorReceived(MALMessageHeader msgHeader, MOErrorException error, Map qosProperties) {
            freed.completeExceptionally(error);
        }
    }
}
