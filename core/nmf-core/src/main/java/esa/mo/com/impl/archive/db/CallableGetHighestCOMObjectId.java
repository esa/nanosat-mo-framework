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
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.concurrent.Callable;
import java.util.concurrent.Semaphore;

/**
 * Reads the highest id, up to a limit, of the objects of one type and domain.
 * It is 0 if there is no such object.
 */
final class CallableGetHighestCOMObjectId implements Callable<Long> {

    private final TransactionsProcessor transactionsProcessor;
    private final Integer domainId;
    private final Integer objTypeId;
    private final long limit;

    CallableGetHighestCOMObjectId(TransactionsProcessor transactionsProcessor, Integer domainId,
            Integer objTypeId, long limit) {
        this.transactionsProcessor = transactionsProcessor;
        this.domainId = domainId;
        this.objTypeId = objTypeId;
        this.limit = limit;
    }

    @Override
    public Long call() throws InterruptedException, SQLException {
        Semaphore availability = this.transactionsProcessor.dbBackend.getAvailability();
        availability.acquire();

        try {
            PreparedStatement stmt = this.transactionsProcessor.dbBackend.getPreparedStatements().getSelectMaxObjId();
            stmt.setInt(1, objTypeId);
            stmt.setInt(2, domainId);
            stmt.setLong(3, limit);

            try (ResultSet rs = stmt.executeQuery()) {
                rs.next();
                return rs.getLong(1); // 0 if it is NULL
            }
        } finally {
            availability.release();
        }
    }
}
