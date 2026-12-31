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

final class RunnableUpdate extends RunnableWrite<COMObjectEntity> {

    private final ArrayList<COMObjectEntity> newObjs;

    RunnableUpdate(TransactionsProcessor transactionsProcessor, ArrayList<COMObjectEntity> newObjs) {
        super(transactionsProcessor);
        this.newObjs = newObjs;
    }

    @Override
    public void run() {
        this.write(newObjs);
    }

    @Override
    PreparedStatement getStatement() {
        return transactionsProcessor.dbBackend.getPreparedStatements().getUpdateCOMObjects();
    }

    @Override
    void setParameters(final PreparedStatement update, final COMObjectEntity obj) throws SQLException {
        transactionsProcessor.writeNewEntries(obj);
        update.setObject(1, obj.getObjectTypeId());
        update.setObject(2, obj.getObjectId());
        update.setObject(3, obj.getDomainId());
        update.setObject(4, obj.getObjectEncoded());
        update.setObject(5, obj.getProviderURI());
        update.setObject(6, obj.getRelatedLink());
        update.setObject(7, obj.getTimestamp().getValue());

        update.setObject(8, obj.getObjectTypeId());
        update.setObject(9, obj.getDomainId());
        update.setObject(10, obj.getObjectId());
    }

    @Override
    String describe(final COMObjectEntity obj) {
        return transactionsProcessor.describe(obj.getObjectTypeId(), obj.getDomainId(), obj.getObjectId());
    }
}
