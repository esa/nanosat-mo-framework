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

import esa.mo.nmf.testbed.e2e.PackageManagementHarness;
import esa.mo.nmf.testbed.e2e.SupervisorHarness;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Map;
import java.util.TreeMap;
import org.ccsds.moims.mo.mal.MOErrorException;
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
 * The factory version of the software baseline: a filesystem is generated with
 * the NMF and the software of the mission as two packages, which are installed.
 */
public class FactoryPackagesTest {

    private static final String VERSION = System.getProperty("nmf.e2e.current.version");
    private static final String NMF = "nmf-" + VERSION + ".nmfpack";
    /** Without a name in the pom, the package has the artifactId of the project. */
    private static final String MISSION = "testbed-nmf-packages-" + VERSION + ".nmfpack";

    private static final SupervisorHarness supervisorHarness = new SupervisorHarness();
    private static final PackageManagementHarness pm = new PackageManagementHarness(supervisorHarness);

    @BeforeClass
    public static void startSupervisor() throws IOException {
        LOGGER.info(SETUP_CLASS_SEP + "\n" + SETUP_CLASS_MSG + "\n" + SETUP_CLASS_SEP);
        supervisorHarness.setUp();
        pm.connect();
    }

    @AfterClass
    public static void stopSupervisor() throws IOException {
        supervisorHarness.tearDown();
    }

    @Test
    public void groundFindsThemAsInstalled() throws Exception {
        LOGGER.info(SEP + "\nRunning: groundFindsThemAsInstalled()\n" + SEP);
        Map<String, Boolean> installed = findPackages();
        Assert.assertEquals("In " + installed, Boolean.TRUE, installed.get(NMF));
        Assert.assertEquals("In " + installed, Boolean.TRUE, installed.get(MISSION));
    }

    /** A delta that is made from the official package can only be used with the very same file. */
    @Test
    public void theNMFIsTheOfficialPackage() throws Exception {
        LOGGER.info(SEP + "\nRunning: theNMFIsTheOfficialPackage()\n" + SEP);
        File[] official = new File(System.getProperty("nmf.official.package.dir")).listFiles();
        Assert.assertNotNull("Run via Maven (mvn test) so the official package is staged first.", official);
        Assert.assertEquals(1, official.length);
        Assert.assertEquals(-1, Files.mismatch(official[0].toPath(),
                new File(new File(supervisorHarness.getNmfDir(), "packages"), NMF).toPath()));
    }

    @Test
    public void theyCannotBeReplacedOrRemovedOnBoard() throws Exception {
        LOGGER.info(SEP + "\nRunning: theyCannotBeReplacedOrRemovedOnBoard()\n" + SEP);
        for (String name : new String[]{NMF, MISSION}) {
            MOErrorException error = pm.install(name);
            Assert.assertNotNull("The factory version cannot be installed over: " + name, error);
            error = pm.uninstall(name, false);
            Assert.assertNotNull("The factory version cannot be uninstalled: " + name, error);
            Assert.assertEquals(Boolean.TRUE, findPackages().get(name));
        }
    }

    private static Map<String, Boolean> findPackages() throws IOException {
        FindPackageResponse response = pm.findAllPackages();
        Map<String, Boolean> installed = new TreeMap<>();
        for (int n = 0; n < response.getNames().size(); n++) {
            installed.put(response.getNames().get(n).getValue(), response.getInstalled().get(n));
        }
        return installed;
    }
}
