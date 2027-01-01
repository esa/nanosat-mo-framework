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
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * The writes that wait for the database, which are written in one transaction.
 * If the database refuses one of them, the others are still written.
 */
final class WaitingWrites {

    private static final Logger LOGGER = Logger.getLogger(WaitingWrites.class.getName());
    private static final int BATCH_SIZE = 1000;

    private final TransactionsProcessor transactionsProcessor;
    private final List<ObjectWrite> writes = new ArrayList<>();
    private int size = 0;
    private int lost = 0;

    WaitingWrites(final TransactionsProcessor transactionsProcessor) {
        this.transactionsProcessor = transactionsProcessor;
    }

    void add(final List<ObjectWrite> more, final int sizeOfMore) {
        writes.addAll(more);
        size += sizeOfMore;
    }

    /** Returns the space that the writes take while they wait. */
    int getSize() {
        return size;
    }

    /** Writes the objects, and logs how many could not be written. */
    void write() {
        this.writeInTransaction(writes);

        if (lost > 1) {
            LOGGER.log(Level.SEVERE, "{0} of {1} objects could not be written to the Archive",
                    new Object[]{lost, writes.size()});
        }
    }

    /**
     * Writes the objects in one transaction. If this fails, each half of them is
     * written in a transaction of its own, until only the refused ones are left.
     */
    private void writeInTransaction(final List<ObjectWrite> items) {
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
                        + items.get(0).describe(transactionsProcessor), ex);
            }
            lost += items.size();
        }
    }

    private void execute(final List<ObjectWrite> items) throws SQLException {
        final PreparedStatements statements = transactionsProcessor.dbBackend.getPreparedStatements();
        PreparedStatement batch = null;
        int batchSize = 0;

        for (ObjectWrite item : items) {
            final PreparedStatement statement = item.getStatement(statements);

            // The writes keep their order, so another kind of write ends the batch
            if (statement != batch || batchSize == BATCH_SIZE) {
                if (batch != null) {
                    batch.executeBatch();
                }
                batch = statement;
                batch.clearBatch();
                batchSize = 0;
            }

            item.setParameters(statement, transactionsProcessor);
            statement.addBatch();
            batchSize++;
        }

        batch.executeBatch();
    }
}
