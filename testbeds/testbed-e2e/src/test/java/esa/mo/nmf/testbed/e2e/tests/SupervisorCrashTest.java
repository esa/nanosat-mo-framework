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
import esa.mo.nmf.testbed.e2e.SupervisorHarness;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.After;
import org.junit.Assert;
import org.junit.Test;
import static esa.mo.nmf.testbed.e2e.tests.SharedOutput.LOGGER;
import static esa.mo.nmf.testbed.e2e.tests.SharedOutput.SEP;

/**
 * What happens to the running Apps when the Supervisor ends abruptly. A
 * crash, the out-of-memory killer or a SIGKILL runs none of the Supervisor's
 * shutdown hooks, so the Supervisor cannot stop its Apps itself: an App that
 * outlived it would run unsupervised, and a new Supervisor could neither stop
 * it nor start it again.
 * <p>
 * The test runs its own Supervisor on a copy of the filesystem, because the
 * abrupt end is recorded by the bootloader and the other tests share the
 * filesystem.
 */
public class SupervisorCrashTest {

    private static final String APP_NAME = "all-mc-services";
    private static final long CRASH_TIMEOUT_MS = 10_000;
    /** How long the Apps get to end after the Supervisor's JVM is gone. */
    private static final long APPS_GONE_TIMEOUT_MS = 15_000;

    private final SupervisorHarness supervisor = new SupervisorHarness();
    private List<ProcessHandle> appProcesses = List.of();

    @After
    public void cleanUp() throws IOException {
        // An App that outlived the Supervisor holds its one-instance lock, so
        // the next tests could not start it: end it here
        for (ProcessHandle app : appProcesses) {
            app.destroyForcibly();
        }
        supervisor.tearDown();
    }

    @Test
    public void theAppsEndWhenTheSupervisorCrashes() throws Exception {
        LOGGER.info(SEP + "\nRunning: theAppsEndWhenTheSupervisorCrashes()\n" + SEP);
        supervisor.setUp(copyOfTheFilesystem());
        AppHarness app = new AppHarness(APP_NAME, supervisor);
        app.start();
        Assert.assertTrue("The App must be running before the Supervisor crashes", app.isRunning());

        appProcesses = supervisor.processesStartedBySupervisor();
        Assert.assertFalse("The Supervisor must have started the App's processes", appProcesses.isEmpty());

        Assert.assertTrue("The Supervisor's JVM must end on SIGKILL", supervisor.crash(CRASH_TIMEOUT_MS));

        final long deadline = System.currentTimeMillis() + APPS_GONE_TIMEOUT_MS;
        while (appProcesses.stream().anyMatch(ProcessHandle::isAlive)
                && System.currentTimeMillis() < deadline) {
            Thread.sleep(250);
        }
        List<String> survivors = appProcesses.stream().filter(ProcessHandle::isAlive)
                .map(p -> p.pid() + " " + p.info().commandLine().orElse("?"))
                .collect(Collectors.toList());
        Assert.assertTrue("The App's processes outlived the Supervisor by "
                + APPS_GONE_TIMEOUT_MS / 1000 + " s: " + survivors, survivors.isEmpty());
    }

    /** A copy of the generated filesystem, for this test alone. */
    private static File copyOfTheFilesystem() throws IOException {
        final Path source = new File(System.getProperty(SupervisorHarness.PROP_FILESYSTEM)).toPath();
        final Path target = source.getParent().resolveSibling("space-filesystem-crash")
                .resolve(source.getFileName());
        if (Files.exists(target)) {
            try (Stream<Path> old = Files.walk(target)) {
                for (Path path : old.sorted(Comparator.reverseOrder()).collect(Collectors.toList())) {
                    Files.delete(path);
                }
            }
        }
        try (Stream<Path> files = Files.walk(source)) {
            for (Path path : files.collect(Collectors.toList())) {
                final Path copy = target.resolve(source.relativize(path));
                if (Files.isDirectory(path)) {
                    Files.createDirectories(copy);
                } else {
                    Files.copy(path, copy, StandardCopyOption.COPY_ATTRIBUTES);
                }
            }
        }
        return target.toFile();
    }
}
