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
import esa.mo.sm.impl.consumer.AppsLauncherConsumerServiceImpl;
import java.io.File;
import java.io.IOException;
import java.net.Socket;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.ccsds.moims.mo.mal.MOErrorException;
import org.ccsds.moims.mo.mal.helpertools.connections.SingleConnectionDetails;
import org.ccsds.moims.mo.mal.structures.Identifier;
import org.ccsds.moims.mo.mal.structures.IdentifierList;
import org.junit.After;
import org.junit.Assert;
import org.junit.Test;
import static esa.mo.nmf.testbed.e2e.tests.SharedOutput.LOGGER;
import static esa.mo.nmf.testbed.e2e.tests.SharedOutput.SEP;

/**
 * NMF-2026-021: a caller without a credential must not be able to fill the
 * storage with the log of the Supervisor. The MAL logs each message that it
 * cannot deliver or decode, whoever sent it, so the log of a day has a maximum
 * size.
 * <p>
 * The Supervisor runs on a copy of the filesystem, which sets a small maximum.
 */
public class SupervisorLogSizeTest {

    private static final File FILESYSTEM_COPY =
            new File("target/space-filesystem-log-size/nanosat-mo-framework").getAbsoluteFile();
    private static final Pattern DIRECTORY_URI = Pattern.compile("maltcp://([^:/]+):(\\d+)/.*");
    private static final int STARTUP_TIMEOUT_SECONDS = 10;
    private static final int MAXIMUM_KB = 100;
    /** For the last line, and for what is written before the Supervisor reads the maximum. */
    private static final int MARGIN = 2_000;

    private final SupervisorHarness supervisor = new SupervisorHarness();

    @After
    public void stopTheSupervisor() throws IOException {
        supervisor.tearDown();
    }

    @Test
    public void theLogOfTheSupervisorHasAMaximumSize() throws Exception {
        LOGGER.info(SEP + "\nRunning: theLogOfTheSupervisorHasAMaximumSize()\n" + SEP);
        FilesystemHarness filesystem = new FilesystemHarness(FILESYSTEM_COPY);
        filesystem.setMaximumLogSize(MAXIMUM_KB);
        deleteLogs();
        supervisor.start(filesystem.getNmfDir(), Collections.emptyMap(), STARTUP_TIMEOUT_SECONDS);
        String directoryURI = supervisor.getDirectoryURI();
        Assert.assertTrue("The start alone must not reach the maximum", readLog().length() < MAXIMUM_KB * 512);

        // About 300 bytes for each call, so about three times the maximum
        callAServiceThatDoesNotExist(directoryURI, 1_000);
        // Java itself writes the exceptions of these into the log, not a logger
        sendBytesThatAreNoMessage(directoryURI, 100);
        Thread.sleep(1_000);

        String log = readLog();
        LOGGER.info("The log has " + log.length() + " characters, and ends with: "
                + log.substring(Math.max(0, log.length() - 600)));
        Assert.assertTrue("NMF-2026-021: a caller without a credential made the log grow to " + log.length()
                + " bytes, with a maximum of " + MAXIMUM_KB + " KB", log.length() <= MAXIMUM_KB * 1024 + MARGIN);
        Assert.assertEquals("The log must say once that it reached the maximum",
                2, log.split("has reached its maximum size", -1).length);

        // The Supervisor itself goes on
        supervisor.presentGroundCredential();
        appsLauncher(directoryURI.replace("-Directory", "-AppsLauncher"))
                .getAppsLauncherStub().listApp(allApps(), new Identifier("*"));
    }

    private static void callAServiceThatDoesNotExist(final String directoryURI, final int calls) throws Exception {
        AppsLauncherConsumerServiceImpl nobody = appsLauncher(directoryURI.replace("-Directory", "-Nobody"));
        for (int i = 0; i < calls; i++) {
            try {
                nobody.getAppsLauncherStub().listApp(allApps(), new Identifier("*"));
                Assert.fail("There is no such service, so the call must fail");
            } catch (MOErrorException ex) {
                // The Supervisor answers that it does not know the destination
            }
        }
    }

    private static void sendBytesThatAreNoMessage(final String directoryURI, final int times) throws IOException {
        Matcher address = DIRECTORY_URI.matcher(directoryURI);
        Assert.assertTrue(directoryURI, address.matches());
        byte[] bytes = new byte[23];
        Arrays.fill(bytes, (byte) 0xFF);
        for (int i = 0; i < times; i++) {
            try (Socket socket = new Socket(address.group(1), Integer.parseInt(address.group(2)))) {
                socket.getOutputStream().write(bytes);
            }
        }
    }

    private static AppsLauncherConsumerServiceImpl appsLauncher(final String uri) throws Exception {
        return new AppsLauncherConsumerServiceImpl(
                new SingleConnectionDetails(uri, uri, new IdentifierList(), null), null);
    }

    private static IdentifierList allApps() {
        IdentifierList apps = new IdentifierList();
        apps.add(new Identifier("*"));
        return apps;
    }

    private static File[] logs() {
        File[] logs = new File(FILESYSTEM_COPY, "logs/supervisor").listFiles();
        return (logs == null) ? new File[0] : logs;
    }

    /** The copy also has the logs of the filesystem that it was made from. */
    private static void deleteLogs() throws IOException {
        for (File log : logs()) {
            Files.delete(log.toPath());
        }
    }

    private static String readLog() throws IOException {
        StringBuilder text = new StringBuilder();
        for (File log : logs()) {
            text.append(Files.readString(log.toPath()));
        }
        return text.toString();
    }
}
