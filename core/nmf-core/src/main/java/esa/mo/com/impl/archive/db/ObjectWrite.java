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

/**
 * The insert, the update or the removal of one object in the database.
 */
abstract class ObjectWrite {

    /** About what a write needs in the memory besides the body of its object, in bytes. */
    private static final int SIZE_WITHOUT_BODY = 100;

    protected final COMObjectEntity obj;

    private ObjectWrite(final COMObjectEntity obj) {
        this.obj = obj;
    }

    /** Returns the statement that makes this kind of write. */
    abstract PreparedStatement getStatement(PreparedStatements statements);

    /** Sets the parameters of the statement for this object. */
    abstract void setParameters(PreparedStatement statement, TransactionsProcessor processor) throws SQLException;

    /** Returns the text that describes the object in the log. */
    final String describe(final TransactionsProcessor processor) {
        return processor.describe(obj.getObjectTypeId(), obj.getDomainId(), obj.getObjectId());
    }

    /** Returns about how much memory the write needs while it waits, in bytes. */
    final int getSize() {
        final byte[] body = obj.getObjectEncoded();
        return SIZE_WITHOUT_BODY + (body == null ? 0 : body.length);
    }

    /** The insert of a new object. */
    static final class Insert extends ObjectWrite {

        Insert(final COMObjectEntity obj) {
            super(obj);
        }

        @Override
        PreparedStatement getStatement(final PreparedStatements statements) {
            return statements.getInsertCOMObjects();
        }

        @Override
        void setParameters(final PreparedStatement insert, final TransactionsProcessor processor)
                throws SQLException {
            processor.writeNewEntries(obj);
            insert.setObject(1, obj.getObjectTypeId());
            insert.setObject(2, obj.getObjectId());
            insert.setObject(3, obj.getDomainId());
            insert.setObject(4, obj.getObjectEncoded());
            insert.setObject(5, obj.getProviderURI());
            insert.setObject(6, obj.getRelatedLink());
            insert.setObject(7, obj.getTimestamp().getValue());
        }
    }

    /** The update of an object. */
    static final class Update extends ObjectWrite {

        Update(final COMObjectEntity obj) {
            super(obj);
        }

        @Override
        PreparedStatement getStatement(final PreparedStatements statements) {
            return statements.getUpdateCOMObjects();
        }

        @Override
        void setParameters(final PreparedStatement update, final TransactionsProcessor processor)
                throws SQLException {
            processor.writeNewEntries(obj);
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
    }

    /** The removal of an object. */
    static final class Remove extends ObjectWrite {

        Remove(final Integer objTypeId, final Integer domainId, final Long objId) {
            super(new COMObjectEntity(objTypeId, domainId, objId, null, null, null, (byte[]) null));
        }

        @Override
        PreparedStatement getStatement(final PreparedStatements statements) {
            return statements.getDeleteCOMObjects();
        }

        @Override
        void setParameters(final PreparedStatement delete, final TransactionsProcessor processor)
                throws SQLException {
            delete.setInt(1, obj.getObjectTypeId());
            delete.setInt(2, obj.getDomainId());
            delete.setLong(3, obj.getObjectId());
        }
    }
}
