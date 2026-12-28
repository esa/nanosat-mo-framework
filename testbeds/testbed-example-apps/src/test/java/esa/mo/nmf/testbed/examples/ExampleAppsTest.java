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
package esa.mo.nmf.testbed.examples;

import esa.mo.nmf.testbed.e2e.AppHarness;
import esa.mo.nmf.testbed.e2e.SupervisorHarness;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.After;
import org.junit.AfterClass;
import org.junit.Assert;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

/**
 * Every example App of the SDK must start, keep running without logging an
 * error, and stop, under the Supervisor with the spacecraft simulator.
 * <p>
 * Each one is started twice, as only the second start loads the configuration
 * that the first one saved.
 * <p>
 * The Apps are the ones installed in the filesystem that the build generates;
 * {@link ExampleAppsInstalledTest} checks that none is missing there.
 */
@RunWith(Parameterized.class)
public class ExampleAppsTest {

    private static final int SUPERVISOR_TIMEOUT_S = 60;
    private static final long KEEPS_RUNNING_MS = 2_000;
    private static final long STOP_TIMEOUT_MS = 20_000;

    /** The Apps that consume another App, which has to run first, and that App. */
    private static final Map<String, String> CONSUMED_APPS = Map.of("space-to-space", "gps");

    /** What the JVM prints when an exception ends a thread, and what the logger prints for an error. */
    private static final Pattern ERROR = Pattern.compile("(?m)^(Exception in thread|SEVERE:).*$");

    private static final SupervisorHarness SUPERVISOR = new SupervisorHarness();

    private final File logs;
    private final AppHarness app;
    private final AppHarness consumedApp;

    public ExampleAppsTest(final String appName) {
        logs = new File(filesystem(), "logs/app_" + appName);
        app = new AppHarness(appName, SUPERVISOR);
        String consumed = CONSUMED_APPS.get(appName);
        consumedApp = consumed == null ? null : new AppHarness(consumed, SUPERVISOR);
    }

    @Parameterized.Parameters(name = "{0}")
    public static Collection<String> apps() {
        return installedApps();
    }

    /** The names of the Apps installed in the generated filesystem, in order. */
    static List<String> installedApps() {
        File[] dirs = new File(filesystem(), "apps").listFiles(dir -> new File(dir, "start_app.sh").isFile());
        return dirs == null ? Collections.emptyList()
                : Arrays.stream(dirs).map(File::getName).sorted().collect(Collectors.toList());
    }

    private static File filesystem() {
        return new File(System.getProperty(SupervisorHarness.PROP_FILESYSTEM));
    }

    @BeforeClass
    public static void startSupervisor() throws IOException {
        // The simulator takes longer to start than the barebone Supervisor
        SUPERVISOR.start(filesystem(), Collections.emptyMap(), SUPERVISOR_TIMEOUT_S);
        SUPERVISOR.presentGroundCredential();
    }

    @AfterClass
    public static void stopSupervisor() throws IOException {
        SUPERVISOR.tearDown();
    }

    @Before
    public void deleteEarlierLogs() throws IOException {
        // The filesystem is kept between runs, and an App adds to its log of the day
        for (File log : logFiles()) {
            Files.delete(log.toPath());
        }
    }

    @After
    public void stopApps() throws IOException {
        app.tearDown();
        if (consumedApp != null) {
            consumedApp.tearDown();
        }
    }

    @Test
    public void theAppStartsKeepsRunningAndStopsTwice() throws Exception {
        if (consumedApp != null) {
            consumedApp.start();
        }
        startKeepRunningAndStop();
        startKeepRunningAndStop();
    }

    private void startKeepRunningAndStop() throws Exception {
        // Fails unless the App registers itself in the Directory
        app.start();

        Thread.sleep(KEEPS_RUNNING_MS);
        Assert.assertTrue("The App must keep running" + app.getDiagnostics(), app.isRunning());

        Assert.assertTrue("The App must stop when it is asked to" + app.getDiagnostics(),
                app.stop(STOP_TIMEOUT_MS));
        Assert.assertTrue("The process of the App must be gone", app.waitProcessGone(STOP_TIMEOUT_MS));

        for (File log : logFiles()) {
            Matcher error = ERROR.matcher(Files.readString(log.toPath()));
            if (error.find()) {
                Assert.fail("The App must log no error, but it logged: " + error.group() + app.getDiagnostics());
            }
        }
    }

    private File[] logFiles() {
        File[] files = logs.listFiles(file -> file.getName().endsWith(".log"));
        return files == null ? new File[0] : files;
    }
}
