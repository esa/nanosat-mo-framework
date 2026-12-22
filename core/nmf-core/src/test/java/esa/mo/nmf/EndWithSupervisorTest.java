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
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.Assert;
import org.junit.Test;

public class EndWithSupervisorTest {

    @Test
    public void theActionRunsWhenTheStreamEnds() throws Exception {
        PipedOutputStream supervisorEnd = new PipedOutputStream();
        PipedInputStream appEnd = new PipedInputStream(supervisorEnd);
        CountDownLatch ended = new CountDownLatch(1);

        Thread watcher = EndWithSupervisor.watch(appEnd, ended::countDown);
        Assert.assertTrue("the watcher must not keep the App's JVM alive", watcher.isDaemon());

        // What is written before the end is read and discarded
        supervisorEnd.write("anything\n".getBytes());
        supervisorEnd.flush();
        Assert.assertFalse("the action must wait for the end of the stream",
                ended.await(200, TimeUnit.MILLISECONDS));

        supervisorEnd.close();
        Assert.assertTrue("the action must run once the stream ends", ended.await(5, TimeUnit.SECONDS));
    }

    @Test
    public void aStreamThatCannotBeReadIsTakenAsEnded() throws Exception {
        InputStream broken = new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("Bad file descriptor");
            }
        };
        CountDownLatch ended = new CountDownLatch(1);

        EndWithSupervisor.watch(broken, ended::countDown);
        Assert.assertTrue(ended.await(5, TimeUnit.SECONDS));
    }

    @Test
    public void onlyAnAppStartedByTheSupervisorWatches() {
        String before = System.getProperty(EndWithSupervisor.PROPERTY);
        try {
            System.clearProperty(EndWithSupervisor.PROPERTY);
            Assert.assertFalse(EndWithSupervisor.isRequested());
            System.setProperty(EndWithSupervisor.PROPERTY, "true");
            Assert.assertTrue(EndWithSupervisor.isRequested());
        } finally {
            if (before == null) {
                System.clearProperty(EndWithSupervisor.PROPERTY);
            } else {
                System.setProperty(EndWithSupervisor.PROPERTY, before);
            }
        }
    }
}
