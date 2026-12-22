/*
 *  ----------------------------------------------------------------------------
 *  Copyright (C) 2026      European Space Agency
 *                          European Space Operations Centre
 *                          Darmstadt
 *                          Germany
 *  ----------------------------------------------------------------------------
 *  System                : ESA NanoSat MO Framework
 *  ----------------------------------------------------------------------------
 *  Licensed under European Space Agency Public License (ESA-PL) Weak Copyleft – v2.4
 *  You may not use this file except in compliance with the License.
 *
 *  Except as expressly set forth in this License, the Software is provided to
 *  You on an "as is" basis and without warranties of any kind, including without
 *  limitation merchantability, fitness for a particular purpose, absence of
 *  defects or errors, accuracy or non-infringement of intellectual property rights.
 *
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 *  ----------------------------------------------------------------------------
 */
package esa.mo.nmf.testbed.e2e.tests;

import esa.mo.nmf.testbed.e2e.FilesystemHarness;
import esa.mo.nmf.testbed.e2e.SupervisorHarness;
import esa.mo.nmf.testbed.e2e.UnknownCaller;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.After;
import org.junit.Assert;
import org.junit.Test;
import static esa.mo.nmf.testbed.e2e.tests.SharedOutput.LOGGER;
import static esa.mo.nmf.testbed.e2e.tests.SharedOutput.SEP;

/**
 * NMF-2026-017: the Supervisor must refuse every call without a credential
 * from the moment it opens its port, also while it starts and before its
 * access control is set up, in enforce mode.
 * <p>
 * A caller without credential, in a process of its own, asks the Apps
 * Launcher service for the list of Apps, which needs a permission, every
 * 20 ms from the moment the Supervisor opens its port until after it is ready.
 * The test fails while the Supervisor answers any of these calls.
 * <p>
 * The start of the testbed's Supervisor takes a fraction of a second, so its
 * JVM is run interpreted only ({@code -Xint}), which makes the start some ten
 * times longer and leaves the caller time to reach it. The Supervisor runs on a
 * copy of the filesystem, set to enforce mode, so that the other tests keep
 * the shared filesystem in audit mode.
 */
public class SupervisorStartUpAccessControlTest {

    private static final File FILESYSTEM_COPY =
            new File("target/space-filesystem-startup/nanosat-mo-framework").getAbsoluteFile();
    private static final Pattern TRANSPORT_ADDRESS = Pattern.compile("TCP/IP Transport address: (\\S+)");
    private static final int STARTUP_TIMEOUT_SECONDS = 120;
    /** How long the caller goes on after the Supervisor is ready. */
    private static final long AFTER_READY_MS = 2_000;

    private final SupervisorHarness supervisor = new SupervisorHarness();
    private Process caller;

    @After
    public void cleanUp() throws IOException {
        if (caller != null) {
            caller.destroyForcibly();
        }
        supervisor.tearDown();
    }

    @Test
    public void noCallWithoutCredentialIsAnsweredWhileTheSupervisorStarts() throws Exception {
        LOGGER.info(SEP + "\nRunning: noCallWithoutCredentialIsAnsweredWhileTheSupervisorStarts()\n" + SEP);
        File nmfDir = new FilesystemHarness(FILESYSTEM_COPY).getNmfDir();
        setAccessControl(nmfDir, "enforce");

        String java = ProcessHandle.current().info().command().orElse("java");
        caller = new ProcessBuilder(java, "-cp", System.getProperty("java.class.path"),
                UnknownCaller.class.getName()).redirectErrorStream(true).start();
        List<String> answers = new ArrayList<>();
        BufferedReader callerOutput = new BufferedReader(
                new InputStreamReader(caller.getInputStream(), StandardCharsets.UTF_8));
        Assert.assertEquals("The caller must start", "WAITING", firstLine(callerOutput));
        Thread reader = new Thread(() -> readAnswers(callerOutput, answers), "UnknownCaller-output");
        reader.setDaemon(true);
        reader.start();

        // As soon as the Supervisor opens its port, the caller is given its Apps Launcher
        OutputStream callerInput = caller.getOutputStream();
        Thread feeder = new Thread(() -> feedTheAppsLauncherURI(callerInput), "UnknownCaller-feeder");
        feeder.setDaemon(true);
        feeder.start();

        supervisor.start(nmfDir, Map.of("JAVA_TOOL_OPTIONS", "-Xint"), STARTUP_TIMEOUT_SECONDS);
        List<String> whileStarting;
        synchronized (answers) {
            whileStarting = new ArrayList<>(answers);
        }
        Thread.sleep(AFTER_READY_MS);
        callerInput.close();
        Assert.assertTrue("The caller must end when told to", caller.waitFor(10, TimeUnit.SECONDS));
        reader.join(5_000);
        List<String> afterReady;
        synchronized (answers) {
            afterReady = new ArrayList<>(answers.subList(whileStarting.size(), answers.size()));
        }

        LOGGER.info("While the Supervisor started, the caller got: " + summary(whileStarting)
                + "\nOnce it was ready: " + summary(afterReady));
        Assert.assertTrue("Once the Supervisor is ready, it must refuse a call without credential "
                + "(enforce mode): " + summary(afterReady),
                !afterReady.isEmpty() && afterReady.stream().allMatch(a -> a.startsWith("REFUSED")));
        Assert.assertTrue("The caller reached the Supervisor only once it was ready, so the test proves "
                + "nothing about its start: " + summary(whileStarting),
                whileStarting.stream().anyMatch(a -> a.startsWith("ACCEPTED") || a.startsWith("REFUSED")));
        Assert.assertTrue("NMF-2026-017: while it started, the Supervisor answered calls that carry no "
                + "credential, in enforce mode: " + summary(whileStarting),
                whileStarting.stream().noneMatch(a -> a.startsWith("ACCEPTED")));
    }

    /** Sets the access control mode of the bootloader configuration of a filesystem. */
    private static void setAccessControl(final File nmfDir, final String mode) throws IOException {
        File config = new File(new File(nmfDir, "bootloader"), "config.properties");
        String text = new String(Files.readAllBytes(config.toPath()), StandardCharsets.UTF_8);
        String changed = text.replaceAll("(?m)^access-control=.*$", "access-control=" + mode);
        Assert.assertNotEquals("The bootloader configuration must set the access control mode: " + text,
                text, changed);
        Files.write(config.toPath(), changed.getBytes(StandardCharsets.UTF_8));
    }

    /** Waits for the Supervisor to open its port, then writes its Apps Launcher's URI to the caller. */
    private void feedTheAppsLauncherURI(final OutputStream callerInput) {
        long deadline = System.currentTimeMillis() + STARTUP_TIMEOUT_SECONDS * 1000L;
        try {
            while (System.currentTimeMillis() < deadline) {
                for (String line : supervisor.getProviderLog()) {
                    Matcher address = TRANSPORT_ADDRESS.matcher(line);
                    if (address.find()) {
                        String uri = "maltcp://" + address.group(1) + "/nanosat-mo-supervisor-AppsLauncher\n";
                        callerInput.write(uri.getBytes(StandardCharsets.UTF_8));
                        callerInput.flush();
                        return;
                    }
                }
                Thread.sleep(2);
            }
        } catch (IOException ex) {
            LOGGER.warning("The URI could not be given to the caller: " + ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private static String firstLine(final BufferedReader output) throws IOException {
        String line = output.readLine();
        // The JVM reports the options it picked up from the environment first
        while (line != null && line.startsWith("Picked up ")) {
            line = output.readLine();
        }
        return line;
    }

    private static void readAnswers(final BufferedReader output, final List<String> answers) {
        try {
            String line;
            while ((line = output.readLine()) != null) {
                if (line.startsWith("ACCEPTED") || line.startsWith("REFUSED")
                        || line.startsWith("ERROR") || line.startsWith("UNREACHABLE")) {
                    synchronized (answers) {
                        answers.add(line);
                    }
                }
            }
        } catch (IOException ex) {
            // The caller ended
        }
    }

    /** How many answers of each kind, with the first of each. */
    private static String summary(final List<String> answers) {
        return answers.stream()
                .collect(Collectors.groupingBy(a -> a.split(" ")[0], java.util.LinkedHashMap::new,
                        Collectors.toList()))
                .entrySet().stream()
                .map(e -> e.getValue().size() + " " + e.getKey() + " (first: " + e.getValue().get(0) + ")")
                .collect(Collectors.joining(", ", "[", "]"));
    }
}
