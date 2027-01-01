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
package esa.mo.com.impl.archive.db;

import esa.mo.com.impl.archive.fast.FastDomain;
import esa.mo.com.impl.archive.fast.FastObjectType;
import esa.mo.com.impl.archive.fast.FastProviderURI;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.ccsds.moims.mo.com.structures.ArchiveQuery;
import org.ccsds.moims.mo.com.structures.QueryFilter;
import org.ccsds.moims.mo.mal.MALException;
import org.ccsds.moims.mo.mal.structures.IntegerList;
import org.ccsds.moims.mo.mal.structures.LongList;

/**
 * The Transactions Processor is responsible for executing the transactions with
 * the database. It has a single thread executor for orderly executing the
 * interactions with the database. All the writes that wait for the database are
 * executed in one single transaction, because a transaction takes about as long
 * for one object as for a thousand.
 */
public class TransactionsProcessor {

    /** The logger. */
    public static Logger LOGGER = Logger.getLogger(TransactionsProcessor.class.getName());
    /** The db backend. */
    public final DatabaseBackend dbBackend;

    /** How long a write is tried again while another process has locked the database. */
    private static final long MAXIMUM_LOCK_TIME = TimeUnit.SECONDS.toNanos(60);
    private static final long LOCK_RETRY_TIME = TimeUnit.MILLISECONDS.toNanos(100);

    /**
     * How much may wait for the database, in bytes. Who writes more has to wait
     * too, so that the objects cannot fill the memory.
     */
    private static final int MAXIMUM_WAITING_SIZE = 4 * 1024 * 1024;

    private final FastObjectType objectTypes;
    private final FastDomain domains;
    private final FastProviderURI providers;

    // This executor is responsible for the interactions with the db
    // Guarantees sequential order
    private final ExecutorService dbTransactionsExecutor = Executors.newSingleThreadExecutor(new DBThreadFactory(
        "Archive_DBTransactionsProcessor"));

    private final Semaphore space = new Semaphore(MAXIMUM_WAITING_SIZE, true);
    private final Object lock = new Object();
    /** The last task of the executor, if it writes objects and has not started yet. Guarded by the lock. */
    private WaitingWrites waitingWrites;

    /**
     * Creates a new {@code TransactionsProcessor}.
     *
     * @param dbBackend the database backend
     * @param objectTypes the object types
     * @param domains the domains
     * @param providers the providers
     */
    public TransactionsProcessor(DatabaseBackend dbBackend, FastObjectType objectTypes,
            FastDomain domains, FastProviderURI providers) {
        this.dbBackend = dbBackend;
        this.objectTypes = objectTypes;
        this.domains = domains;
        this.providers = providers;
    }

    /**
     * Submits a task to the single-threaded database-transactions executor.
     *
     * @param task the task
     */
    public void submitExternalTaskDBTransactions(final Runnable task) {
        synchronized (lock) {
            waitingWrites = null;
            dbTransactionsExecutor.execute(task);
        }
    }

    /**
     * Submits a task to the external transaction executor.
     *
     * @param <T> the result type of the task
     * @param task the task to submit
     * @return a future holding the task result
     */
    public <T> Future<T> submitExternalTransactionExecutorTask(final Callable<T> task) {
        return this.submit(task);
    }

    /**
     * Submits a task that is no write. The writes that come after it go into
     * another transaction, so that the order is kept.
     */
    private <T> Future<T> submit(final Callable<T> task) {
        synchronized (lock) {
            waitingWrites = null;
            return dbTransactionsExecutor.submit(task);
        }
    }

    /**
     * Hands objects over to the thread that writes them to the database, and
     * waits if too much is waiting there already.
     */
    private void write(final List<ObjectWrite> writes) {
        if (writes.isEmpty()) {
            return;
        }

        long size = 0;
        for (ObjectWrite write : writes) {
            size += write.getSize();
        }

        // A list that is larger than the maximum waits until nothing else does
        final int neededSpace = (int) Math.min(size, MAXIMUM_WAITING_SIZE);
        space.acquireUninterruptibly(neededSpace);

        synchronized (lock) {
            if (waitingWrites == null) {
                final WaitingWrites newWrites = new WaitingWrites(this);
                dbTransactionsExecutor.execute(() -> this.run(newWrites));
                waitingWrites = newWrites;
            }
            waitingWrites.add(writes, neededSpace);
        }
    }

    private void run(final WaitingWrites writes) {
        synchronized (lock) {
            if (waitingWrites == writes) {
                waitingWrites = null; // Nothing can be added any more
            }
        }

        try {
            writes.write();
        } finally {
            space.release(writes.getSize());
        }
    }

    /**
     * Runs the given writes in one transaction. If they fail, nothing of them is
     * left in the database. If another process has locked the database, they are
     * tried again for some time. Only the thread that executes the transactions
     * may call this.
     *
     * @param writes the writes
     * @throws SQLException if the writes failed
     */
    public void runInTransaction(final Writes writes) throws SQLException {
        final Connection c = dbBackend.getConnection();
        final long lastTry = System.nanoTime() + MAXIMUM_LOCK_TIME;

        while (true) {
            boolean committed = false;
            try {
                c.setAutoCommit(false);
                writes.run();
                c.commit();
                committed = true;
                return;
            } catch (SQLException ex) {
                if (!dbBackend.isLocked(ex) || System.nanoTime() > lastTry) {
                    throw ex;
                }
            } finally {
                this.endTransaction(c, committed);
            }

            LockSupport.parkNanos(LOCK_RETRY_TIME);
        }
    }

    private void endTransaction(final Connection c, final boolean committed) {
        objectTypes.endTransaction(committed);
        domains.endTransaction(committed);
        providers.endTransaction(committed);

        try {
            if (!committed) {
                c.rollback();
            }
        } catch (SQLException ex) {
            // SQLite has already done it, for example because the disk is full
            LOGGER.log(Level.FINE, "The transaction is already rolled back", ex);
        }

        try {
            c.setAutoCommit(true);
        } catch (SQLException ex) {
            LOGGER.log(Level.FINE, "There is no transaction to end", ex);
        }
    }

    /**
     * Writes the type, the domain and the provider of an object, if they are not
     * in the database yet, as part of the transaction of the object.
     */
    void writeNewEntries(final COMObjectEntity obj) throws SQLException {
        objectTypes.writeIfNew(obj.getObjectTypeId());
        domains.writeIfNew(obj.getDomainId());
        providers.writeIfNew(obj.getProviderURI());
    }

    /**
     * Returns the text that describes an object in the log.
     */
    String describe(final Integer objTypeId, final Integer domainId, final Long objId) {
        String key;

        try {
            key = "type " + objectTypes.getObjectType(objTypeId) + ", domain " + domains.getDomain(domainId);
        } catch (Exception ex) { // One of them is not known
            key = "type id " + objTypeId + ", domain id " + domainId;
        }

        return "object " + objId + ", " + key;
    }

    /**
     * Returns the com object.
     *
     * @param objTypeId the object type id
     * @param domainId the domain id
     * @param objId the object id
     * @return the com object
     */
    public COMObjectEntity getCOMObject(final Integer objTypeId, final Integer domainId, final Long objId) {
        LongList ids = new LongList();
        ids.add(objId);
        Future<List<COMObjectEntity>> future = this.submit(new CallableGetCOMObjects(this, ids,
            domainId, objTypeId));

        try {
            List<COMObjectEntity> ret = future.get();
            if (ret.size() == 1) {
                return ret.get(0);
            } else {
                return null;
            }
        } catch (InterruptedException | ExecutionException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
        }

        return null;
    }

    /**
     * Returns whether a COM object with the given type, domain and id exists.
     *
     * @param objTypeId the object type id
     * @param domain the domain
     * @param objId the object id
     * @return {@code true} if it exists
     */
    public boolean existsCOMObject(final Integer objTypeId, final Integer domain, final Long objId) {
        return (getCOMObject(objTypeId, domain, objId) != null);
    }

    /**
     * Returns the com objects.
     *
     * @param objTypeId the object type id
     * @param domainId the domain id
     * @param ids the ids
     * @return the com objects
     */
    public List<COMObjectEntity> getCOMObjects(final Integer objTypeId, final Integer domainId, final LongList ids) {
        Future<List<COMObjectEntity>> future = this.submit(new CallableGetCOMObjects(this, ids,
            domainId, objTypeId));

        try {
            return future.get();
        } catch (InterruptedException | ExecutionException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
        }

        return null;
    }

    /**
     * Returns the all com objects.
     *
     * @param objTypeId the object type id
     * @param domainId the domain id
     * @return all the COM objects
     */
    public List<COMObjectEntity> getAllCOMObjects(final Integer objTypeId, final Integer domainId) {
        IntegerList types = new IntegerList();
        types.add(objTypeId);
        IntegerList domains = new IntegerList();
        domains.add(domainId);
        ArchiveQuery archiveQuery = new ArchiveQuery(null, null, 0L, null, null, null, null);
        CallableSelectQuery query = new CallableSelectQuery(this, types, archiveQuery, domains, null, null);
        Future<ArrayList<COMObjectEntity>> future = this.submit(query);

        try {
            return future.get();
        } catch (InterruptedException | ExecutionException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
        }

        return null;
    }

    /**
     * Returns the all com objects ids.
     *
     * @param objTypeId the object type id
     * @param domainId the domain id
     * @return all the COM object ids
     */
    public LongList getAllCOMObjectsIds(final Integer objTypeId, final Integer domainId) {
        Future<LongList> future = this.submit(
                new CallableGetAllCOMObjectIds(this, domainId, objTypeId)
        );

        try {
            return future.get();
        } catch (InterruptedException | ExecutionException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
        }

        return null;
    }

    /**
     * Returns the highest id, up to a limit, of the COM objects with the given
     * type and domain. The objects that are still to be written count too.
     *
     * @param objTypeId the object type id
     * @param domainId the domain id
     * @param limit the limit
     * @return the highest id, or 0 if no object has an id from 1 to the limit
     * @throws MALException if the database cannot be read
     */
    public long getHighestCOMObjectId(final Integer objTypeId, final Integer domainId,
            final long limit) throws MALException {
        Future<Long> future = this.submit(
                new CallableGetHighestCOMObjectId(this, domainId, objTypeId, limit)
        );

        try {
            return future.get();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new MALException("The thread was interrupted while reading the highest object id!", ex);
        } catch (ExecutionException ex) {
            throw new MALException("The highest object id could not be read!", ex);
        }
    }

    /**
     * Inserts the given COM objects. They are written later; if too much is
     * waiting for the database, this method waits too.
     *
     * @param perObjs the per objs
     */
    public void insert(final ArrayList<COMObjectEntity> perObjs) {
        final List<ObjectWrite> writes = new ArrayList<>(perObjs.size());
        for (COMObjectEntity obj : perObjs) {
            writes.add(new ObjectWrite.Insert(obj));
        }
        this.write(writes);
    }

    /**
     * Removes the COM objects with the given ids. They are removed later; if too
     * much is waiting for the database, this method waits too.
     *
     * @param objTypeId the object type id
     * @param domainId the domain id
     * @param objIds the object ids
     */
    public void remove(final Integer objTypeId, final Integer domainId, final LongList objIds) {
        final List<ObjectWrite> writes = new ArrayList<>(objIds.size());
        for (Long objId : objIds) {
            writes.add(new ObjectWrite.Remove(objTypeId, domainId, objId));
        }
        this.write(writes);
    }

    /**
     * Updates the given COM objects. They are written later; if too much is
     * waiting for the database, this method waits too.
     *
     * @param newObjs the new objs
     */
    public void update(final ArrayList<COMObjectEntity> newObjs) {
        final List<ObjectWrite> writes = new ArrayList<>(newObjs.size());
        for (COMObjectEntity obj : newObjs) {
            writes.add(new ObjectWrite.Update(obj));
        }
        this.write(writes);
    }

    /**
     * Queries the COM objects matching the given types and archive query.
     *
     * @param objTypeIds the obj type ids
     * @param archiveQuery the archive query
     * @param domainIds the domain ids
     * @param providerURIId the provider uri id
     * @param filter the filter
     * @return the matching objects
     */
    public ArrayList<COMObjectEntity> query(final IntegerList objTypeIds,
            final ArchiveQuery archiveQuery, final IntegerList domainIds,
            final Integer providerURIId, final QueryFilter filter) {
        final CallableSelectQuery task = new CallableSelectQuery(this, objTypeIds, archiveQuery,
                domainIds, providerURIId, filter);

        Future<ArrayList<COMObjectEntity>> future = this.submit(task);

        try {
            return future.get();
        } catch (InterruptedException | ExecutionException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
        }

        return null;
    }

    /**
     * Deletes the COM objects matching the given query and returns the number deleted.
     *
     * @param objTypeIds the obj type ids
     * @param archiveQuery the archive query
     * @param domainIds the domain ids
     * @param providerURIId the provider uri id
     * @param filter the filter
     * @return the number of affected objects
     */
    public int delete(final IntegerList objTypeIds,
            final ArchiveQuery archiveQuery, final IntegerList domainIds,
            final Integer providerURIId, final QueryFilter filter) {
        final CallableDeleteQuery task = new CallableDeleteQuery(this, objTypeIds, archiveQuery,
                domainIds, providerURIId, filter);

        Future<Integer> future = this.submit(task);

        try {
            return future.get();
        } catch (InterruptedException | ExecutionException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
        }

        return 0;
    }

    /**
     * Clears the main COM objects table.
     *
     * @param task the task
     */
    public void resetMainTable(final Callable<?> task) {
        Future<?> f = this.submit(task);
        LOGGER.info("Reset table submitted!");

        try {
            f.get();
            LOGGER.info("Reset table callback!");
        } catch (InterruptedException | ExecutionException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
        }
    }

    /**
     * Waits until the database interactions so far are done.
     */
    public void stopInteractions() {
        Future<?> future = this.submit(() -> null);

        try {
            future.get();
        } catch (InterruptedException | ExecutionException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
        }
    }

    /**
     * Writes to the database, which can fail.
     */
    @FunctionalInterface
    public interface Writes {

        /**
         * Executes the writes.
         *
         * @throws SQLException if one of them fails
         */
        void run() throws SQLException;
    }

    /**
     * The database backend thread factory
     */
    static class DBThreadFactory implements ThreadFactory {

        private final ThreadGroup group;
        private final AtomicInteger threadNumber = new AtomicInteger(1);
        private final String namePrefix;

        DBThreadFactory(String prefix) {
            group = Thread.currentThread().getThreadGroup();
            namePrefix = prefix + "-thread-";
        }

        @Override
        public Thread newThread(Runnable r) {
            String name = namePrefix + threadNumber.getAndIncrement();
            Thread t = new Thread(group, r, name, 0);
            if (t.isDaemon()) {
                t.setDaemon(false);
            }
            if (t.getPriority() != Thread.NORM_PRIORITY) {
                t.setPriority(Thread.NORM_PRIORITY);
            }
            return t;
        }
    }

    /**
     * Converts the given object to a {@code Long}.
     *
     * @param obj the obj
     * @return the convert2 long
     */
    public static Long convert2Long(final Object obj) {
        if (obj == null) {
            return null;
        }

        if (obj instanceof Long) {
            return (Long) obj;
        }

        if (obj instanceof Integer) {
            return ((Integer) obj).longValue();
        }

        return null;
    }

}
