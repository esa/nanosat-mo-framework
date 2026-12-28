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
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.junit.After;
import org.junit.Assert;
import org.junit.Assume;
import org.junit.Test;
import static esa.mo.nmf.testbed.e2e.tests.SharedOutput.LOGGER;
import static esa.mo.nmf.testbed.e2e.tests.SharedOutput.SEP;

/**
 * An App that the Supervisor starts must run with the heap limits of its
 * package, both without isolation and in a Docker container.
 * <p>
 * The Supervisor passes its own options to the App in JAVA_OPTS, which once
 * made the start script leave the limits out.
 */
public class AppHeapLimitTest {

    private static final File FILESYSTEM_COPY =
            new File("target/space-filesystem-heap/nanosat-mo-framework").getAbsoluteFile();
    private static final String APP_NAME = "benchmark";
    private static final String CONTAINER = "nmf-app-" + APP_NAME;
    private static final String IMAGE = "eclipse-temurin:21-jre";

    // The defaults of the package plugin, which the App does not change
    private static final String MAX_HEAP = "-Xmx128m";
    private static final String MIN_HEAP = "-Xms16m";

    private final SupervisorHarness supervisor = new SupervisorHarness();
    private final AppHarness app = new AppHarness(APP_NAME, supervisor);

    @After
    public void stopAll() throws IOException {
        app.tearDown();
        supervisor.tearDown();
    }

    @Test
    public void theLimitsApplyWithoutIsolation() throws Exception {
        LOGGER.info(SEP + "\nRunning: theLimitsApplyWithoutIsolation()\n" + SEP);
        startAppWithIsolation("none");

        String commands = supervisor.processesStartedBySupervisor().stream()
                .map(process -> process.info().commandLine().orElse(""))
                .collect(Collectors.joining("\n"));
        assertLimits(commands);
    }

    @Test
    public void theLimitsApplyInADockerContainer() throws Exception {
        Assume.assumeTrue("Docker or the image " + IMAGE + " is not available",
                run("docker", "image", "inspect", IMAGE) != null);
        LOGGER.info(SEP + "\nRunning: theLimitsApplyInADockerContainer()\n" + SEP);
        startAppWithIsolation("docker-containers");

        String commands = run("docker", "top", CONTAINER, "-eo", "pid,args");
        Assert.assertNotNull("The App must run in the container " + CONTAINER, commands);
        assertLimits(commands);
    }

    private void startAppWithIsolation(final String mode) throws IOException {
        FilesystemHarness filesystem = new FilesystemHarness(FILESYSTEM_COPY);
        filesystem.setAppsIsolation(mode);
        supervisor.setUp(filesystem.getNmfDir());
        app.start();
    }

    private static void assertLimits(final String commands) {
        String jvm = commands.lines().filter(line -> line.contains("BenchmarkApp"))
                .findFirst().orElse(null);
        Assert.assertNotNull("The JVM of the App must be found in:\n" + commands, jvm);
        Assert.assertTrue("The maximum heap must be the one of the package: " + jvm, jvm.contains(MAX_HEAP));
        Assert.assertTrue("The initial heap must be the one of the package: " + jvm, jvm.contains(MIN_HEAP));
    }

    /** Runs a command, and returns its output, or null if it failed. */
    private static String run(final String... command) throws InterruptedException {
        try {
            Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            return process.waitFor(30, TimeUnit.SECONDS) && process.exitValue() == 0 ? output : null;
        } catch (IOException e) {
            return null; // The command is not there
        }
    }
}
