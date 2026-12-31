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
 *  ----------------------------------------------------------------------------
 */
package esa.mo.nmf.security.dos;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.Assert;
import org.junit.Assume;
import org.junit.Test;
import org.testcontainers.containers.Container;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.images.builder.ImageFromDockerfile;
import org.testcontainers.utility.MountableFile;

/**
 * Denial of service: an App that misbehaves, by a bug or on purpose, must not
 * stop the Supervisor from serving the others, and must not fill its storage.
 * <p>
 * Each test runs the real Supervisor in a container, has it install and run the
 * dos App with one load, and measures the Supervisor before the load, while it
 * runs and after it. In every test, the calls from ground must be answered, and
 * the log of the App must not exceed its maximum.
 * <p>
 * Prerequisites (otherwise the test is skipped, not failed):
 * <ul>
 * <li>the barebone filesystem generated with linux-userspace
 * ({@code mvn -pl nmf-mission-barebone/barebone-space-filesystem package
 * -Pgenerate-filesystem -Dgenerate-filesystem.appsIsolation=linux-userspace});</li>
 * <li>the dos App {@code .nmfpack} (build {@code app-dos});</li>
 * <li>the cli-tool fat jar ({@code mvn -pl sdk/cli-tool -Passembly-with-dependencies install}).</li>
 * </ul>
 */
public class DenialOfServiceTest {

    private static final File BAREBONE_DIR = new File(System.getProperty("nmf.security.barebone.dir",
            "../../nmf-mission-barebone/barebone-space-filesystem"));
    private static final File FS_ROOT = new File(BAREBONE_DIR, "target/space-filesystem/nanosat-mo-framework");
    private static final File SETUP_SCRIPT = new File(FS_ROOT, "setup_linux_userspace.sh");
    private static final File APP_TARGET = new File("../app-dos/target");
    private static final File CLI_TARGET = new File("../../sdk/cli-tool/target");

    /** The maximum size of the log of an App in a day that the tests set, in KB. */
    private static final int MAX_APP_LOG_KB = 100;
    /** For the last line, and for what the App writes before it applies the maximum. */
    private static final int MARGIN = 2_000;

    /** Case 1: each refused call was stored in the Archive and logged. */
    @Test
    public void refusedCallsLeaveFewRecords() throws Exception {
        Measurements measured = run("refused-calls", 5_000);
        // One in a minute, and the load can cross into the next one
        measured.assertAtMost(2, "after.refused_calls_in_the_archive");
        measured.assertGrowsAtMost(20_000, "supervisor_log_bytes");
    }

    /**
     * Case 2: each entry replaces the one before it, also in the Archive. The
     * Supervisor logs each of them, for which there is no limit yet other than
     * the maximum size of its log, so that number is only reported.
     */
    @Test
    public void theSameDirectoryEntryIsStoredOnce() throws Exception {
        Measurements measured = run("directory-add", 5_000);
        measured.assertGrowsAtMost(10, "archive_objects");
    }

    /** Case 3: all that an App prints is in its log. */
    @Test
    public void theOutputOfAnAppIsLimited() throws Exception {
        Measurements measured = run("stdout-flood", 100_000);
        measured.assertGrowsAtMost(20_000, "supervisor_log_bytes");
    }

    /** Runs one load in a fresh container, and checks what must hold for every load. */
    private static Measurements run(final String load, final int count) throws Exception {
        Assume.assumeTrue("Skipping: generate the barebone filesystem with linux-userspace first. "
                + "Expected at: " + SETUP_SCRIPT.getAbsolutePath(), SETUP_SCRIPT.isFile());
        File appPackage = findFile(APP_TARGET, ".nmfpack");
        Assume.assumeTrue("Skipping: build the dos App (produces its .nmfpack) first.", appPackage != null);
        File cliJar = findFile(CLI_TARGET, "-jar-with-dependencies.jar");
        Assume.assumeTrue("Skipping: build the cli-tool fat jar (assembly-with-dependencies) first.",
                cliJar != null);

        stage(appPackage, new File(FS_ROOT, "packages"), appPackage.getName());
        stage(cliJar, new File(FS_ROOT, "security-tools"), "cli-tool.jar");

        ImageFromDockerfile image = new ImageFromDockerfile()
                .withFileFromPath(".", Paths.get(BAREBONE_DIR.getAbsolutePath()));

        try (GenericContainer<?> supervisor = new GenericContainer<>(image)) {
            supervisor
                    .withCreateContainerCmdModifier(cmd -> cmd.withUser("root")
                            .withEntrypoint("sleep").withCmd("infinity"))
                    .withStartupTimeout(Duration.ofMinutes(3))
                    .withCopyFileToContainer(
                            MountableFile.forClasspathResource("dos/dos-load-e2e.sh", 0755), "/tmp/e2e.sh");
            supervisor.start();
            Container.ExecResult result = supervisor.execInContainer("sh", "/tmp/e2e.sh", load,
                    Integer.toString(count), Integer.toString(MAX_APP_LOG_KB));
            Assert.assertTrue("The '" + load + "' run did not get as far as the measurements.\nstdout:\n"
                    + result.getStdout() + "\nstderr:\n" + result.getStderr(),
                    result.getStdout().contains("---MEASURE---"));

            Measurements measured = new Measurements(section(result.getStdout(), "---MEASURE---"));
            System.out.println("=== " + load + ", " + count + " times ===\n" + measured);
            System.out.println("The end of the log of the App:\n" + section(result.getStdout(), "---APP-LOG---"));
            Assert.assertEquals("The App must finish its load.\n" + measured, "yes", measured.get("app.LOAD_DONE"));
            measured.assertGroundWasAnswered();
            measured.assertAtMost(MAX_APP_LOG_KB * 1024L + MARGIN, "after.app_log_bytes");
            return measured;
        }
    }

    private static String section(final String stdout, final String marker) {
        int start = stdout.indexOf(marker);
        int end = stdout.indexOf("---END---", Math.max(start, 0));
        return (start < 0 || end < 0) ? "" : stdout.substring(start + marker.length(), end).trim();
    }

    private static void stage(final File source, final File folder, final String name) throws Exception {
        Files.createDirectories(folder.toPath());
        Path target = new File(folder, name).toPath();
        Files.copy(source.toPath(), target, StandardCopyOption.REPLACE_EXISTING);
    }

    private static File findFile(final File folder, final String suffix) {
        File[] files = folder.listFiles((dir, name) -> name.endsWith(suffix));
        return (files != null && files.length > 0) ? files[0] : null;
    }

    /** The {@code name=value} lines that the script printed. */
    private static final class Measurements {

        private final String text;

        Measurements(final String text) {
            this.text = text;
        }

        /** Returns the value of a measurement that was made once. */
        String get(final String name) {
            List<String> values = this.getAll(name);
            Assert.assertEquals("There must be one measurement of " + name + ":\n" + text, 1, values.size());
            return values.get(0);
        }

        private List<String> getAll(final String name) {
            List<String> values = new ArrayList<>();
            for (String line : text.split("\n")) {
                if (line.startsWith(name + "=")) {
                    values.add(line.substring(name.length() + 1).trim());
                }
            }
            return values;
        }

        private long number(final String name) {
            return Long.parseLong(this.get(name));
        }

        void assertAtMost(final long maximum, final String name) {
            long value = this.number(name);
            Assert.assertTrue(name + " is " + value + ", but must be at most " + maximum + ":\n" + text,
                    value <= maximum);
        }

        void assertGrowsAtMost(final long maximum, final String name) {
            long growth = this.number("after." + name) - this.number("before." + name);
            Assert.assertTrue(name + " grew by " + growth + ", but must grow by at most " + maximum + ":\n" + text,
                    growth <= maximum);
        }

        void assertGroundWasAnswered() {
            for (String moment : new String[]{"before", "during", "after"}) {
                for (String time : this.getAll(moment + ".ground_ms")) {
                    Assert.assertTrue("A call from ground " + moment + " the load was not answered: " + time
                            + "\n" + text, time.matches("\\d+"));
                }
            }
        }

        @Override
        public String toString() {
            return text;
        }
    }
}
