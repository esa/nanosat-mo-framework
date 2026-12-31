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
package esa.mo.nmf.accesscontrol;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * The calls of this minute that the Supervisor refused, or would refuse in
 * enforce mode. Only the first call of each kind in a minute is logged and
 * recorded. The others are counted, so that a caller that repeats a call cannot
 * fill the log and the Archive.
 */
final class UnauthorisedCalls {

    private static final Logger LOGGER = Logger.getLogger(UnauthorisedCalls.class.getName());

    /**
     * What the calls that count as one have in common. Nothing in it may be
     * chosen by the caller, such as its address, or the caller could make a new
     * kind with every call.
     *
     * @param app the App that called, or null for a caller that is no App
     * @param call the service and the operation called
     * @param entry true if the call tried to add or remove the entry of another
     * provider in the Directory
     * @param refused true if the call was refused, false if it was only audited
     */
    record Kind(String app, String call, boolean entry, boolean refused) {
    }

    /** The first call of a kind in this minute, and how many more there were. */
    private static final class Repeated {

        private final String first;
        private int more = 0;

        Repeated(String first) {
            this.first = first;
        }
    }

    private final Executor afterAMinute;
    private Map<Kind, Repeated> thisMinute = new LinkedHashMap<>();

    /**
     * Creates an empty list of calls.
     *
     * @param afterAMinute runs what it is given one minute later
     */
    UnauthorisedCalls(final Executor afterAMinute) {
        this.afterAMinute = afterAMinute;
    }

    /**
     * Adds a call.
     *
     * @param kind the kind of the call
     * @param what the text that describes the call in the log
     * @return true if it is the first call of its kind in this minute, false if
     * it was only counted
     */
    synchronized boolean add(final Kind kind, final String what) {
        if (thisMinute.isEmpty()) {
            afterAMinute.execute(this::endMinute);
        }
        Repeated repeated = thisMinute.get(kind);
        if (repeated == null) {
            thisMinute.put(kind, new Repeated(what));
            return true;
        }
        repeated.more++;
        return false;
    }

    /** Logs how many calls were only counted. The next call of each kind is then a first one again. */
    private void endMinute() {
        Map<Kind, Repeated> ended;
        synchronized (this) {
            ended = thisMinute;
            thisMinute = new LinkedHashMap<>();
        }
        ended.forEach((kind, repeated) -> {
            if (repeated.more > 0) {
                LOGGER.log(Level.WARNING, "{0}: {1} more call(s) like this one in the last minute: {2}",
                        new Object[]{kind.refused() ? "Refused" : "Audit", repeated.more, repeated.first});
            }
        });
    }
}
