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
package esa.mo.nmf.testbed.e2e.tests;

import esa.mo.nmf.testbed.e2e.AppHarness;
import esa.mo.nmf.testbed.e2e.FilesystemHarness;
import esa.mo.nmf.testbed.e2e.SupervisorHarness;
import java.io.File;
import java.io.IOException;
import org.junit.After;
import org.junit.Assert;
import org.junit.Test;
import static esa.mo.nmf.testbed.e2e.tests.SharedOutput.LOGGER;
import static esa.mo.nmf.testbed.e2e.tests.SharedOutput.SEP;

/**
 * An App with a fault can print the same text again and again. It must not fill
 * the storage with it, so the log that an App writes in a day has a maximum
 * size, which the logging configuration of the Supervisor sets for all the Apps.
 * <p>
 * The Supervisor runs on a copy of the filesystem, which sets a small maximum.
 */
public class AppLogSizeTest {

    private static final File FILESYSTEM_COPY =
            new File("target/space-filesystem-app-log-size/nanosat-mo-framework").getAbsoluteFile();
    private static final String APP_NAME = "broken-app-for-testbeds";
    private static final String LOGS = "app_" + APP_NAME;
    private static final long ACTION_TIMEOUT_MS = 15_000;
    private static final int MAXIMUM_KB = 100;
    /** For the last line, and for what is written before the App applies the maximum. */
    private static final int MARGIN = 2_000;

    private final SupervisorHarness supervisor = new SupervisorHarness();
    private final AppHarness app = new AppHarness(APP_NAME, supervisor);

    @After
    public void stopAll() throws IOException {
        app.tearDown();
        supervisor.tearDown();
    }

    @Test
    public void theLogOfAnAppHasAMaximumSize() throws Exception {
        LOGGER.info(SEP + "\nRunning: theLogOfAnAppHasAMaximumSize()\n" + SEP);
        FilesystemHarness filesystem = new FilesystemHarness(FILESYSTEM_COPY);
        filesystem.setMaximumLogSizeOfTheApps(MAXIMUM_KB);
        filesystem.deleteLogs(LOGS);
        supervisor.setUp(filesystem.getNmfDir());
        app.start();
        Assert.assertTrue("The start alone must not reach the maximum",
                filesystem.readLogs(LOGS).length() < MAXIMUM_KB * 512);

        // About 300 KB, printed with a logger and directly
        Assert.assertEquals("The App must print its text", Boolean.TRUE,
                app.awaitActionOutcome("output.flood", ACTION_TIMEOUT_MS));
        Thread.sleep(1_000);

        String log = filesystem.readLogs(LOGS);
        LOGGER.info("The log has " + log.length() + " characters, and ends with: "
                + log.substring(Math.max(0, log.length() - 600)));
        Assert.assertTrue("The App made its log grow to " + log.length() + " bytes, with a maximum of "
                + MAXIMUM_KB + " KB", log.length() <= MAXIMUM_KB * 1024 + MARGIN);
        Assert.assertEquals("The log must say once that it reached the maximum",
                2, log.split("has reached its maximum size", -1).length);

        // The App itself goes on
        Assert.assertEquals("The App must still execute its actions", Boolean.TRUE,
                app.awaitActionOutcome("Healthy_Action", ACTION_TIMEOUT_MS));
    }
}
