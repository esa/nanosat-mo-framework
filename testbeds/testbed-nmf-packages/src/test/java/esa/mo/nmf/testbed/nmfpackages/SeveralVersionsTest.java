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
package esa.mo.nmf.testbed.nmfpackages;

import esa.mo.nmf.NMFConsumer;
import esa.mo.nmf.composites.GroundMOAdapterImpl;
import esa.mo.nmf.environment.Deployment;
import esa.mo.nmf.environment.SoftwareBaseline;
import esa.mo.nmf.nmfpackage.NMFPackageBuilder;
import esa.mo.nmf.nmfpackage.metadata.MetadataMission;
import esa.mo.nmf.testbed.e2e.FilesystemHarness;
import esa.mo.nmf.testbed.e2e.PackageManagementHarness;
import esa.mo.nmf.testbed.e2e.SupervisorHarness;
import java.io.File;
import java.io.IOException;
import java.io.Serializable;
import java.nio.file.Files;
import java.util.Map;
import java.util.TreeMap;
import org.ccsds.moims.mo.mal.MOErrorException;
import org.ccsds.moims.mo.mal.structures.URI;
import org.ccsds.moims.mo.sm.packagemanagement.body.FindPackageResponse;
import org.junit.AfterClass;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;
import static esa.mo.nmf.testbed.e2e.tests.SharedOutput.LOGGER;
import static esa.mo.nmf.testbed.e2e.tests.SharedOutput.SEP;
import static esa.mo.nmf.testbed.e2e.tests.SharedOutput.SETUP_CLASS_SEP;
import static esa.mo.nmf.testbed.e2e.tests.SharedOutput.SETUP_CLASS_MSG;

/**
 * Several versions of the software of a mission, next to the factory version
 * that runs: ground sees each one that is on board as installed, and can
 * uninstall and install it again, unless a baseline uses it.
 */
public class SeveralVersionsTest {

    private static final String MISSION = "several-versions";
    private static final String FACTORY = "testbed-nmf-packages-"
            + System.getProperty("nmf.e2e.current.version") + ".nmfpack";
    private static final long TIMEOUT_MS = 10_000;

    private static final SupervisorHarness supervisorHarness = new SupervisorHarness();
    private static final PackageManagementHarness pm = new PackageManagementHarness(supervisorHarness);

    private static File nmfDir;
    private static GroundMOAdapterImpl adapter;

    @BeforeClass
    public static void startSupervisor() throws Exception {
        LOGGER.info(SETUP_CLASS_SEP + "\n" + SETUP_CLASS_MSG + "\n" + SETUP_CLASS_SEP);
        nmfDir = new FilesystemHarness(new File("target/filesystem-several-versions")).getNmfDir();
        supervisorHarness.setUp(nmfDir);
        pm.connect();
        adapter = new GroundMOAdapterImpl(NMFConsumer.retrieveProvidersFromDirectory(
                new URI(supervisorHarness.getDirectoryURI())).get(0));
    }

    @AfterClass
    public static void stopSupervisor() throws IOException {
        if (adapter != null) {
            adapter.closeConnections();
        }
        supervisorHarness.tearDown();
    }

    @Test
    public void anyVersionCanBeUninstalledAndInstalledAgain() throws Exception {
        LOGGER.info(SEP + "\nRunning: anyVersionCanBeUninstalledAndInstalledAgain()\n" + SEP);
        String first = installNewVersion("1.0");
        String second = installNewVersion("2.0");
        assertInstalled(true, FACTORY, first, second);

        assertNoError(pm.uninstall(first, false));
        assertInstalled(false, first);
        assertInstalled(true, FACTORY, second);
        Assert.assertFalse("Nothing of the version may be left", missionDir("1.0").exists());

        assertNoError(pm.install(first));
        assertInstalled(true, FACTORY, first, second);
    }

    /** The version was only set for the next start: the factory version still runs. */
    @Test
    public void theVersionOfThePrimaryBaselineIsNotUninstalled() throws Exception {
        LOGGER.info(SEP + "\nRunning: theVersionOfThePrimaryBaselineIsNotUninstalled()\n" + SEP);
        String name = installNewVersion("3.0");
        SoftwareBaseline before = readPrimaryBaseline();
        setPrimaryBaseline(before, "3.0");

        MOErrorException error = pm.uninstall(name, false);
        Assert.assertNotNull("The primary baseline uses this version", error);
        Assert.assertTrue("Ground must be told why: " + error.getExtraInformation(),
                String.valueOf(error.getExtraInformation()).contains("The primary baseline uses this version"));
        assertInstalled(true, name);

        setPrimaryBaseline(before, before.getMissionVersion());
        assertNoError(pm.uninstall(name, false));
        assertInstalled(false, name);
    }

    /** Makes a package of the software of the mission, and installs it. */
    private static String installNewVersion(String version) throws IOException {
        File jar = new File("target/several-versions-ground/" + version, "mission.jar");
        Files.createDirectories(jar.getParentFile().toPath());
        Files.writeString(jar.toPath(), "The software of the mission, version " + version);
        NMFPackageBuilder builder = new NMFPackageBuilder(new MetadataMission(MISSION, version));
        builder.addFileOrDirectory(jar);
        String name = builder.createPackage(new File(nmfDir, Deployment.DIR_PACKAGES)).getName();
        assertNoError(pm.install(name));
        return name;
    }

    private static void setPrimaryBaseline(SoftwareBaseline baseline, String missionVersion) throws Exception {
        adapter.launchAction("bootloader.set-primary-baseline", new Serializable[]{baseline.getNmfVersion(),
            missionVersion, baseline.getJava(), baseline.getMainClass()});
        long end = System.currentTimeMillis() + TIMEOUT_MS;
        while (!missionVersion.equals(readPrimaryBaseline().getMissionVersion())) {
            Assert.assertTrue("The primary baseline was not set to " + missionVersion,
                    System.currentTimeMillis() < end);
            Thread.sleep(100);
        }
    }

    private static SoftwareBaseline readPrimaryBaseline() throws IOException {
        return SoftwareBaseline.load(new File(new File(nmfDir, Deployment.DIR_BOOTLOADER),
                Deployment.FILE_BASELINE_PRIMARY));
    }

    private static File missionDir(String version) {
        return new File(new File(nmfDir, Deployment.DIR_JARS_MISSION), version);
    }

    private static void assertInstalled(boolean expected, String... names) throws IOException {
        FindPackageResponse response = pm.findAllPackages();
        Map<String, Boolean> installed = new TreeMap<>();
        for (int n = 0; n < response.getNames().size(); n++) {
            installed.put(response.getNames().get(n).getValue(), response.getInstalled().get(n));
        }
        for (String name : names) {
            Assert.assertEquals(name + " in " + installed, expected, installed.get(name));
        }
    }

    private static void assertNoError(MOErrorException error) {
        Assert.assertNull("Unexpected error: " + error, error);
    }
}
