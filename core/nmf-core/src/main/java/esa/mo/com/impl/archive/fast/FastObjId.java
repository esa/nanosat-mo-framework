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

import esa.mo.com.impl.archive.db.TransactionsProcessor;
import java.util.Collections;
import java.util.HashMap;
import org.ccsds.moims.mo.mal.MALException;
import org.ccsds.moims.mo.mal.structures.LongList;

/**
 * Allows fast generation of object instance identifiers and only check the
 * database when it is necessary.
 */
public class FastObjId {

    /** One less than the last possible id, so that there is always a valid number after a range. */
    private static final long HIGHEST_ID = Long.MAX_VALUE - 1;
    /** The number of free ids that is enough for all the objects of a type and domain. */
    private static final long ENOUGH_IDS = 1L << 40;

    private final TransactionsProcessor dbProcessor;
    private HashMap<Key, FreeIds> freeIds;

    /**
     * Creates a new {@code FastObjId}.
     *
     * @param dbProcessor the transactions processor
     */
    public FastObjId(final TransactionsProcessor dbProcessor) {
        this.dbProcessor = dbProcessor;
        this.freeIds = new HashMap<>();
    }

    /**
     * Clears the cached object ids.
     */
    public synchronized void resetFastIDs() {
        this.freeIds = new HashMap<>();
    }

    /**
     * Returns the ids of new objects: the given ones, and an unused one for
     * each 0. The given ids must not be in use.
     *
     * @param objTypeId the object type id
     * @param domain the domain
     * @param objIds the given ids, or 0 for the objects that do not have one
     * @return the ids of the objects, in the same order
     * @throws MALException if the database cannot be read, or no unused ids are left
     */
    public synchronized LongList getUniqueObjIds(final Integer objTypeId, final Integer domain,
            final LongList objIds) throws MALException {
        final Key key = new Key(objTypeId, domain);
        final int needed = Collections.frequency(objIds, 0L);
        FreeIds free = this.freeIds.get(key);

        if (free != null) {
            free.leaveOut(objIds);
        }

        if (needed > 0 && (free == null || free.size() < needed)) {
            free = this.findFreeIds(objTypeId, domain);
            free.leaveOut(objIds); // They are not in the database yet
            this.freeIds.put(key, free);

            if (free.size() < needed) {
                throw new MALException("There are no unused ids left for these objects!");
            }
        }

        final LongList uniqueIds = new LongList(objIds.size());

        for (Long objId : objIds) {
            uniqueIds.add((objId == 0) ? free.next() : objId); // requirement: Archive.store#1
        }

        return uniqueIds;
    }

    /**
     * Finds the ids after the highest one that is in use or, if only a few are
     * left there, the ones before it.
     */
    private FreeIds findFreeIds(final Integer objTypeId, final Integer domain) throws MALException {
        long last = HIGHEST_ID;
        long highest = this.dbProcessor.getHighestCOMObjectId(objTypeId, domain, last);

        while (highest > 0 && last - highest < ENOUGH_IDS) {
            last = highest - 1;
            highest = this.dbProcessor.getHighestCOMObjectId(objTypeId, domain, last);
        }

        return new FreeIds(highest + 1, last);
    }

    /**
     * A range of ids that no object has: none in the database, and none that is
     * still to be written.
     */
    private static class FreeIds {

        private long first;
        private long last;

        protected FreeIds(final long first, final long last) {
            this.first = first;
            this.last = last;
        }

        private long size() {
            return last - first + 1;
        }

        private long next() {
            return first++;
        }

        /**
         * Leaves out the ids of other objects. Each of them can split the
         * range, then the larger part remains.
         */
        private void leaveOut(final LongList objIds) {
            for (long objId : objIds) {
                if (objId < first || objId > last) {
                    continue;
                }

                if (last - objId > objId - first) {
                    first = objId + 1;
                } else {
                    last = objId - 1;
                }
            }
        }
    }

    private static class Key {

        private final Integer objectTypeId;
        private final Integer domainId;

        protected Key(final Integer objectTypeId, final Integer domain) {
            this.objectTypeId = objectTypeId;
            this.domainId = domain;
        }

        private Integer getObjTypeId() {
            return this.objectTypeId;
        }

        private Integer getDomainId() {
            return this.domainId;
        }

        @Override
        public boolean equals(Object other) {
            if (!(other instanceof Key)) {
                return false;
            }
            Key input = (Key) other;
            if (!input.getObjTypeId().equals(objectTypeId)) {
                return false;
            }
            return input.getDomainId().equals(domainId);
        }

        @Override
        public int hashCode() {
            return objectTypeId.hashCode() ^ domainId.hashCode();
        }

    }

}
