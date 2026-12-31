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
import java.util.ArrayList;

final class RunnableInsert extends RunnableWrite<COMObjectEntity> {

    RunnableInsert(TransactionsProcessor transactionsProcessor) {
        super(transactionsProcessor);
    }

    @Override
    public void run() {
        StoreCOMObjectsContainer container = this.transactionsProcessor.storeQueue.poll();
        if (container != null) {
            ArrayList<COMObjectEntity> objs = new ArrayList<>();
            objs.addAll(container.getPerObjs());

            while (true) {
                container = this.transactionsProcessor.storeQueue.peek(); // get next if there is one available

                if (container == null || !container.isContinuous()) {
                    break;
                }

                objs.addAll(this.transactionsProcessor.storeQueue.poll().getPerObjs());
            }

            this.write(objs); // store
        }
    }

    @Override
    PreparedStatement getStatement() {
        return transactionsProcessor.dbBackend.getPreparedStatements().getInsertCOMObjects();
    }

    @Override
    void setParameters(final PreparedStatement insertStmt, final COMObjectEntity obj) throws SQLException {
        transactionsProcessor.writeNewEntries(obj);
        insertStmt.setObject(1, obj.getObjectTypeId());
        insertStmt.setObject(2, obj.getObjectId());
        insertStmt.setObject(3, obj.getDomainId());
        insertStmt.setObject(4, obj.getObjectEncoded());
        insertStmt.setObject(5, obj.getProviderURI());
        insertStmt.setObject(6, obj.getRelatedLink());
        insertStmt.setObject(7, obj.getTimestamp().getValue());
    }

    @Override
    String describe(final COMObjectEntity obj) {
        return transactionsProcessor.describe(obj.getObjectTypeId(), obj.getDomainId(), obj.getObjectId());
    }
}
