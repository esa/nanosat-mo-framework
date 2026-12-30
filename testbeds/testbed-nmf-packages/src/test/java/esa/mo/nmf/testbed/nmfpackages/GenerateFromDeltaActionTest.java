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
import esa.mo.nmf.nmfpackage.NMFPackageBuilder;
import esa.mo.nmf.nmfpackage.NMFPackageDelta;
import esa.mo.nmf.nmfpackage.delta.DeltaOptions;
import esa.mo.nmf.nmfpackage.metadata.Metadata;
import esa.mo.nmf.nmfpackage.metadata.MetadataMission;
import esa.mo.nmf.nmfpackage.metadata.MetadataNMF;
import esa.mo.nmf.nmfpackage.utils.ChecksumGenerator;
import esa.mo.nmf.testbed.e2e.FilesystemHarness;
import esa.mo.nmf.testbed.e2e.PackageManagementHarness;
import esa.mo.nmf.testbed.e2e.SupervisorHarness;
import java.io.File;
import java.io.IOException;
import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import org.ccsds.moims.mo.mal.structures.URI;
import org.junit.AfterClass;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;
import static esa.mo.nmf.testbed.e2e.tests.SharedOutput.LOGGER;
import static esa.mo.nmf.testbed.e2e.tests.SharedOutput.SEP;
import static esa.mo.nmf.testbed.e2e.tests.SharedOutput.SETUP_CLASS_SEP;
import static esa.mo.nmf.testbed.e2e.tests.SharedOutput.SETUP_CLASS_MSG;

/**
 * Generates new packages on board from a delta, with the action
 * {@code package.generate-from-delta} of the Supervisor, and installs them. The
 * old package is the one in the packages folder. If it is not there any more,
 * the files that were installed from it are used instead.
 */
public class GenerateFromDeltaActionTest {

    private static final String GENERATE = "package.generate-from-delta";
    private static final String NEW_VERSION = "99.0";
    private static final String VERSION = System.getProperty("nmf.e2e.current.version");
    private static final String APP = "benchmark-" + VERSION + ".nmfpack";
    private static final String MISSION = "testbed-nmf-packages";
    private static final long TIMEOUT_MS = 60_000;

    private static final SupervisorHarness supervisorHarness = new SupervisorHarness();
    private static final PackageManagementHarness pm = new PackageManagementHarness(supervisorHarness);

    private static File nmfDir;
    private static File packages;
    private static File ground;
    private static GroundMOAdapterImpl adapter;

    @BeforeClass
    public static void startSupervisor() throws Exception {
        LOGGER.info(SETUP_CLASS_SEP + "\n" + SETUP_CLASS_MSG + "\n" + SETUP_CLASS_SEP);
        nmfDir = new FilesystemHarness(new File("target/filesystem-package-delta")).getNmfDir();
        packages = new File(nmfDir, Deployment.DIR_PACKAGES);
        // Another test of an earlier run may have left it in the filesystem that was copied
        Files.deleteIfExists(new File(packages, "benchmark-" + NEW_VERSION + ".nmfpack").toPath());
        ground = new File("target/package-delta-ground");
        Files.createDirectories(ground.toPath());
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
    public void generateAnAppFromItsOldPackage() throws Exception {
        LOGGER.info(SEP + "\nRunning: generateAnAppFromItsOldPackage()\n" + SEP);
        File onBoard = new File(packages, pm.createUpdatedPackage(APP, NEW_VERSION));
        File newPackage = new File(ground, onBoard.getName());
        Files.deleteIfExists(newPackage.toPath());
        Files.move(onBoard.toPath(), newPackage.toPath()); // It is on ground only

        generateOnBoard(new File(packages, APP), newPackage);

        Assert.assertNull("The generated package must be installed as any other", pm.update(newPackage.getName()));
    }

    @Test
    public void generateTheNMFFromItsFactoryPackage() throws Exception {
        LOGGER.info(SEP + "\nRunning: generateTheNMFFromItsFactoryPackage()\n" + SEP);
        File installed = installedVersion(Deployment.DIR_JARS_NMF);
        File oldPackage = new File(packages, "nmf-" + installed.getName() + ".nmfpack");
        Assert.assertTrue("The filesystem is generated with the package of the NMF", oldPackage.isFile());
        File newPackage = createNewVersion(installed, "nmf-core-", new MetadataNMF("nmf", NEW_VERSION));

        generateOnBoard(oldPackage, newPackage);

        Assert.assertTrue(hasLogged("of the package nmf from " + oldPackage.getName()));
        installBeside(newPackage, Deployment.DIR_JARS_NMF);
    }

    @Test
    public void generateTheMissionFromItsInstalledFiles() throws Exception {
        LOGGER.info(SEP + "\nRunning: generateTheMissionFromItsInstalledFiles()\n" + SEP);
        File installed = installedVersion(Deployment.DIR_JARS_MISSION);
        File onBoard = new File(packages, MISSION + "-" + VERSION + ".nmfpack");
        File newPackage = createNewVersion(installed, "barebone-nanosat-mo-supervisor-",
                new MetadataMission(MISSION, NEW_VERSION));
        // To save space on board, the package can be deleted
        File oldPackage = new File(ground, onBoard.getName());
        Files.move(onBoard.toPath(), oldPackage.toPath(), StandardCopyOption.REPLACE_EXISTING);

        generateOnBoard(oldPackage, newPackage);

        Assert.assertTrue(hasLogged("from the installed files"));
        installBeside(newPackage, Deployment.DIR_JARS_MISSION);
    }

    @Test
    public void aPackageThatExistsIsNotReplaced() throws Exception {
        LOGGER.info(SEP + "\nRunning: aPackageThatExistsIsNotReplaced()\n" + SEP);
        File oldPackage = new File(packages, APP);
        File onBoard = new File(packages, pm.createUpdatedPackage(APP, "98.0"));
        File delta = NMFPackageDelta.create(oldPackage, onBoard, ground, DeltaOptions.DEFAULT, null);
        Files.copy(delta.toPath(), new File(packages, delta.getName()).toPath());
        String[] before = sortedNames();
        FileTime written = Files.getLastModifiedTime(onBoard.toPath());

        launch(delta.getName());

        assertLogged("The package already exists: " + onBoard.getName());
        Assert.assertArrayEquals("The packages folder must stay as it is", before, sortedNames());
        Assert.assertEquals("The package must not be written again", written,
                Files.getLastModifiedTime(onBoard.toPath()));
    }

    @Test
    public void aFileThatIsNotADeltaGeneratesNothing() throws Exception {
        LOGGER.info(SEP + "\nRunning: aFileThatIsNotADeltaGeneratesNothing()\n" + SEP);
        String[] before = sortedNames();
        launch(APP);

        assertLogged("The package is not a delta");
        Assert.assertArrayEquals("The packages folder must stay as it is", before, sortedNames());
    }

    /** Returns the folder with the only version of a part of the software baseline that is not one of these tests. */
    private static File installedVersion(String dir) {
        File[] versions = new File(nmfDir, dir).listFiles(
                file -> file.isDirectory() && !file.getName().equals(NEW_VERSION));
        Assert.assertEquals("The filesystem is generated with one version", 1, versions.length);
        return versions[0];
    }

    /** Creates a package, on ground, with the JARs that are installed, of which one is new. */
    private static File createNewVersion(File installed, String changedJar, Metadata metadata) throws IOException {
        NMFPackageBuilder builder = new NMFPackageBuilder(metadata);
        File[] files = installed.listFiles(file -> !file.getName().equals(ChecksumGenerator.CHECKSUMS_FILENAME));
        Arrays.sort(files, Comparator.comparing(File::getName));
        for (File file : files) {
            if (file.getName().startsWith(changedJar)) {
                File changed = new File(ground, changedJar + NEW_VERSION + ".jar");
                writeChangedJar(file, changed);
                file = changed;
            }
            builder.addFileOrDirectory(file);
        }
        return builder.createPackage(ground);
    }

    /** Installs a generated package, and checks that it is beside the version that runs. */
    private static void installBeside(File newPackage, String dir) throws Exception {
        Assert.assertNull("The generated package must be installed as any other", pm.install(newPackage.getName()));
        File newBaseline = new File(new File(nmfDir, dir), NEW_VERSION);
        Assert.assertTrue("The new version must be beside the one that runs", newBaseline.isDirectory());
        Assert.assertTrue(ChecksumGenerator.verifyChecksums(newBaseline));
        Assert.assertTrue("The version that runs must stay", installedVersion(dir).isDirectory());
    }

    /** Writes a JAR again with another manifest, as a new version of it would have. */
    private static void writeChangedJar(File jar, File changed) throws IOException {
        try (ZipFile zip = new ZipFile(jar);
                ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(changed.toPath()))) {
            for (ZipEntry entry : Collections.list(zip.entries())) {
                ZipEntry copy = new ZipEntry(entry.getName());
                copy.setTime(entry.getTime());
                out.putNextEntry(copy);
                out.write(zip.getInputStream(entry).readAllBytes());
                if (entry.getName().equals("META-INF/MANIFEST.MF")) {
                    out.write(("Version: " + NEW_VERSION + "\r\n").getBytes(StandardCharsets.US_ASCII));
                }
                out.closeEntry();
            }
        }
    }

    /** Creates a delta on ground, has the Supervisor generate the new package, and compares it with the one on ground. */
    private static void generateOnBoard(File oldPackage, File newPackage) throws Exception {
        File delta = NMFPackageDelta.create(oldPackage, newPackage, ground, DeltaOptions.DEFAULT, null);
        Files.copy(delta.toPath(), new File(packages, delta.getName()).toPath());
        LOGGER.info("The delta has " + delta.length() + " bytes, for a package of " + newPackage.length());
        launch(delta.getName());

        // The package gets its name only once it is complete
        File generated = new File(packages, newPackage.getName());
        long deadline = System.currentTimeMillis() + TIMEOUT_MS;
        while (!generated.exists() && System.currentTimeMillis() < deadline) {
            Thread.sleep(100);
        }
        Assert.assertTrue("The package must be generated: " + generated, generated.exists());
        Assert.assertEquals("The generated package must be identical to the one on ground",
                -1, Files.mismatch(newPackage.toPath(), generated.toPath()));
    }

    private static void launch(String deltaName) throws Exception {
        Long id = adapter.launchAction(GENERATE, new Serializable[]{deltaName});
        Assert.assertNotNull("The action must be submitted", id);
        Assert.assertNotEquals("The Supervisor must have the action", Long.valueOf(-1), id);
    }

    private static void assertLogged(String text) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 10_000;
        while (!hasLogged(text) && System.currentTimeMillis() < deadline) {
            Thread.sleep(100);
        }
        Assert.assertTrue("The Supervisor must say why: " + text, hasLogged(text));
    }

    private static boolean hasLogged(String text) {
        return supervisorHarness.getProviderLog().stream().anyMatch(line -> line.contains(text));
    }

    private static String[] sortedNames() {
        String[] names = packages.list();
        Arrays.sort(names);
        return names;
    }
}
