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
package esa.mo.nmf.filesystem;

import esa.mo.nmf.environment.Deployment;
import esa.mo.nmf.environment.DeploymentTooling;
import esa.mo.nmf.nmfpackage.NMFPackageManager;
import esa.mo.nmf.nmfpackage.metadata.MetadataMission;
import esa.mo.nmf.nmfpackage.metadata.MetadataNMF;
import esa.mo.nmf.nmfpackage.utils.ChecksumGenerator;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.util.List;
import java.util.SortedMap;
import java.util.TreeMap;
import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * Unit tests for how {@link BaselinePackagesGenerator} puts the software
 * baseline in the filesystem: from packages that are kept in the packages
 * folder, and that are installed as on board.
 */
public class BaselinePackagesGeneratorTest {

    private static final Instant TIME = Instant.parse("2026-12-30T12:00:00Z");

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private File nmfRoot;
    private File ground;

    @Before
    public void createFolders() throws IOException {
        nmfRoot = tmp.newFolder("nanosat-mo-framework");
        ground = tmp.newFolder("ground");
    }

    @After
    public void resetDeployment() {
        DeploymentTooling.reset();
    }

    @Test
    public void bothPackagesAreKeptAndInstalled() throws IOException {
        File nmf = createNMF(jars("core", "a.jar", "b.jar"));
        File mission = createMission("my-mission", jars("mission", "supervisor.jar"));
        addToFilesystem(nmf, mission);

        Assert.assertEquals(List.of("my-mission-1.0.nmfpack", "nmf-6.1.nmfpack"), names("packages"));
        Assert.assertEquals("The package must be the same file on ground and in the filesystem", -1,
                Files.mismatch(nmf.toPath(), new File(nmfRoot, "packages/nmf-6.1.nmfpack").toPath()));
        Assert.assertEquals(List.of(ChecksumGenerator.CHECKSUMS_FILENAME, "a.jar", "b.jar"), names("jars-nmf/6.1"));
        Assert.assertEquals(List.of(ChecksumGenerator.CHECKSUMS_FILENAME, "supervisor.jar"),
                names("jars-mission/1.0"));
        Assert.assertTrue(isInstalled("nmf-6.1.nmfpack"));
        Assert.assertTrue(isInstalled("my-mission-1.0.nmfpack"));
    }

    @Test
    public void anotherBuildReplacesThePackagesOfTheSameVersion() throws IOException {
        addToFilesystem(createNMF(jars("core", "a.jar", "library-1.0.jar")),
                createMission("old-name", jars("mission", "supervisor.jar")));
        // Written by the generation of the bootloader files: nothing can be installed over it
        new BootloaderGenerator(nmfRoot).generate("6.1", "1.0", "esa.mo.nmf.Supervisor", "none");

        addToFilesystem(createNMF(jars("core", "a.jar", "library-2.0.jar")),
                createMission("new-name", jars("mission", "supervisor.jar")));

        Assert.assertEquals("Only the packages of the last build", List.of("new-name-1.0.nmfpack", "nmf-6.1.nmfpack"),
                names("packages"));
        Assert.assertEquals("A JAR that is not used any more must not be on the classpath",
                List.of(ChecksumGenerator.CHECKSUMS_FILENAME, "a.jar", "library-2.0.jar"), names("jars-nmf/6.1"));
        Assert.assertEquals(List.of("new-name.receipt", "nmf.receipt"), names("etc/installations-tracker"));
    }

    @Test
    public void theComparisonNamesTheJarsThatAreNotTheSame() throws IOException {
        SortedMap<String, File> jars = jars("core", "a.jar", "b.jar", "library-1.0.jar");
        File official = createNMF(jars);
        Assert.assertTrue(BaselinePackagesGenerator.compareJars(official, jars).isEmpty());

        SortedMap<String, File> others = jars("core", "a.jar", "library-2.0.jar");
        others.put("b.jar", write("changed", "b.jar"));
        Assert.assertEquals("[b.jar, library-1.0.jar, library-2.0.jar]",
                BaselinePackagesGenerator.compareJars(official, others).toString());
    }

    private void addToFilesystem(File nmf, File mission) throws IOException {
        BaselinePackagesGenerator generator = new BaselinePackagesGenerator(nmfRoot);
        generator.add(nmf);
        generator.add(mission);
    }

    private File createNMF(SortedMap<String, File> jars) {
        return BaselinePackagesGenerator.createPackage(new MetadataNMF("nmf", "6.1"), jars, TIME, ground);
    }

    private File createMission(String name, SortedMap<String, File> jars) {
        return BaselinePackagesGenerator.createPackage(new MetadataMission(name, "1.0"), jars, TIME, ground);
    }

    private SortedMap<String, File> jars(String folder, String... names) throws IOException {
        SortedMap<String, File> jars = new TreeMap<>();
        for (String name : names) {
            jars.put(name, write(folder, name));
        }
        return jars;
    }

    /** Writes a file whose content depends on its folder and its name. */
    private File write(String folder, String name) throws IOException {
        File file = new File(new File(tmp.getRoot(), folder), name);
        Files.createDirectories(file.getParentFile().toPath());
        Files.write(file.toPath(), (folder + name).getBytes(StandardCharsets.UTF_8));
        return file;
    }

    private List<String> names(String folder) {
        String[] names = new File(nmfRoot, folder).list();
        Assert.assertNotNull("Missing folder: " + folder, names);
        return List.of(names).stream().sorted().toList();
    }

    private boolean isInstalled(String packageName) {
        DeploymentTooling.initialize(nmfRoot);
        return new NMFPackageManager(null).isPackageInstalled(
                new File(new File(nmfRoot, Deployment.DIR_PACKAGES), packageName).getPath());
    }
}
