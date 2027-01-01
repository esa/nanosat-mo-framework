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

import java.lang.ref.WeakReference;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.FutureTask;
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
    private final BlockingQueue<Integer> exitCodes = new LinkedBlockingQueue<>();
    private volatile boolean stdoutFails = false;

    /** The handlers that are created in this group start all their threads in it. */
    private final ThreadGroup threads = new ThreadGroup("The threads of the handler");

    private final ProcessExecutionHandler.Callbacks callbacks = new ProcessExecutionHandler.Callbacks() {
        @Override
        public void flushStdout(Long objId, String data) {
            if (stdoutFails) {
                throw new IllegalStateException("This output cannot be passed on");
            }
            stdout.add(data);
        }

        @Override
        public void flushStderr(Long objId, String data) {
            stderr.add(data);
        }

        @Override
        public void processStopped(Long objId, int exitCode) {
            exitCodes.add(exitCode);
        }
    };

    /** Once the memory was full, nothing that the process printed was read any more. */
    @Test
    public void aLineThatNeverEndsIsPassedOn() throws Exception {
        ProcessExecutionHandler handler = start("echo An error >&2; exec cat /dev/zero");
        try {
            String text = stdout.poll(3, TimeUnit.SECONDS);
            Assert.assertNotNull("The line must be passed on before it ends", text);
            Assert.assertTrue("Only some of it may be kept in the memory, not " + text.length() + " characters",
                    text.length() < 2_000_000);
            Assert.assertEquals("An error\n", stderr.poll(3, TimeUnit.SECONDS));
        } finally {
            handler.close();
        }
        assertNoThreadIsLeft();
    }

    /** One thread stayed of each App and each command, until the Supervisor could start no more. */
    @Test
    public void nothingIsLeftOfAProcessThatEnded() throws Exception {
        WeakReference<ProcessExecutionHandler> handler = new WeakReference<>(start("echo Hello; exit 3"));
        Assert.assertEquals("Hello\n", stdout.poll(3, TimeUnit.SECONDS));
        Assert.assertEquals(Integer.valueOf(3), exitCodes.poll(3, TimeUnit.SECONDS));
        assertNoThreadIsLeft();

        // Such as the hook that would stop the process at the end of the Supervisor
        for (int i = 0; i < 100 && handler.get() != null; i++) {
            System.gc();
            Thread.sleep(20);
        }
        Assert.assertNull("Something still refers to the handler of the process", handler.get());
    }

    @Test
    public void noThreadIsLeftOfAProcessThatIsStopped() throws Exception {
        for (String command : new String[]{"exec sleep 60", "exec yes"}) {
            start(command).close();
            Assert.assertNotNull(exitCodes.poll(3, TimeUnit.SECONDS));
            assertNoThreadIsLeft();
        }
    }

    /** As for a start script that ends before the program that it started. */
    @Test
    public void theOutputIsPassedOnAfterTheProcessEnded() throws Exception {
        start("(sleep 0.4; echo Late) & sleep 0.2");
        Assert.assertNotNull(exitCodes.poll(3, TimeUnit.SECONDS));
        Assert.assertEquals("Late\n", stdout.poll(3, TimeUnit.SECONDS));
        assertNoThreadIsLeft();
    }

    @Test
    public void anOutputThatCannotBePassedOnDoesNotHoldBackTheOther() throws Exception {
        stdoutFails = true;
        start("echo Hello; echo An error >&2");
        Assert.assertEquals("An error\n", stderr.poll(3, TimeUnit.SECONDS));
        assertNoThreadIsLeft();
    }

    private ProcessExecutionHandler start(final String command) throws Exception {
        FutureTask<ProcessExecutionHandler> start = new FutureTask<>(() -> {
            ProcessExecutionHandler handler = new ProcessExecutionHandler(callbacks, 1L);
            handler.monitorProcess(new ProcessBuilder("sh", "-c", command).start());
            return handler;
        });
        new Thread(threads, start).start();
        return start.get();
    }

    private void assertNoThreadIsLeft() throws InterruptedException {
        for (int i = 0; i < 150 && threads.activeCount() > 0; i++) {
            Thread.sleep(20);
        }
        Thread[] left = new Thread[1];
        Assert.assertEquals("A thread is left: " + (threads.enumerate(left) > 0 ? left[0] : ""),
                0, threads.activeCount());
    }
}
