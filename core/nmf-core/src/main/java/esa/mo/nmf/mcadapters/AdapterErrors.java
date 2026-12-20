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
package esa.mo.nmf.mcadapters;

/**
 * Describes an error for a log line or for the reason that ground receives
 * when an action fails.
 *
 * <p>
 * The adapters follow one rule for errors. An error that is thrown on to the
 * caller is not logged again, as the caller reports it. An error that an
 * adapter absorbs is logged once: an MO error, such as a device that is not
 * available, is an expected condition and gets one line without a stack
 * trace; any other failure is unexpected and keeps its stack trace.
 */
final class AdapterErrors {

    private AdapterErrors() {
    }

    /**
     * Returns the reason of an error: its message, or its description when it
     * has no message. An MO error has no message: its description gives its
     * name, its number and its extra information.
     *
     * @param error the error
     * @return the reason of the error
     */
    static String reasonOf(Exception error) {
        String message = error.getMessage();
        return (message != null) ? message : error.toString();
    }
}
