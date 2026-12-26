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

import esa.mo.nmf.nmfpackage.metadata.Metadata;
import esa.mo.nmf.nmfpackage.metadata.MetadataMission;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Random;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.junit.Assert;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * Holds that a package stores its JAR files as they are, without compressing
 * them again, and still compresses its other files.
 * <p>
 * A stored JAR lets a package be regenerated from an older package and a
 * delta by copying bytes only, so the regenerated package is the very file
 * that was built on ground, whatever compression library the spacecraft has.
 */
public class PackageStoredJarsTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void aJarIsStoredAsItIsAndTheMetadataIsCompressed() throws IOException {
        byte[] content = new byte[10_000];
        new Random(1).nextBytes(content);
        File jar = tmp.newFile("a.jar");
        Files.write(jar.toPath(), content);

        NMFPackageBuilder builder = new NMFPackageBuilder(new MetadataMission("a-mission", "1.0"));
        builder.addFileOrDirectory(jar);
        File built = builder.createPackage(tmp.newFolder());

        try (ZipFile zip = new ZipFile(built)) {
            ZipEntry stored = zip.getEntry("jars-mission/1.0/a.jar");
            Assert.assertNotNull("The package must hold the JAR", stored);
            Assert.assertEquals("A JAR must be stored, not compressed again",
                    ZipEntry.STORED, stored.getMethod());
            Assert.assertEquals(content.length, stored.getCompressedSize());
            Assert.assertArrayEquals(content, zip.getInputStream(stored).readAllBytes());

            Assert.assertEquals("A file that is not a JAR must still be compressed",
                    ZipEntry.DEFLATED, zip.getEntry(Metadata.FILENAME).getMethod());
        }

        try (NMFPackage pack = new NMFPackage(built.getAbsolutePath())) {
            pack.verifyPackageIntegrity();
        }
    }
}
