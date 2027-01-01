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
package esa.mo.helpertools.misc;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * The calls that a service logs, such as the ones that it refuses. Only the
 * first call of each kind in a minute is logged. The others are counted, and the
 * log then says how many there were, so that a caller that repeats a call cannot
 * fill the log.
 */
public final class RepeatedCalls {

    private static final Logger LOGGER = Logger.getLogger(RepeatedCalls.class.getName());
    private static final int MAX_TEXT_LENGTH = 200;

    /** The first call of a kind in this minute, and how many more there were. */
    private static final class Repeated {

        private final String first;
        private int more = 0;

        Repeated(String first) {
            this.first = first;
        }
    }

    private final Executor afterAMinute;
    private Map<Object, Repeated> thisMinute = new LinkedHashMap<>();

    /**
     * Creates an empty list of calls.
     */
    public RepeatedCalls() {
        this(CompletableFuture.delayedExecutor(1, TimeUnit.MINUTES));
    }

    /**
     * Creates an empty list of calls.
     *
     * @param afterAMinute runs what it is given one minute later
     */
    RepeatedCalls(final Executor afterAMinute) {
        this.afterAMinute = afterAMinute;
    }

    /**
     * Adds a call.
     *
     * @param kind what the calls that count as one have in common. Nothing in it
     * may be chosen by the caller, such as its address, or the caller could make
     * a new kind with every call
     * @param what the text that describes the call in the log
     * @return true if it is the first call of its kind in this minute, so the
     * service has to log it, false if it was only counted
     */
    public synchronized boolean add(final Object kind, final String what) {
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
        Map<Object, Repeated> ended;
        synchronized (this) {
            ended = thisMinute;
            thisMinute = new LinkedHashMap<>();
        }
        for (Repeated repeated : ended.values()) {
            if (repeated.more > 0) {
                LOGGER.log(Level.WARNING, "{0} more call(s) like this one in the last minute: {1}",
                        new Object[]{repeated.more, repeated.first});
            }
        }
    }

    /**
     * Returns a text that the caller chose, such as its address, so that it can
     * be logged: not longer than {@value #MAX_TEXT_LENGTH} characters, and without
     * line breaks and other control characters.
     *
     * @param text the text
     * @return the text as it can be logged
     */
    public static String loggable(final String text) {
        String start = text.length() <= MAX_TEXT_LENGTH ? text : text.substring(0, MAX_TEXT_LENGTH) + "...";
        return start.replaceAll("[\\p{C}\\p{Zl}\\p{Zp}]", "?");
    }
}
