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
package esa.mo.com.impl.archive.fast;

import esa.mo.com.impl.archive.db.DatabaseBackend;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Contains the set of different key fields that the database contains in its
 * dedicated table and avoids constant checking on it which makes things go much
 * faster.
 * @param <T> The referenced type.
 */
public abstract class FastIndex<T> {

    /** The logger. */
    protected static final Logger LOGGER = Logger.getLogger(FastIndex.class.getName());
    /** The query delete. */
    protected final String QUERY_DELETE;
    /** The query select. */
    protected final String QUERY_SELECT;
    /** The query insert. */
    protected final String QUERY_INSERT;
    /** The create table. */
    protected final String CREATE_TABLE;

    /** The insert stmt. */
    protected PreparedStatement insertStmt;

    /** The db backend. */
    protected final DatabaseBackend dbBackend;
    /** The unique id. */
    protected AtomicInteger uniqueId = new AtomicInteger(0);
    /** The fast id. */
    protected HashMap<T, Integer> fastID;
    /** The fast i dreverse. */
    protected HashMap<Integer, T> fastIDreverse;
    /** The keys of the entries that are not in the database yet. */
    private final Set<Integer> newKeys = new HashSet<>();
    /** The keys of the new entries that the current transaction has written. */
    private final Set<Integer> writtenKeys = new HashSet<>();
    private boolean initialized = false;

    /**
     * Creates a new {@code FastIndex}.
     *
     * @param dbBackend the database backend
     * @param table the table
     */
    public FastIndex(final DatabaseBackend dbBackend, String table) {
        this(dbBackend, table, "VARCHAR");
    }

    /**
     * Creates a new {@code FastIndex}.
     *
     * @param dbBackend the database backend
     * @param table the table
     * @param columnType the type of the column that holds the values
     */
    protected FastIndex(final DatabaseBackend dbBackend, String table, String columnType) {
        this.fastID = new HashMap<>();
        this.fastIDreverse = new HashMap<>();
        this.dbBackend = dbBackend;

        QUERY_DELETE = "DELETE FROM " + table;
        QUERY_SELECT = "SELECT id, value FROM " + table;
        QUERY_INSERT = "INSERT INTO " + table + " (id, value) VALUES (?, ?)";
        CREATE_TABLE = "CREATE TABLE IF NOT EXISTS " + table +
            " (id INTEGER NOT NULL, value " + columnType + ", PRIMARY KEY (id))";
    }

    /**
     * Returns the value that is stored for an entry.
     *
     * @param value the value of the entry
     * @return the value of the column
     */
    protected Object toColumn(final T value) {
        return value;
    }

    /**
     * Returns the value of an entry from the stored one.
     *
     * @param column the value of the column
     * @return the value of the entry
     */
    @SuppressWarnings("unchecked")
    protected T fromColumn(final Object column) {
        return (T) column;
    }

    /**
     * Initializes the in-memory index. The other methods wait until this is done.
     */
    public synchronized void init() {
        // Retrieve all the ids and values from the Database
        int max = 0;
        try {
            Connection c = dbBackend.getConnection();
            c.createStatement().execute(CREATE_TABLE);
            insertStmt = c.prepareStatement(QUERY_INSERT);
            ResultSet rs = c.createStatement().executeQuery(QUERY_SELECT);

            while (rs.next()) {
                int id = rs.getInt(1);
                T value = this.fromColumn(rs.getObject(2));
                this.fastID.put(value, id);
                this.fastIDreverse.put(id, value);

                max = (id > max) ? id : max;
            }
        } catch (SQLException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
        } finally {
            uniqueId = new AtomicInteger(max);
            initialized = true;
            this.notifyAll();
        }
    }

    /**
     * Waits until the index is initialized, which another thread does.
     */
    protected final synchronized void waitForInit() {
        boolean interrupted = false;

        while (!initialized) {
            try {
                this.wait();
            } catch (InterruptedException ex) {
                interrupted = true;
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Returns whether the given value is present in the index.
     *
     * @param value the value
     * @return {@code true} if it exists
     */
    public synchronized boolean exists(final T value) {
        this.waitForInit();
        return (this.fastID.get(value) != null);
    }

    /**
     * Returns whether the given key is present in the index.
     *
     * @param key the key
     * @return {@code true} if it exists
     */
    public synchronized boolean exists(final Integer key) {
        this.waitForInit();
        return (this.fastIDreverse.get(key) != null);
    }

    /**
     * Deletes all the entries from the database, as part of a transaction. To
     * be followed by {@link #clear()}, once the transaction is committed.
     *
     * @throws SQLException if the entries cannot be deleted
     */
    public synchronized void deleteEntries() throws SQLException {
        try (Statement statement = dbBackend.getConnection().createStatement()) {
            statement.execute(QUERY_DELETE);
        }
    }

    /**
     * Clears the in-memory index.
     */
    public synchronized void clear() {
        this.fastID = new HashMap<>();
        this.fastIDreverse = new HashMap<>();
        this.newKeys.clear();
        uniqueId = new AtomicInteger(0);
    }

    /**
     * Returns the value.
     *
     * @param key the key
     * @return the value
     * @throws Exception if the operation fails
     */
    public synchronized T getValue(final Integer key) throws Exception {
        this.waitForInit();
        final T value = this.fastIDreverse.get(key);

        if (value == null) {
            throw new Exception();
        }

        return value;
    }

    /**
     * Returns the key.
     *
     * @param value the value
     * @return the key
     * @throws Exception if the operation fails
     */
    public synchronized Integer getKey(final T value) throws Exception {
        this.waitForInit();
        final Integer key = this.fastID.get(value);

        if (key == null) {
            throw new Exception();
        }

        return key;
    }

    /**
     * Adds the given value to the index and returns its assigned key. The entry
     * is written to the database together with the first object that needs it.
     *
     * @param value the value
     * @return the assigned key
     */
    public synchronized Integer addNewEntry(final T value) {
        final int key = uniqueId.incrementAndGet();
        this.fastID.put(value, key);
        this.fastIDreverse.put(key, value);
        this.newKeys.add(key);
        return key;
    }

    /**
     * Writes an entry to the database, if it is a new one, as part of the
     * transaction of an object that needs it.
     *
     * @param key the key of the entry
     * @throws SQLException if the entry cannot be written
     */
    public synchronized void writeIfNew(final Integer key) throws SQLException {
        if (this.newKeys.contains(key) && !this.writtenKeys.contains(key)) {
            insertStmt.setObject(1, key);
            insertStmt.setObject(2, this.toColumn(this.fastIDreverse.get(key)));
            // As a batch: if executeUpdate() fails, the SQLite driver closes the statement
            insertStmt.addBatch();
            insertStmt.executeBatch();
            this.writtenKeys.add(key);
        }
    }

    /**
     * Notes whether the entries that the last transaction wrote are now in the
     * database. If not, they are written again with the next object that needs
     * them.
     *
     * @param committed true if the transaction was committed, false if it was
     * rolled back
     */
    public synchronized void endTransaction(final boolean committed) {
        if (committed) {
            this.newKeys.removeAll(this.writtenKeys);
        }
        this.writtenKeys.clear();
    }

}
