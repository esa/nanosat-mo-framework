/* ----------------------------------------------------------------------------
 * Copyright (C) 2021      European Space Agency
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
package esa.mo.com.impl.consumer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.ccsds.moims.mo.mal.DeliveryTimedoutException;
import org.ccsds.moims.mo.mal.MOErrorException;
import org.ccsds.moims.mo.mal.structures.Blob;
import org.ccsds.moims.mo.mal.structures.UInteger;
import org.ccsds.moims.mo.mal.structures.UIntegerList;

/**
 * Adapter that collects the COM objects returned by an ArchiveSync query.
 *
 * @author Cesar Coelho
 */
public class ArchiveSyncGenAdapter extends org.ccsds.moims.mo.com.archivesync.consumer.ArchiveSyncAdapter {

    // The most indexes in one request: a provider can declare more chunks than fit in the memory
    private static final int MAX_MISSING_INDEXES = 1000;

    private final Map<Integer, byte[]> receivedChunks;
    private Long interactionTicket = null;
    private UInteger numberOfChunks = null;
    private MOErrorException error = null;
    private long lastTimeReceived = System.nanoTime();
    private int chunksBeforeRequest = 0;
    private boolean requestEnded = false;
    private boolean closed = false;

    /**
     * Creates a new {@code ArchiveSyncGenAdapter}.
     */
    public ArchiveSyncGenAdapter() {
        this.receivedChunks = new HashMap<>();
    }

    /**
     * Creates a new {@code ArchiveSyncGenAdapter}.
     *
     * @param estimatedNumberOfChunks the estimated number of chunks
     */
    public ArchiveSyncGenAdapter(int estimatedNumberOfChunks) {
        this.receivedChunks = new HashMap<>(estimatedNumberOfChunks);
    }

    @Override
    public synchronized void retrieveRangeAckReceived(org.ccsds.moims.mo.mal.transport.MALMessageHeader msgHeader,
        Long interactionTicket, java.util.Map qosProperties) {
        this.interactionTicket = interactionTicket;
    }

    @Override
    public void retrieveRangeUpdateReceived(org.ccsds.moims.mo.mal.transport.MALMessageHeader msgHeader,
        Blob chunk, UInteger indexReceived, java.util.Map qosProperties) {
        addChunk(chunk, indexReceived);
    }

    @Override
    public synchronized void retrieveRangeResponseReceived(org.ccsds.moims.mo.mal.transport.MALMessageHeader msgHeader,
        UInteger numberOfChunks, java.util.Map qosProperties) {
        Logger.getLogger(ArchiveSyncGenAdapter.class.getName()).log(Level.INFO,
            "Received the last stage! The total number of chunks is: " + numberOfChunks);
        this.numberOfChunks = numberOfChunks;
        receivedChunks.keySet().removeIf(index -> !isPossible(index));
        requestEnded = true;
        notifyAll();
    }

    @Override
    public void retrieveRangeAckErrorReceived(org.ccsds.moims.mo.mal.transport.MALMessageHeader msgHeader,
            MOErrorException error, java.util.Map qosProperties) {
        errorReceived(error);
    }

    @Override
    public void retrieveRangeUpdateErrorReceived(org.ccsds.moims.mo.mal.transport.MALMessageHeader msgHeader,
            MOErrorException error, java.util.Map qosProperties) {
        errorReceived(error);
    }

    @Override
    public void retrieveRangeResponseErrorReceived(org.ccsds.moims.mo.mal.transport.MALMessageHeader msgHeader,
            MOErrorException error, java.util.Map qosProperties) {
        errorReceived(error);
    }

    @Override
    public void retrieveRangeAgainAckReceived(org.ccsds.moims.mo.mal.transport.MALMessageHeader msgHeader,
        java.util.Map qosProperties) {
        Logger.getLogger(ArchiveSyncGenAdapter.class.getName()).log(Level.INFO,
            "Received Acknowledgement from rerequest!");
    }

    @Override
    public void retrieveRangeAgainUpdateReceived(org.ccsds.moims.mo.mal.transport.MALMessageHeader msgHeader,
        Blob chunk, UInteger indexReceived, java.util.Map qosProperties) {
        addChunk(chunk, indexReceived);
    }

    @Override
    public synchronized void retrieveRangeAgainResponseReceived(
        org.ccsds.moims.mo.mal.transport.MALMessageHeader msgHeader, java.util.Map qosProperties) {
        Logger.getLogger(ArchiveSyncGenAdapter.class.getName()).log(Level.INFO, "Success from rerequest!");

        if (numberOfChunks == null && !receivedChunks.isEmpty()) {
            // The response with the number was lost, and everything until the end was sent again
            numberOfChunks = new UInteger(getLastKnownIndex().getValue() + 1);
        }

        requestEnded = true;
        notifyAll();
    }

    @Override
    public void retrieveRangeAgainAckErrorReceived(org.ccsds.moims.mo.mal.transport.MALMessageHeader msgHeader,
            MOErrorException error, java.util.Map qosProperties) {
        errorReceived(error);
    }

    @Override
    public void retrieveRangeAgainUpdateErrorReceived(org.ccsds.moims.mo.mal.transport.MALMessageHeader msgHeader,
            MOErrorException error, java.util.Map qosProperties) {
        errorReceived(error);
    }

    @Override
    public void retrieveRangeAgainResponseErrorReceived(org.ccsds.moims.mo.mal.transport.MALMessageHeader msgHeader,
            MOErrorException error, java.util.Map qosProperties) {
        errorReceived(error);
    }

    private synchronized void addChunk(Blob chunk, UInteger index) {
        if (closed || chunk == null || chunk.getValue().length == 0 || index == null || !isPossible(index.getValue())) {
            return;
        }

        if (receivedChunks.putIfAbsent((int) index.getValue(), chunk.getValue()) == null) {
            lastTimeReceived = System.nanoTime();
            notifyAll();
        }
    }

    private boolean isPossible(long index) {
        return index < Integer.MAX_VALUE && (numberOfChunks == null || index < numberOfChunks.getValue());
    }

    private synchronized void errorReceived(MOErrorException error) {
        if (error instanceof DeliveryTimedoutException) {
            return; // A long transfer: only the time without new chunks counts
        }

        this.error = error;
        notifyAll();
    }

    /**
     * Prepares for the answer of the next request. To be called before the request is sent.
     */
    synchronized void startRequest() {
        chunksBeforeRequest = receivedChunks.size();
        lastTimeReceived = System.nanoTime();
        requestEnded = false;
    }

    /**
     * Blocks until all the chunks are received, or the provider returned an error, or its answer
     * to the last request ended after some new chunks, or no new chunk came for the given time.
     *
     * @param timeout the longest time without a new chunk, in milliseconds
     * @throws InterruptedException if the thread is interrupted
     */
    synchronized void waitForChunks(long timeout) throws InterruptedException {
        while (!receivedAllChunks() && error == null && !(requestEnded && receivedNewChunks())) {
            long timeLeft = timeout - noUpdatesReceivedForThisDuration();

            if (timeLeft <= 0) {
                return;
            }

            wait(timeLeft);
        }
    }

    /**
     * Returns whether new chunks were received since the last request.
     *
     * @return true if there is at least one new chunk
     */
    synchronized boolean receivedNewChunks() {
        return receivedChunks.size() > chunksBeforeRequest;
    }

    /**
     * Returns the ticket of the interaction.
     *
     * @return the ticket, or null if the provider did not acknowledge the request
     */
    synchronized Long getInteractionTicket() {
        return interactionTicket;
    }

    /**
     * Lets go of the chunks. The MAL holds this adapter until the provider ends its answers, which
     * can be never.
     */
    synchronized void close() {
        closed = true;
        receivedChunks.clear();
    }

    /**
     * Blocks until the query response has been received, or the provider returned an error.
     *
     * @throws InterruptedException if the operation fails
     */
    public synchronized void waitUntilResponseReceived() throws InterruptedException {
        while (numberOfChunks == null && error == null) {
            wait();
        }
    }

    /**
     * Blocks until the query response is received, the provider returned an error, or the given
     * timeout elapses.
     *
     * @param waitThisMilliseconds the wait this milliseconds
     * @return the wait until response received
     * @throws InterruptedException if the operation fails
     */
    public synchronized boolean waitUntilResponseReceived(long waitThisMilliseconds) throws InterruptedException {
        long start = System.nanoTime();

        while (numberOfChunks == null && error == null) {
            long timeLeft = waitThisMilliseconds - millisecondsSince(start);

            if (timeLeft <= 0) {
                return false;
            }

            wait(timeLeft);
        }

        return numberOfChunks != null;
    }

    /**
     * Returns how long, in milliseconds, no updates have been received.
     *
     * @return the no updates received for this duration
     */
    public synchronized long noUpdatesReceivedForThisDuration() {
        return millisecondsSince(lastTimeReceived);
    }

    private static long millisecondsSince(long time) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - time);
    }

    /**
     * Returns the error that ended the last request.
     *
     * @return the error, or null if there is none
     */
    public synchronized MOErrorException getError() {
        return error;
    }

    /**
     * Returns whether the synchronization transaction has completed.
     *
     * @return the transaction completed
     */
    public synchronized boolean transactionCompleted() {
        return (numberOfChunks != null);
    }

    /**
     * Returns whether all the expected chunks have been received.
     *
     * @return the received all chunks
     */
    public synchronized boolean receivedAllChunks() {
        return numberOfChunks != null && receivedChunks.size() == numberOfChunks.getValue();
    }

    /**
     * Returns the highest index of the received chunks.
     *
     * @return the last known index, or 0 if there are no chunks
     */
    public synchronized UInteger getLastKnownIndex() {
        return new UInteger(receivedChunks.isEmpty() ? 0 : Collections.max(receivedChunks.keySet()));
    }

    /**
     * Returns the missing indexes, for the retrieveRangeAgain operation. There are at most 1000 of
     * them, so more can be missing. Without the response, the number of chunks is not known, and
     * the indexes are {@code [n, 0]}, which requests all the chunks from n on.
     *
     * @return the missing indexes
     */
    public synchronized UIntegerList getMissingIndexes() {
        UIntegerList missingIndexes = new UIntegerList();

        if (numberOfChunks == null) {
            missingIndexes.add(new UInteger(receivedChunks.isEmpty() ? 0 : getLastKnownIndex().getValue() + 1));
            missingIndexes.add(new UInteger(0));
            return missingIndexes;
        }

        for (long i = 0; i < numberOfChunks.getValue() && missingIndexes.size() < MAX_MISSING_INDEXES; i++) {
            if (!receivedChunks.containsKey((int) i)) {
                missingIndexes.add(new UInteger(i));
            }
        }

        return missingIndexes;
    }

    /**
     * Returns the received chunks, in the order of their indexes.
     *
     * @return the received chunks
     */
    public synchronized ArrayList<byte[]> getReceivedChunks() {
        return new ArrayList<>(new TreeMap<>(receivedChunks).values());
    }

}
