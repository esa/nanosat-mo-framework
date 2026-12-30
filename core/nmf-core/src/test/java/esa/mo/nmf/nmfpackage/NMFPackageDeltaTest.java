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

import esa.mo.nmf.environment.Deployment;
import esa.mo.nmf.environment.DeploymentTooling;
import esa.mo.nmf.nmfpackage.delta.Compression;
import esa.mo.nmf.nmfpackage.delta.DeltaOptions;
import esa.mo.nmf.nmfpackage.delta.Encoding;
import esa.mo.nmf.nmfpackage.delta.GenerationMethod;
import esa.mo.nmf.nmfpackage.delta.OldContentAccess;
import esa.mo.nmf.nmfpackage.delta.PackageGenerationOptions;
import esa.mo.nmf.nmfpackage.metadata.InvalidPackageException;
import esa.mo.nmf.nmfpackage.metadata.Metadata;
import esa.mo.nmf.nmfpackage.metadata.MetadataDelta;
import esa.mo.nmf.nmfpackage.metadata.MetadataNMF;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collections;
import java.util.Properties;
import java.util.Random;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * Tests that a new package can be generated from an old one and a delta, and
 * that nothing is left behind when it cannot.
 */
public class NMFPackageDeltaTest {

    private static final Instant TIMESTAMP = Instant.parse("2026-12-30T10:00:00Z");

    @Rule
    public final TemporaryFolder tmp = new TemporaryFolder();

    /** The packages folder of a spacecraft that has the old package. */
    private File packages;
    private File oldPackage;
    private File newPackage;
    private File delta;
    private File root;

    @After
    public void resetTheNMFRoot() {
        DeploymentTooling.reset();
    }

    @Before
    public void createPackages() throws Exception {
        root = tmp.newFolder(Deployment.DIR_NMF);
        DeploymentTooling.initialize(root);
        packages = tmp.newFolder("packages");
        oldPackage = createPackage("1.0", "nmf", packages);
        newPackage = createPackage("2.0", "nmf", tmp.newFolder("ground"));
        File created = NMFPackageDelta.create(oldPackage, newPackage, tmp.newFolder("deltas"),
                DeltaOptions.DEFAULT, TIMESTAMP);
        delta = new File(packages, created.getName());
        Files.copy(created.toPath(), delta.toPath());
    }

    /** An NMF baseline with a JAR of which one entry changes, one JAR that stays, and a text file. */
    private File createPackage(String version, String name, File folder) throws Exception {
        File files = tmp.newFolder();
        byte[] library = new byte[40_000];
        new Random(1).nextBytes(library);
        writeJar(new File(files, "same.jar"), "same", "library", library);
        library[20_000] = (byte) version.charAt(0);
        writeJar(new File(files, "nmf-core-" + version + ".jar"), version, "library", library);
        Files.write(new File(files, "readme.txt").toPath(), ("The version is " + version).repeat(200)
                .getBytes(StandardCharsets.US_ASCII));

        NMFPackageBuilder builder = new NMFPackageBuilder(new MetadataNMF(name, version));
        builder.setTimestamp(TIMESTAMP);
        for (String file : new String[]{"nmf-core-" + version + ".jar", "readme.txt", "same.jar"}) {
            builder.addFileOrDirectory(new File(files, file));
        }
        return builder.createPackage(folder);
    }

    private static void writeJar(File file, String version, String name, byte[] content) throws IOException {
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(file.toPath()))) {
            for (String entry : new String[]{"version.txt", name}) {
                ZipEntry zipEntry = new ZipEntry(entry);
                zipEntry.setTime(TIMESTAMP.toEpochMilli());
                out.putNextEntry(zipEntry);
                out.write(entry.equals(name) ? content : version.repeat(50).getBytes(StandardCharsets.US_ASCII));
                out.closeEntry();
            }
        }
    }

    private void assertOnlyTheOldPackageAndTheDeltaAreThere() {
        Assert.assertArrayEquals(new String[]{delta.getName(), oldPackage.getName()}, sortedNames());
    }

    private String[] sortedNames() {
        String[] names = packages.list();
        Arrays.sort(names);
        return names;
    }

    @Test
    public void theMetadataOfADelta() throws Exception {
        Assert.assertEquals("nmf-1.0-to-2.0.nmfpack", delta.getName());
        try (NMFPackageDelta opened = new NMFPackageDelta(delta)) {
            MetadataDelta metadata = opened.getMetadata();
            Assert.assertEquals(Metadata.TYPE_DELTA, metadata.getPackageType());
            Assert.assertEquals("nmf", metadata.getPackageName());
            Assert.assertEquals("1.0-to-2.0", metadata.getPackageVersion());
            Assert.assertEquals("1.0", metadata.getOldVersion());
            Assert.assertEquals("2.0", metadata.getNewVersion());
            Assert.assertEquals(newPackage.length(), metadata.getNewSize());
        }
        Assert.assertTrue(delta.length() + " bytes for a package of " + newPackage.length(),
                delta.length() * 10 < newPackage.length());
    }

    @Test
    public void generateFromTheOldPackage() throws Exception {
        for (Compression compression : Compression.values()) {
            for (OldContentAccess access : OldContentAccess.values()) {
                try (NMFPackageDelta opened = new NMFPackageDelta(delta)) {
                    Assert.assertEquals(oldPackage, opened.findOldPackage(packages));
                    File generated = opened.generateFromPackage(oldPackage, packages,
                            new PackageGenerationOptions(compression, access));
                    Assert.assertEquals("nmf-2.0.nmfpack", generated.getName());
                    Assert.assertEquals(-1, Files.mismatch(newPackage.toPath(), generated.toPath()));
                    try (NMFPackage nmfPackage = new NMFPackage(generated.getPath())) {
                        nmfPackage.verifyPackageIntegrity();
                    }
                    Assert.assertTrue(generated.delete());
                }
                assertOnlyTheOldPackageAndTheDeltaAreThere();
            }
        }
    }

    /** The creation of a delta ends with its verification. */
    @Test
    public void everyEncodingCanBeUsed() throws Exception {
        for (Encoding encoding : Encoding.values()) {
            File created = NMFPackageDelta.create(oldPackage, newPackage, tmp.newFolder(),
                    new DeltaOptions(encoding, GenerationMethod.SMALLEST, encoding != Encoding.VCDIFF, 8), TIMESTAMP);
            Assert.assertTrue(encoding + ": " + created.length() + " bytes",
                    created.length() * 10 < newPackage.length());
        }
    }

    @Test
    public void generateFromTheInstalledFilesWithoutTheOldPackage() throws Exception {
        new NMFPackageManager(null).install(oldPackage.getPath(), root);
        Assert.assertTrue(oldPackage.delete());

        try (NMFPackageDelta opened = new NMFPackageDelta(delta)) {
            Assert.assertNull(opened.findOldPackage(packages));
            File generated = opened.generateFromInstalledFiles(root, packages, PackageGenerationOptions.DEFAULT);
            Assert.assertEquals(-1, Files.mismatch(newPackage.toPath(), generated.toPath()));
        }
    }

    @Test
    public void anInstalledFileThatHasChangedIsNoticed() throws Exception {
        new NMFPackageManager(null).install(oldPackage.getPath(), root);
        File jar = new File(root, "jars-nmf/1.0/same.jar");
        byte[] content = Files.readAllBytes(jar.toPath());
        content[content.length / 2]++;
        Files.write(jar.toPath(), content);

        try (NMFPackageDelta opened = new NMFPackageDelta(delta)) {
            opened.generateFromInstalledFiles(root, packages, PackageGenerationOptions.DEFAULT);
            Assert.fail("The generated package cannot be the one it should be");
        } catch (IOException ex) {
            Assert.assertTrue(ex.getMessage(), ex.getMessage().contains("not the one it should be"));
        }
        assertOnlyTheOldPackageAndTheDeltaAreThere();
    }

    @Test
    public void aPackageThatExistsIsNotReplaced() throws Exception {
        File existing = new File(packages, newPackage.getName());
        Files.write(existing.toPath(), "uploaded before".getBytes(StandardCharsets.US_ASCII));

        try (NMFPackageDelta opened = new NMFPackageDelta(delta)) {
            opened.generateFromPackage(oldPackage, packages, PackageGenerationOptions.DEFAULT);
            Assert.fail("The package is there already");
        } catch (IOException ex) {
            Assert.assertEquals("The package already exists: nmf-2.0.nmfpack", ex.getMessage());
        }
        Assert.assertEquals("uploaded before", Files.readString(existing.toPath()));
        Assert.assertTrue(existing.delete());
        assertOnlyTheOldPackageAndTheDeltaAreThere();
    }

    @Test
    public void aSnapshotThatExistsIsReplaced() throws Exception {
        File snapshot = createPackage("2.0-SNAPSHOT", "nmf", tmp.newFolder("snapshot"));
        File toSnapshot = NMFPackageDelta.create(oldPackage, snapshot, tmp.newFolder("snapshot-delta"),
                DeltaOptions.DEFAULT, TIMESTAMP);
        File existing = new File(packages, snapshot.getName());
        Files.write(existing.toPath(), "an earlier build".getBytes(StandardCharsets.US_ASCII));

        try (NMFPackageDelta opened = new NMFPackageDelta(toSnapshot)) {
            opened.generateFromPackage(oldPackage, packages, PackageGenerationOptions.DEFAULT);
        }
        Assert.assertEquals(-1, Files.mismatch(snapshot.toPath(), existing.toPath()));
    }

    /** A generation that was cut off, for example because the power was lost, leaves an unfinished file. */
    @Test
    public void anUnfinishedPackageIsReplaced() throws Exception {
        File unfinished = new File(packages, newPackage.getName() + ".part");
        Files.write(unfinished.toPath(), new byte[(int) newPackage.length() + 1_000]);

        try (NMFPackageDelta opened = new NMFPackageDelta(delta)) {
            File generated = opened.generateFromPackage(oldPackage, packages, PackageGenerationOptions.DEFAULT);
            Assert.assertEquals(-1, Files.mismatch(newPackage.toPath(), generated.toPath()));
        }
        Assert.assertFalse(unfinished.exists());
    }

    @Test
    public void anotherOldPackageIsRefused() throws Exception {
        File other = createPackage("1.0", "nmf", tmp.newFolder("other"));
        byte[] content = Files.readAllBytes(other.toPath());
        content[content.length - 1]++;
        Files.write(oldPackage.toPath(), content);

        try (NMFPackageDelta opened = new NMFPackageDelta(delta)) {
            Assert.assertNull(opened.findOldPackage(packages));
            opened.generateFromPackage(oldPackage, packages, PackageGenerationOptions.DEFAULT);
            Assert.fail("The old package is not the one that the delta was made from");
        } catch (IOException ex) {
            Assert.assertTrue(ex.getMessage(), ex.getMessage().contains("not the one that the delta was made from"));
        }
        assertOnlyTheOldPackageAndTheDeltaAreThere();
    }

    @Test
    public void twoDifferentPackagesGiveNoDelta() throws Exception {
        File other = createPackage("2.0", "another", tmp.newFolder("other"));
        File folder = tmp.newFolder("no-delta");
        try {
            NMFPackageDelta.create(oldPackage, other, folder, DeltaOptions.DEFAULT, TIMESTAMP);
            Assert.fail("They are not two versions of the same package");
        } catch (InvalidPackageException ex) {
            Assert.assertTrue(ex.getMessage(), ex.getMessage().contains("two versions of the same package"));
        }
        Assert.assertEquals(0, folder.list().length);
    }

    @Test
    public void aDeltaIsNeverInstalled() throws Exception {
        try {
            new NMFPackageManager(null).install(delta.getPath(), root);
            Assert.fail("A delta is not a package that can be installed");
        } catch (IOException ex) {
            Assert.assertNotNull(ex.getMessage());
        }
        Assert.assertFalse(new File(root, NMFPackageBuilder.DIR_DELTA).exists());
    }

    @Test
    public void aDeltaWithAnUnsafeNameOrVersionOrAnotherFormatIsRefused() throws Exception {
        String[][] changes = {
            {Metadata.PACKAGE_NAME, "../../etc/nmf"},
            {MetadataDelta.DELTA_NEW_VERSION, "../../etc/2.0"},
            {MetadataDelta.DELTA_OLD_VERSION, ".."},
            {MetadataDelta.DELTA_NEW_SHA256, "0"},
            {MetadataDelta.DELTA_NEW_SIZE, "-1"},
            {MetadataDelta.DELTA_FORMAT, "2"}
        };
        for (String[] change : changes) {
            try (NMFPackageDelta opened = new NMFPackageDelta(changeMetadata(change[0], change[1]))) {
                Assert.fail("The delta must be refused: " + change[0] + " of " + opened);
            } catch (InvalidPackageException ex) {
                Assert.assertNotNull(ex.getMessage());
            }
        }
    }

    /** Writes the delta again with another value in its metadata. */
    private File changeMetadata(String key, String value) throws IOException {
        File changed = tmp.newFile();
        try (ZipFile zip = new ZipFile(delta);
                OutputStream file = Files.newOutputStream(changed.toPath());
                ZipOutputStream out = new ZipOutputStream(file)) {
            for (ZipEntry entry : Collections.list(zip.entries())) {
                byte[] content = zip.getInputStream(entry).readAllBytes();
                if (entry.getName().equals(Metadata.FILENAME)) {
                    Properties properties = new Properties();
                    properties.load(new ByteArrayInputStream(content));
                    properties.setProperty(key, value);
                    ByteArrayOutputStream metadata = new ByteArrayOutputStream();
                    properties.store(metadata, null);
                    content = metadata.toByteArray();
                }
                out.putNextEntry(new ZipEntry(entry.getName()));
                out.write(content);
                out.closeEntry();
            }
        }
        return changed;
    }

    @Test
    public void aDeltaIsReproducible() throws Exception {
        File again = NMFPackageDelta.create(oldPackage, newPackage, tmp.newFolder("again"),
                DeltaOptions.DEFAULT, TIMESTAMP);
        Assert.assertEquals(-1, Files.mismatch(delta.toPath(), again.toPath()));
    }
}
