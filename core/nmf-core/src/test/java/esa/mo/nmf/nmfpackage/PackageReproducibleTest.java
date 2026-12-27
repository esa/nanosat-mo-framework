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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.Enumeration;
import java.util.TimeZone;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.ccsds.moims.mo.mal.structures.Time;
import org.junit.Assert;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * Holds that a package built twice from the same files, stamped with the same
 * time, is the same file byte for byte, so that a release can be rebuilt from
 * its source and give the published checksum.
 * <p>
 * The time of the build used to reach a package in three places: the time of
 * each file, the creation timestamp of the metadata, and a comment that
 * {@link java.util.Properties} writes in the metadata. The time of each file
 * was also kept in the local time zone, and the files of a directory were
 * taken in the order of the filesystem.
 */
public class PackageReproducibleTest {

    private static final Instant TIME = Instant.parse("2026-12-20T18:29:00Z");

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void theSameFilesAndTimeGiveTheSamePackage() throws IOException {
        File folder = tmp.newFolder("jars");
        for (String name : new String[]{"c.jar", "a.jar", "b.properties"}) {
            Files.write(new File(folder, name).toPath(), name.getBytes(StandardCharsets.UTF_8));
        }

        TimeZone zone = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
            byte[] first = Files.readAllBytes(build(folder).toPath());
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"));
            byte[] second = Files.readAllBytes(build(folder).toPath());
            Assert.assertArrayEquals("The same files and time must give the same package", first, second);
        } finally {
            TimeZone.setDefault(zone);
        }
    }

    @Test
    public void everyFileAndTheMetadataCarryTheTime() throws IOException {
        File folder = tmp.newFolder("jars");
        Files.write(new File(folder, "b.jar").toPath(), new byte[]{1});
        Files.write(new File(folder, "a.jar").toPath(), new byte[]{2});
        File built = build(folder);

        LocalDateTime expected = LocalDateTime.ofInstant(TIME, ZoneOffset.UTC);
        try (ZipFile zip = new ZipFile(built)) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            Assert.assertEquals("jars-mission/1.0/jars/a.jar", entries.nextElement().getName());
            Assert.assertEquals("The files of a directory go in name order",
                    "jars-mission/1.0/jars/b.jar", entries.nextElement().getName());
            for (ZipEntry entry : Collections.list(zip.entries())) {
                Assert.assertEquals(entry.getName(), expected, entry.getTimeLocal());
            }

            String metadata = new String(zip.getInputStream(zip.getEntry(Metadata.FILENAME)).readAllBytes(),
                    StandardCharsets.ISO_8859_1);
            Assert.assertTrue(metadata, metadata.contains(Metadata.PACKAGE_TIMESTAMP + "="
                    + new Time(TIME.toEpochMilli()).toReadableString().replace(":", "\\:")));
            Assert.assertFalse("The metadata must have no line ending in a carriage return",
                    metadata.contains("\r"));
            Assert.assertEquals("The metadata must have no comment with the time of writing",
                    1, metadata.lines().filter(line -> line.startsWith("#")).count());
        }

        try (NMFPackage pack = new NMFPackage(built.getAbsolutePath())) {
            pack.verifyPackageIntegrity();
        }
    }

    @Test
    public void theOutputTimestampOfMavenIsParsed() {
        Assert.assertEquals(TIME, NMFPackageBuilder.parseOutputTimestamp("2026-12-20T18:29:00Z"));
        Assert.assertEquals(TIME, NMFPackageBuilder.parseOutputTimestamp("2026-12-20T19:29:00+01:00"));
        Assert.assertEquals(TIME, NMFPackageBuilder.parseOutputTimestamp(String.valueOf(TIME.getEpochSecond())));
        Assert.assertNull("Not set", NMFPackageBuilder.parseOutputTimestamp(null));
        Assert.assertNull("Shorter than two characters means no time, as in Maven",
                NMFPackageBuilder.parseOutputTimestamp("a"));
        try {
            NMFPackageBuilder.parseOutputTimestamp("yesterday");
            Assert.fail("A value of neither form must be refused");
        } catch (IllegalArgumentException expected) {
            Assert.assertTrue(expected.getMessage(), expected.getMessage().contains("yesterday"));
        }
    }

    private File build(File folder) throws IOException {
        NMFPackageBuilder builder = new NMFPackageBuilder(new MetadataMission("a-mission", "1.0"));
        builder.addFileOrDirectory(folder);
        builder.setTimestamp(TIME);
        return builder.createPackage(tmp.newFolder());
    }
}
