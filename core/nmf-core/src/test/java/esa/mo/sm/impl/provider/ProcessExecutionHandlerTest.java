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

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.Assert;
import org.junit.Test;

/**
 * The Supervisor reads what an App, or a command, prints, and passes it on.
 */
public class ProcessExecutionHandlerTest {

    private final BlockingQueue<String> stdout = new LinkedBlockingQueue<>();
    private final BlockingQueue<String> stderr = new LinkedBlockingQueue<>();

    private final ProcessExecutionHandler handler = new ProcessExecutionHandler(
            new ProcessExecutionHandler.Callbacks() {
        @Override
        public void flushStdout(Long objId, String data) {
            stdout.add(data);
        }

        @Override
        public void flushStderr(Long objId, String data) {
            stderr.add(data);
        }

        @Override
        public void processStopped(Long objId, int exitCode) {
        }
    }, 1L);

    /** Once the memory was full, nothing that the process printed was read any more. */
    @Test
    public void aLineThatNeverEndsIsPassedOn() throws Exception {
        Process process = new ProcessBuilder("sh", "-c", "echo An error >&2; exec cat /dev/zero").start();
        handler.monitorProcess(process);
        Thread reading = threadThatReads(process);
        try {
            String text = stdout.poll(3, TimeUnit.SECONDS);
            Assert.assertNotNull("The line must be passed on before it ends", text);
            Assert.assertTrue("Only some of it may be kept in the memory, not " + text.length() + " characters",
                    text.length() < 2_000_000);
            Assert.assertEquals("An error\n", stderr.poll(3, TimeUnit.SECONDS));
        } finally {
            handler.close();
        }
        reading.join(3_000);
        Assert.assertFalse("The thread that reads must end with the process", reading.isAlive());
    }

    private static Thread threadThatReads(final Process process) {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(thread -> thread.getName().endsWith("STDOUT_" + process.pid()))
                .findFirst().orElseThrow();
    }
}
