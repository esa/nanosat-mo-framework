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
package esa.mo.com.impl.archive.db;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Writes a list of items to the database. If the database refuses one of them,
 * the others are still written.
 *
 * @param <T> the type of the items
 */
abstract class RunnableWrite<T> implements Runnable {

    private static final Logger LOGGER = Logger.getLogger(RunnableWrite.class.getName());
    private static final int BATCH_SIZE = 1000;

    protected final TransactionsProcessor transactionsProcessor;
    private int lost = 0;

    RunnableWrite(final TransactionsProcessor transactionsProcessor) {
        this.transactionsProcessor = transactionsProcessor;
    }

    /** Returns the statement that writes one item. */
    abstract PreparedStatement getStatement();

    /** Sets the parameters of the statement for an item. */
    abstract void setParameters(PreparedStatement statement, T item) throws SQLException;

    /** Returns the text that describes an item in the log. */
    abstract String describe(T item);

    /** Writes the items, and logs how many could not be written. */
    final void write(final List<T> items) {
        this.writeInTransaction(items);

        if (lost > 1) {
            LOGGER.log(Level.SEVERE, "{0} of {1} objects could not be written to the Archive",
                    new Object[]{lost, items.size()});
        }
    }

    /**
     * Writes the items in one transaction. If this fails, each half of them is
     * written in a transaction of its own, until only the refused ones are left.
     */
    private void writeInTransaction(final List<T> items) {
        try {
            transactionsProcessor.runInTransaction(() -> this.execute(items));
        } catch (SQLException ex) {
            if (items.size() > 1 && !transactionsProcessor.dbBackend.isLocked(ex)) {
                final int middle = items.size() / 2;
                this.writeInTransaction(items.subList(0, middle));
                this.writeInTransaction(items.subList(middle, items.size()));
                return;
            }
            if (lost == 0) {
                LOGGER.log(Level.SEVERE, "This object could not be written to the Archive: "
                        + this.describe(items.get(0)), ex);
            }
            lost += items.size();
        }
    }

    private void execute(final List<T> items) throws SQLException {
        final PreparedStatement statement = this.getStatement();
        statement.clearBatch();

        for (int i = 0; i < items.size(); i++) {
            this.setParameters(statement, items.get(i));
            statement.addBatch();

            // Flush every 1k objects...
            if (i != 0 && (i % BATCH_SIZE) == 0) {
                statement.executeBatch();
            }
        }

        statement.executeBatch();
    }
}
