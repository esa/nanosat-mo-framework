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
import esa.mo.com.impl.util.HelperCOM;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.ccsds.moims.mo.mal.helpertools.helpers.HelperDomain;
import org.ccsds.moims.mo.mal.structures.IdentifierList;
import org.ccsds.moims.mo.mal.structures.IntegerList;

/**
 * Holds the set of domains that the database contains in its dedicated table
 * and avoids constant checking on it which makes things go much faster.
 */
public class FastDomain extends FastIndex<IdentifierList> {

    private final static String TABLE_NAME = "FastDomain";

    /**
     * Creates a new {@code FastDomain}.
     *
     * @param dbBackend the database backend
     */
    public FastDomain(final DatabaseBackend dbBackend) {
        super(dbBackend, TABLE_NAME);
    }

    @Override
    protected Object toColumn(final IdentifierList domain) {
        return HelperDomain.domain2domainId(domain);
    }

    @Override
    protected IdentifierList fromColumn(final Object column) {
        return HelperDomain.domainId2domain((String) column);
    }

    /**
     * Returns the domain id.
     *
     * @param domain the domain
     * @return the domain id
     */
    public synchronized Integer getDomainId(final IdentifierList domain) {
        this.waitForInit();
        final Integer id = this.fastID.get(domain);
        return (id == null) ? this.addNewEntry(domain) : id;
    }

    /**
     * Returns the domain ids.
     *
     * @param inputDomain the input domain
     * @return the domain ids
     */
    public synchronized IntegerList getDomainIds(final IdentifierList inputDomain) {
        final IntegerList ids = new IntegerList();

        if (inputDomain == null) {
            return ids;
        }

        this.waitForInit();

        if (HelperCOM.domainContainsWildcard(inputDomain)) {
            for (Map.Entry<IdentifierList, Integer> entry : this.fastID.entrySet()) {
                try {
                    // Does the domain matches the wildcard?
                    if (HelperCOM.domainMatchesWildcardDomain(entry.getKey(), inputDomain)) {
                        ids.add(entry.getValue());
                    }
                } catch (Exception ex) {
                    Logger.getLogger(FastDomain.class.getName()).log(Level.SEVERE, null, ex);
                }
            }
        } else {
            final Integer id = this.fastID.get(inputDomain);
            ids.add((id == null) ? this.addNewEntry(inputDomain) : id);
        }

        return ids;
    }

    /**
     * Returns the domain.
     *
     * @param key the key
     * @return the domain
     * @throws Exception if the operation fails
     */
    public synchronized IdentifierList getDomain(Integer key) throws Exception {
        return super.getValue(key);
    }

}
