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

import esa.mo.nmf.nmfpackage.delta.DeltaOptions;
import esa.mo.nmf.nmfpackage.delta.Effort;
import esa.mo.nmf.nmfpackage.delta.Encoding;
import esa.mo.nmf.nmfpackage.delta.GenerationMethod;
import esa.mo.nmf.nmfpackage.delta.NMFZipOutputStream;
import esa.mo.nmf.nmfpackage.delta.PackageGenerationOptions;
import esa.mo.nmf.nmfpackage.metadata.MetadataNMF;
import esa.mo.nmf.nmfpackage.utils.ChecksumGenerator;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.Random;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.Assert;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * Holds that this version of the NMF can still read the deltas of an earlier
 * one. The files in {@code src/test/resources/released-deltas} stand for what
 * was uploaded before: an old package, and the deltas to its next version, with
 * every effort.
 *
 * <p>
 * They were written with {@link #main}. Once a version of the NMF is released
 * with the format, they must not be written again: a new version of the format
 * gets files of its own.
 */
public class ReleasedDeltasTest {

    private static final String FOLDER = "src/test/resources/released-deltas";
    private static final String OLD_PACKAGE = "nmf-1.0.nmfpack";
    private static final String NEW_SHA256 = "af7a11e6b6070cd9ae4f4847ad4dd30f054f79ef2577b21c2e64e6578a6ee876";
    private static final Instant TIMESTAMP = Instant.parse("2026-12-30T00:00:00Z");

    @Rule
    public final TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void theyStillGenerateTheSamePackage() throws Exception {
        File[] deltas = new File(FOLDER).listFiles((dir, name) -> name.startsWith("delta-"));
        Assert.assertEquals(Effort.values().length + 1, deltas.length);
        for (File file : deltas) {
            try (NMFPackageDelta delta = new NMFPackageDelta(file)) {
                delta.checkEncoding();
                File generated = delta.generateFromPackage(new File(FOLDER, OLD_PACKAGE), tmp.getRoot(),
                        PackageGenerationOptions.DEFAULT);
                Assert.assertEquals(file.getName(), NEW_SHA256, ChecksumGenerator.sha256Hex(generated));
                Files.delete(generated.toPath());
            }
        }
    }

    /**
     * Writes the files that this test reads.
     *
     * @param args the folder to write them to
     * @throws IOException on a problem with a file
     */
    public static void main(String[] args) throws IOException {
        File folder = new File(args[0]);
        File work = Files.createTempDirectory("released-deltas").toFile();
        File oldPackage = createPackage(work, "1.0");
        File newPackage = createPackage(work, "2.0");
        Files.createDirectories(folder.toPath());
        Files.copy(oldPackage.toPath(), new File(folder, OLD_PACKAGE).toPath(), StandardCopyOption.REPLACE_EXISTING);
        for (Effort effort : Effort.values()) {
            createDelta(oldPackage, newPackage, effort.encoding(), GenerationMethod.SMALLEST, folder);
        }
        createDelta(oldPackage, newPackage, Encoding.NMF, GenerationMethod.COPY, folder);
        System.out.println("NEW_SHA256 = " + ChecksumGenerator.sha256Hex(newPackage));
    }

    private static void createDelta(File oldPackage, File newPackage, Encoding encoding, GenerationMethod method,
            File folder) throws IOException {
        File delta = NMFPackageDelta.create(oldPackage, newPackage, oldPackage.getParentFile(),
                new DeltaOptions(encoding, method, true, 8), TIMESTAMP);
        String name = "delta-" + encoding + "-" + method + ".nmfpack";
        Files.move(delta.toPath(), new File(folder, name.toLowerCase(Locale.ROOT)).toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    /** A small package with every kind of file that a delta treats in its own way. */
    private static File createPackage(File work, String version) throws IOException {
        boolean isNew = version.equals("2.0");
        File library = new File(work, "library-" + version + ".jar");
        try (ZipOutputStream jar = new NMFZipOutputStream(Files.newOutputStream(library.toPath()))) {
            add(jar, "version.txt", version.getBytes(StandardCharsets.US_ASCII), 6);
            for (int n = 0; n < 12; n++) {
                byte[] text = text(n, 300 + 50 * n);
                add(jar, "Class" + n, (isNew && n % 4 == 0) ? change(text) : text, 1 + n % 9);
            }
            add(jar, "native.so", isNew ? change(noise(1, 2_000)) : noise(1, 2_000), 6);
            add(jar, "stored.txt", isNew ? change(text(20, 1_000)) : text(20, 1_000), 0);
        }
        File foreign = new File(work, "foreign.jar"); // Compressed in a way that the NMF cannot do again
        try (ZipOutputStream jar = new ZipOutputStream(Files.newOutputStream(foreign.toPath())) {
            {
                def.setStrategy(Deflater.HUFFMAN_ONLY);
            }
        }) {
            add(jar, "same.txt", text(30, 500), 6);
            add(jar, "changed.txt", isNew ? change(text(31, 1_500)) : text(31, 1_500), 6);
        }
        File same = new File(work, "same.jar");
        try (ZipOutputStream jar = new NMFZipOutputStream(Files.newOutputStream(same.toPath()))) {
            add(jar, "same.txt", text(40, 1_000), 6);
        }
        File model = new File(work, "model.bin");
        Files.write(model.toPath(), isNew ? change(noise(2, 4_000)) : noise(2, 4_000));
        File table = new File(work, "table.bin"); // Has many places where almost nothing changes
        Files.write(table.toPath(), isNew ? change(zeros(3, 8_000)) : zeros(3, 8_000));

        NMFPackageBuilder builder = new NMFPackageBuilder(new MetadataNMF("nmf", version));
        builder.setTimestamp(TIMESTAMP);
        for (File file : new File[]{foreign, library, model, same, table}) {
            builder.addFileOrDirectory(file);
        }
        return builder.createPackage(work);
    }

    private static void add(ZipOutputStream out, String name, byte[] content, int level) throws IOException {
        ZipEntry entry = new ZipEntry(name);
        entry.setTimeLocal(LocalDateTime.ofInstant(TIMESTAMP, ZoneOffset.UTC));
        if (level == 0) {
            CRC32 crc = new CRC32();
            crc.update(content);
            entry.setMethod(ZipEntry.STORED);
            entry.setSize(content.length);
            entry.setCrc(crc.getValue());
        } else {
            out.setLevel(level);
        }
        out.putNextEntry(entry);
        out.write(content);
        out.closeEntry();
    }

    private static byte[] text(long seed, int length) {
        String[] words = {"parameter ", "action ", "alert ", "archive ", "the ", "= ", "42 "};
        Random random = new Random(seed);
        StringBuilder text = new StringBuilder();
        while (text.length() < length) {
            text.append(words[random.nextInt(words.length)]);
        }
        return text.toString().getBytes(StandardCharsets.US_ASCII);
    }

    private static byte[] noise(long seed, int length) {
        byte[] noise = new byte[length];
        new Random(seed).nextBytes(noise);
        return noise;
    }

    /** Zeros, with a random byte at every 16th place. */
    private static byte[] zeros(long seed, int length) {
        byte[] content = new byte[length];
        Random random = new Random(seed);
        for (int n = 0; n < length; n += 16) {
            content[n] = (byte) random.nextInt();
        }
        return content;
    }

    /** Changes single bytes, and moves the second half by a few bytes, as a new version of a file would. */
    private static byte[] change(byte[] content) {
        int half = content.length / 2;
        byte[] changed = new byte[content.length + 11];
        System.arraycopy(content, 0, changed, 0, half);
        System.arraycopy(content, half, changed, half + 11, content.length - half);
        for (int n = 5; n < changed.length; n += 70) {
            changed[n] += 4;
        }
        return changed;
    }
}
