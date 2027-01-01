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
package esa.mo.sm.impl.provider;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;

/**
 * Process Execution Handler.
 */
public class ProcessExecutionHandler {

    /**
     * Callbacks.
     */
    public interface Callbacks {

        /**
         * Called to transmit chunk of stdout data.
         *
         * @param objId Associated object ID (meaningful in the callee context)
         * @param data Chunk of stdout data.
         */
        void flushStdout(Long objId, String data);

        /**
         * Called to transmit chunk of stderr data.
         *
         * @param objId Associated object ID (meaningful in the callee context)
         * @param data Chunk of stderr data.
         */
        void flushStderr(Long objId, String data);

        /**
         * Called when application exits.
         *
         * @param objId Associated object ID (meaningful in the callee context)
         * @param exitCode Application exit code
         */
        void processStopped(Long objId, int exitCode);
    }

    private static final int PERIOD_PUB = 1 * 1000; // Publish every 1 seconds
    private static final int LONGEST_WAIT = 10 * 1000; // The process waits at most 10 seconds
    private final Long objId;
    private final CountDownLatch outputsToRead = new CountDownLatch(2); // stdout and stderr
    private ProcessOutput stdout;
    private ProcessOutput stderr;
    private Thread shutdownHook;
    private Process process = null;
    private Callbacks callbacks = null;
    private static final Logger LOGGER = Logger.getLogger(ProcessExecutionHandler.class.getName());

    /**
     * Creates a new {@code ProcessExecutionHandler}.
     *
     * @param callbacks the callbacks
     * @param objId the object id
     */
    public ProcessExecutionHandler(final Callbacks callbacks, final Long objId) {
        this.callbacks = callbacks;
        this.objId = objId;
    }

    /**
     * Returns the object id.
     *
     * @return the object id
     */
    public Long getObjId() {
        return objId;
    }

    /**
     * Returns the process.
     *
     * @return the process
     */
    public Process getProcess() {
        return process;
    }

    /**
     * Closes the handled process's output streams.
     */
    public void close() {
        removeShutdownHook();
        // Collect descendants before killing parent: once the shell wrapper is gone,
        // its children are orphaned and process.descendants() may no longer find them.
        List<ProcessHandle> descendants = process.descendants().collect(Collectors.toList());
        process.destroy();
        descendants.forEach(ProcessHandle::destroy);
        try {
            process.getInputStream().close();
            process.getOutputStream().close();
            process.getErrorStream().close();
        } catch (IOException ex) {
            Logger.getLogger(ProcessExecutionHandler.class.getName()).log(
                    Level.SEVERE, "One of the streams could not be closed...", ex);
        }

        try {
            process.waitFor(1, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Logger.getLogger(ProcessExecutionHandler.class.getName()).log(
                    Level.SEVERE, "The thread was interrupted!", ex);
        }

        if (process.isAlive()) {
            Logger.getLogger(ProcessExecutionHandler.class.getName()).log(Level.WARNING,
                    "The process is still alive... Attempting to destroyForcibly()");
            process.destroyForcibly();
            process.descendants().forEach(ProcessHandle::destroyForcibly);
        }

        try {
            process.waitFor(1, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Logger.getLogger(ProcessExecutionHandler.class.getName()).log(
                    Level.SEVERE, "The thread was interrupted!", ex);
        }

        if (process.isAlive()) {
            Logger.getLogger(ProcessExecutionHandler.class.getName()).log(
                    Level.SEVERE, "The process is still alive...  :S");
        }
    }

    /**
     * Installs a JVM shutdown hook that stops the process.
     */
    public void installShutdownHook() {
        shutdownHook = new Thread(this::close);
        Runtime.getRuntime().addShutdownHook(shutdownHook);
    }

    /**
     * Removes the process shutdown hook.
     */
    public void removeShutdownHook() {
        if (shutdownHook != null) {
            try {
                Runtime.getRuntime().removeShutdownHook(shutdownHook);
            } catch (IllegalStateException e) {
                // JVM already shutting down
            }
        }
    }

    /**
     * Returns the process pid.
     *
     * @param p the p
     * @return the process pid
     * @throws IOException if the operation fails
     */
    public static synchronized long getProcessPid(Process p) throws IOException {
        try {
            return p.pid();
        } catch (UnsupportedOperationException ex) {
            throw new IOException("Trying to resolve PID on an unsupported platform", ex);
        }
    }

    /**
     * Starts monitoring the given process, forwarding its output and exit status.
     *
     * @param process the process
     */
    public void monitorProcess(final Process process) {
        this.process = process;
        stdout = new ProcessOutput(process.getInputStream(), objId, LONGEST_WAIT);
        stderr = new ProcessOutput(process.getErrorStream(), objId, LONGEST_WAIT);
        installShutdownHook();
        long pid;
        try {
            pid = ProcessExecutionHandler.getProcessPid(process);
        } catch (IOException ex) {
            LOGGER.log(Level.WARNING, "PID not found!");
            pid = -1;
        }
        createReaderThread(stdout, "STDOUT_" + pid).start();
        createReaderThread(stderr, "STDERR_" + pid).start();
        new Thread(this::publishOutput, "ProcessExecutionHandler_PublisherThread_" + pid).start();
        new Thread(() -> {
            try {
                int exitCode = process.waitFor();
                removeShutdownHook(); // There is no process to stop any more
                if (callbacks != null) {
                    callbacks.processStopped(objId, exitCode);
                }
            } catch (InterruptedException ex) {
                // Thread interrupted, pretend the application exited succesfully
                if (callbacks != null) {
                    callbacks.processStopped(objId, 0);
                }
            }
        }).start();
    }

    private Thread createReaderThread(final ProcessOutput output, final String name) {
        return new Thread() {
            @Override
            public void run() {
                this.setName("ProcessExecutionHandler_ReaderThread_" + name);
                try {
                    output.read();
                } catch (IOException ex) {
                    LOGGER.log(Level.INFO,
                            "The stream of the process (objId: {0}) has been closed.",
                            new Object[]{objId});
                    close();
                } finally {
                    outputsToRead.countDown();
                }
            }
        };
    }

    /**
     * Publishes what was read every PERIOD_PUB milliseconds, and what is left
     * once both outputs have ended.
     */
    private void publishOutput() {
        boolean ended = false;
        while (!ended) {
            try {
                ended = outputsToRead.await(PERIOD_PUB, TimeUnit.MILLISECONDS);
            } catch (InterruptedException ex) {
                return; // Nobody interrupts this thread
            }
            publish(stdout, callbacks::flushStdout);
            publish(stderr, callbacks::flushStderr);
        }
    }

    private void publish(final ProcessOutput output, final BiConsumer<Long, String> callback) {
        String data = output.take();
        if (data.isEmpty()) {
            return;
        }
        LOGGER.log(Level.FINE, data);
        try {
            callback.accept(objId, data);
        } catch (RuntimeException ex) { // The output that follows must still be published
            LOGGER.log(Level.WARNING, "Some output of the process (objId: " + objId
                    + ") could not be published", ex);
        }
    }

}
