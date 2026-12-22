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
package esa.mo.nmf;

import java.io.IOException;
import java.io.InputStream;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Ends an App when the Supervisor that started it ends, however it ends.
 *
 * <p>The Supervisor holds the write end of the pipe that is the standard input
 * of each App it starts, and never writes to it. When the Supervisor's process
 * ends, even when it is killed and none of its shutdown hooks run, the kernel
 * closes that pipe and the App reads the end of its standard input. Without
 * this, the App would keep running as an orphan that no Supervisor knows of,
 * and that a new Supervisor could not start again while it holds the App's
 * lock.
 *
 * <p>The Supervisor sets {@value #PROPERTY} for the Apps it starts. An App
 * started in any other way, such as from a terminal or an IDE, does not watch
 * its standard input, as it may have none.
 */
public final class EndWithSupervisor {

    /**
     * The system property that the Supervisor sets to {@code true} for the
     * Apps it starts.
     */
    public static final String PROPERTY = "esa.mo.nmf.endWithSupervisor";

    private static final Logger LOGGER = Logger.getLogger(EndWithSupervisor.class.getName());

    private EndWithSupervisor() {
    }

    /**
     * Whether this App was started by a Supervisor that it must end with.
     *
     * @return true if {@value #PROPERTY} is {@code true}
     */
    public static boolean isRequested() {
        return Boolean.getBoolean(PROPERTY);
    }

    /**
     * Starts a daemon thread that reads a stream to its end and then runs the
     * given action. What is read is discarded. A stream that cannot be read is
     * taken as ended.
     *
     * @param in the stream, the standard input of the App
     * @param onEnd what to do when the stream ends
     * @return the thread, already started
     */
    public static Thread watch(final InputStream in, final Runnable onEnd) {
        Thread thread = new Thread(() -> {
            try {
                byte[] buffer = new byte[256];
                while (in.read(buffer) != -1) {
                    // Nothing is expected on the standard input: it is discarded
                }
                LOGGER.log(Level.INFO, "The standard input ended: the Supervisor that started this App has ended.");
            } catch (IOException ex) {
                LOGGER.log(Level.INFO, "The standard input can no longer be read, "
                        + "so the Supervisor that started this App is taken as ended: {0}", ex.getMessage());
            }
            onEnd.run();
        }, "EndWithSupervisor");
        thread.setDaemon(true);
        thread.start();
        return thread;
    }
}
