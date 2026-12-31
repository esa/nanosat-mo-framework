/* ----------------------------------------------------------------------------
 * Copyright (C) 2022      European Space Agency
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
import org.ccsds.moims.mo.mal.structures.LongList;

final class RunnableRemove extends RunnableWrite<Long> {

    private final Integer objTypeId;
    private final Integer domainId;
    private final LongList objIds;

    public RunnableRemove(TransactionsProcessor transactionsProcessor,
            Integer objTypeId, Integer domainId, LongList objIds) {
        super(transactionsProcessor);
        this.objTypeId = objTypeId;
        this.domainId = domainId;
        this.objIds = objIds;
    }

    @Override
    public void run() {
        this.write(objIds);
    }

    @Override
    PreparedStatement getStatement() {
        return transactionsProcessor.dbBackend.getPreparedStatements().getDeleteCOMObjects();
    }

    @Override
    void setParameters(final PreparedStatement deleteStmt, final Long objId) throws SQLException {
        deleteStmt.setInt(1, objTypeId);
        deleteStmt.setInt(2, domainId);
        deleteStmt.setLong(3, objId);
    }

    @Override
    String describe(final Long objId) {
        return transactionsProcessor.describe(objTypeId, domainId, objId);
    }
}
