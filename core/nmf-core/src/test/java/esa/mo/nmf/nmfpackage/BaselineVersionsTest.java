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
package esa.mo.nmf.nmfpackage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import esa.mo.nmf.environment.Deployment;
import esa.mo.nmf.environment.SoftwareBaseline;
import esa.mo.nmf.nmfpackage.metadata.Metadata;
import esa.mo.nmf.nmfpackage.metadata.MetadataJava;
import esa.mo.nmf.nmfpackage.metadata.MetadataMission;
import esa.mo.nmf.nmfpackage.metadata.MetadataNMF;
import esa.mo.nmf.nmfpackage.utils.ChecksumGenerator;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * Several versions of the NMF, of the software of the mission and of Java can be
 * installed next to each other. Each one is installed as long as its files are
 * on board, and can be uninstalled if nothing uses it.
 */
public class BaselineVersionsTest {

    private static final String JAVA_RUNTIME = "jre-21.0.0";

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final NMFPackageManager manager = new NMFPackageManager(null);
    private final String classpath = System.getProperty("java.class.path");
    private final String javaHome = System.getProperty("java.home");

    private File root;
    private File previousRoot;

    @Before
    public void useATemporaryNMFRoot() throws Exception {
        root = tmp.newFolder(Deployment.DIR_NMF);
        previousRoot = setNMFRoot(root);
    }

    @After
    public void restoreTheNMFRoot() throws Exception {
        System.setProperty("java.class.path", classpath);
        System.setProperty("java.home", javaHome);
        setNMFRoot(previousRoot);
    }

    @Test
    public void everyVersionOnBoardIsInstalled() throws IOException {
        String first = install(nmf("6.1", "first"));
        String second = install(nmf("6.2", "second"));
        String notInstalled = nmf("6.3", "third");

        assertTrue(manager.isPackageInstalled(first));
        assertTrue(manager.isPackageInstalled(second));
        assertFalse(manager.isPackageInstalled(notInstalled));
        assertEquals("6.1", manager.getInstalledVersion(first));
        assertEquals("6.2", manager.getInstalledVersion(second));
        assertTrue(manager.replacesInstalledPackage(first));
        assertFalse(manager.replacesInstalledPackage(notInstalled));
    }

    @Test
    public void anOlderVersionCanBeUninstalled() throws IOException {
        String first = install(nmf("6.1", "first"));
        String second = install(nmf("6.2", "second"));

        uninstall(first);
        assertFalse(manager.isPackageInstalled(first));
        assertFalse("Nothing of the version may be left", new File(root, "jars-nmf/6.1").exists());
        assertTrue(manager.isPackageInstalled(second));
        assertTrue("The receipt is of the other version",
                new File(Deployment.getInstallationsTrackerDir(), "nmf.receipt").isFile());
    }

    @Test
    public void aVersionCanBeInstalledAgain() throws IOException {
        String first = install(nmf("6.1", "first"));
        String second = install(nmf("6.2", "second"));

        uninstall(second);
        assertFalse(manager.isPackageInstalled(second));
        assertFalse(manager.replacesInstalledPackage(second));
        assertTrue("The version before it is still on board", manager.isPackageInstalled(first));

        install(second);
        assertTrue(manager.isPackageInstalled(second));
    }

    /** The bootloader starts the primary baseline, and falls back to the secondary one. */
    @Test
    public void aVersionThatABaselineUsesIsNotUninstalled() throws IOException {
        String nmf = install(nmf("6.2", "nmf"));
        String mission = install(mission("1.4", "mission"));
        for (String role : new String[]{Deployment.ROLE_PRIMARY, Deployment.ROLE_SECONDARY}) {
            setBaseline(role, "6.2", "1.4", "system");
            assertRefused(nmf, "The " + role + " baseline uses this version");
            assertRefused(mission, "The " + role + " baseline uses this version");
            setBaseline(role, "6.3", "1.5", "system");
        }
        uninstall(nmf);
        uninstall(mission);
        assertFalse(manager.isPackageInstalled(nmf));
        assertFalse(manager.isPackageInstalled(mission));
    }

    /** It can be neither the primary nor the secondary baseline, just after these were changed. */
    @Test
    public void theVersionThatRunsIsNotUninstalled() throws IOException {
        String mission = install(mission("1.4", "mission"));
        String jar = new File(root, "jars-mission/1.4/library.jar").getPath();
        System.setProperty("java.class.path", classpath + File.pathSeparator + jar);
        assertRefused(mission, "The Supervisor runs this version");
        System.setProperty("java.class.path", classpath);
        uninstall(mission);

        String java = install(java("java"));
        System.setProperty("java.home", new File(root, "java/" + JAVA_RUNTIME).getPath());
        assertRefused(java, "The Supervisor runs this version");
    }

    @Test
    public void aJavaRuntimeThatABaselineUsesIsNotUninstalled() throws IOException {
        String java = install(java("java"));
        String program = "java/" + JAVA_RUNTIME + "/bin/java";
        for (String path : new String[]{program, new File(root, program).getPath()}) {
            setBaseline(Deployment.ROLE_PRIMARY, "6.2", "1.4", path);
            assertRefused(java, "The primary baseline uses this version");
        }
    }

    /** A Java runtime has folders in its folder. */
    @Test
    public void aJavaRuntimeLeavesNoFolders() throws IOException {
        String java = install(java("java"));
        assertTrue(manager.isPackageInstalled(java));

        uninstall(java);
        assertFalse(manager.isPackageInstalled(java));
        assertFalse(new File(root, "java/" + JAVA_RUNTIME).exists());
        assertFalse(manager.replacesInstalledPackage(java));
    }

    @Test
    public void anotherBuildOfASnapshotIsNotTheInstalledOne() throws IOException {
        String installed = install(nmf("6.3-SNAPSHOT", "build one"));
        String other = nmf("6.3-SNAPSHOT", "build two");

        assertTrue(manager.isPackageInstalled(installed));
        assertFalse(manager.isPackageInstalled(other));
        install(other);
        assertTrue(manager.isPackageInstalled(other));
        assertFalse(manager.isPackageInstalled(installed));
    }

    /** For example, if the power is lost. The checksums are the last file that is written. */
    @Test
    public void aVersionThatWasInstalledInPartCanBeInstalledAgain() throws IOException {
        String nmf = install(nmf("6.2", "nmf"));
        Files.delete(checksums("jars-nmf/6.2"));

        assertFalse(manager.isPackageInstalled(nmf));
        assertFalse(manager.replacesInstalledPackage(nmf));
        install(nmf);
        assertTrue(manager.isPackageInstalled(nmf));
    }

    /** Otherwise it could neither be uninstalled nor installed again. */
    @Test
    public void aVersionThatLostAFileCanBeRepaired() throws IOException {
        String nmf = install(nmf("6.2", "nmf"));
        Files.delete(new File(root, "jars-nmf/6.2/library.jar").toPath());

        assertTrue(manager.isPackageInstalled(nmf));
        uninstall(nmf);
        install(nmf);
        assertTrue(new File(root, "jars-nmf/6.2/library.jar").isFile());
    }

    /** Up to version 6.0 of the NMF, uninstalling a version left its checksums. */
    @Test
    public void checksumsWithoutFilesAreNotAnInstalledVersion() throws IOException {
        String nmf = install(nmf("6.2", "nmf"));
        Files.delete(new File(root, "jars-nmf/6.2/nmf-6.2.jar").toPath());
        Files.delete(new File(root, "jars-nmf/6.2/library.jar").toPath());
        assertTrue(Files.exists(checksums("jars-nmf/6.2")));

        assertFalse(manager.isPackageInstalled(nmf));
        assertFalse(manager.replacesInstalledPackage(nmf));
    }

    /** The version of a filesystem that an earlier version of the plugin generated has no receipt. */
    @Test
    public void aVersionWithoutAReceiptIsInstalled() throws IOException {
        String nmf = install(nmf("6.0", "nmf"));
        Files.delete(new File(Deployment.getInstallationsTrackerDir(), "nmf.receipt").toPath());

        assertTrue(manager.isPackageInstalled(nmf));
        uninstall(nmf);
        assertFalse(new File(root, "jars-nmf/6.0").exists());
    }

    @Test
    public void aDamagedReceiptDoesNotKeepAVersionInstalled() throws IOException {
        String nmf = nmf("6.2", "nmf");
        Path receipt = new File(Deployment.getInstallationsTrackerDir(), "nmf.receipt").toPath();
        for (String content : new String[]{"not a receipt", "info.metadata-version=not a number"}) {
            install(nmf);
            Files.writeString(receipt, content);

            uninstall(nmf);
            assertFalse(manager.isPackageInstalled(nmf));
            assertFalse(Files.exists(receipt));
        }
    }

    private String install(String nmfPackage) throws IOException {
        manager.install(nmfPackage, root);
        return nmfPackage;
    }

    private void uninstall(String nmfPackage) throws IOException {
        try (NMFPackage opened = new NMFPackage(nmfPackage)) {
            manager.uninstall(opened.getMetadata(), false);
        }
    }

    private void assertRefused(String nmfPackage, String reason) {
        IOException ex = assertThrows(IOException.class, () -> uninstall(nmfPackage));
        assertTrue(ex.getMessage(), ex.getMessage().contains(reason));
        assertTrue("The version must be left as it is", manager.isPackageInstalled(nmfPackage));
    }

    private Path checksums(String folder) {
        return new File(new File(root, folder), ChecksumGenerator.CHECKSUMS_FILENAME).toPath();
    }

    private void setBaseline(String role, String nmf, String mission, String java) throws IOException {
        File file = Deployment.getBaselineFile(role);
        Files.createDirectories(file.getParentFile().toPath());
        new SoftwareBaseline(nmf, mission, java, "esa.mo.nmf.Supervisor").store(file);
    }

    private String nmf(String version, String content) throws IOException {
        return createPackage(new MetadataNMF("nmf", version), "nmf-" + version + ".jar", content);
    }

    private String mission(String version, String content) throws IOException {
        return createPackage(new MetadataMission("mission", version), "mission-" + version + ".jar", content);
    }

    private String createPackage(Metadata metadata, String jar, String content) throws IOException {
        File folder = tmp.newFolder();
        NMFPackageBuilder builder = new NMFPackageBuilder(metadata);
        for (String name : new String[]{jar, "library.jar"}) {
            File file = new File(folder, name);
            Files.writeString(file.toPath(), content + " " + name);
            builder.addFileOrDirectory(file);
        }
        return builder.createPackage(tmp.newFolder()).getPath();
    }

    private String java(String content) throws IOException {
        File runtime = new File(tmp.newFolder(), JAVA_RUNTIME);
        for (String name : new String[]{"bin/java", "lib/modules", "lib/server/libjvm.so", "release"}) {
            Path file = runtime.toPath().resolve(name);
            Files.createDirectories(file.getParent());
            Files.writeString(file, content + " " + name);
        }
        NMFPackageBuilder builder = new NMFPackageBuilder(new MetadataJava("test-jre", "21.0.0"));
        builder.addFileOrDirectory(runtime);
        return builder.createPackage(tmp.newFolder()).getPath();
    }

    /** Points the framework at the given NMF root, and returns the one it used before. */
    private static File setNMFRoot(File dir) throws Exception {
        Field field = Deployment.class.getDeclaredField("pathNMF");
        field.setAccessible(true);
        File previous = (File) field.get(null);
        field.set(null, dir);
        return previous;
    }
}
