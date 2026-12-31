/* ----------------------------------------------------------------------------
 * Copyright (C) 2027      European Space Agency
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
package esa.mo.sm.impl.provider;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.InterruptedIOException;
import java.io.Reader;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * One output of a process, which is read line by line and kept until it is
 * passed on. A process cannot fill the memory of the Supervisor with it: a very
 * long line is read in pieces, and once too much is kept, the process has to
 * wait until some of it is passed on.
 */
final class ProcessOutput {

    /** A longer line is read in pieces of this length, in characters. */
    static final int MAX_LINE = 64 * 1024;

    /** How much is kept at most until it is passed on, in characters. */
    static final int MAX_KEPT = 1024 * 1024;

    private static final Logger LOGGER = Logger.getLogger(ProcessOutput.class.getName());

    private final Reader reader;
    private final Long objId;
    private final long longestWaitMs;

    private final Semaphore space = new Semaphore(MAX_KEPT);
    private StringBuilder kept = new StringBuilder();
    private boolean afterCarriageReturn = false;

    /**
     * Creates the output, without reading it yet.
     *
     * @param output what the process prints
     * @param objId the object id of the process, for the log
     * @param longestWaitMs how long the process waits at most, in milliseconds:
     * then nobody passes its output on, so what is kept is left out
     */
    ProcessOutput(final InputStream output, final Long objId, final long longestWaitMs) {
        this.reader = new BufferedReader(new InputStreamReader(output));
        this.objId = objId;
        this.longestWaitMs = longestWaitMs;
    }

    /**
     * Reads the output until its end, and then closes it.
     *
     * @throws IOException if the output cannot be read, such as after it was
     * closed
     */
    void read() throws IOException {
        try (reader) {
            String text;
            while ((text = this.nextLine()) != null) {
                this.keep(text);
            }
        }
    }

    /**
     * Returns what was read since the last call, to pass it on.
     *
     * @return the text, which is empty if nothing was read
     */
    synchronized String take() {
        String taken = kept.toString();
        kept = new StringBuilder();
        space.release(taken.length());
        return taken;
    }

    /**
     * Ends the wait of the process, because nobody takes its output any more.
     */
    void stopWaiting() {
        space.release(MAX_KEPT);
    }

    private void keep(final String text) throws InterruptedIOException {
        try {
            while (!space.tryAcquire(text.length(), longestWaitMs, TimeUnit.MILLISECONDS)) {
                int leftOut = this.take().length();
                LOGGER.log(Level.WARNING, "The output of the process (objId: {0}) was not passed on for {1} ms, "
                        + "so {2} characters are left out", new Object[]{objId, longestWaitMs, leftOut});
            }
        } catch (InterruptedException ex) {
            throw new InterruptedIOException("Interrupted while the output waited to be passed on");
        }
        synchronized (this) {
            kept.append(text);
        }
    }

    /**
     * Reads the next line, as a BufferedReader does, with a line feed at its
     * end. Of a line that is too long, it reads the next piece, which has none.
     *
     * @return the text, or null at the end of the output
     */
    private String nextLine() throws IOException {
        StringBuilder line = new StringBuilder();
        while (line.length() < MAX_LINE) {
            int character = reader.read();
            boolean secondHalf = afterCarriageReturn && character == '\n';
            afterCarriageReturn = (character == '\r');
            if (secondHalf) {
                continue; // Of the line break \r\n, which ended the line before
            }
            if (character == '\n' || character == '\r') {
                return line.append('\n').toString();
            }
            if (character == -1) {
                return line.isEmpty() ? null : line.append('\n').toString();
            }
            line.append((char) character);
        }
        return line.toString();
    }
}
