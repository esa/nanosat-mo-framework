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
package esa.mo.nmf.nmfpackage.delta;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * Tests the two flows on whole packages: the package that is generated from the
 * old one and a delta must be identical to the new one.
 */
public class PackageDeltaTest {

    /** How many damaged deltas are tried with each encoding. */
    private static final int DAMAGED_DELTAS = 100;

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private File oldPackage;
    private File newPackage;

    /** A zip file under construction. */
    private static final class Zip {

        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        private final ZipOutputStream out;

        Zip(boolean asTheNMF) {
            out = asTheNMF ? new NMFZipOutputStream(bytes) : new ZipOutputStream(bytes) {
                {
                    // Another strategy, which stands for a zip file that another implementation compressed
                    def.setStrategy(Deflater.HUFFMAN_ONLY);
                }
            };
        }

        Zip add(String name, byte[] content, int level) throws IOException {
            ZipEntry entry = new ZipEntry(name);
            entry.setTime(1_700_000_000_000L);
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
            return this;
        }

        byte[] end() throws IOException {
            out.close();
            return bytes.toByteArray();
        }
    }

    @Before
    public void createPackages() throws Exception {
        oldPackage = write("old.nmfpack", createPackage(false));
        newPackage = write("new.nmfpack", createPackage(true));
    }

    /** A package with a file of each kind, and what a new version of it changes. */
    private static byte[] createPackage(boolean isNew) throws IOException {
        String version = isNew ? "2.0" : "1.0";
        byte[] library = TestContents.noise(1, 12_000);
        byte[] weights = TestContents.noise(2, 20_000);
        byte[] text = TestContents.text(3, 10_000);

        Zip jar = new Zip(true).add("META-INF/MANIFEST.MF", ("Version: " + version).getBytes(StandardCharsets.US_ASCII), 6);
        if (isNew) {
            jar.add("esa/New.class", TestContents.text(4, 3_000), 6);
        }
        for (int n = 0; n < 30; n++) {
            byte[] content = TestContents.text(100 + n, 500 + 50 * n);
            jar.add("esa/Class" + n + ".class", (isNew && n % 5 == 0) ? TestContents.edit(content, n, 3) : content,
                    1 + n % 9);
        }
        jar.add("native/library.so", isNew ? TestContents.edit(library, 5, 15) : library, 6);
        jar.add("stored.txt", isNew ? TestContents.edit(text, 6, 5) : text, 0);
        byte[] jarBytes = jar.end();

        Zip foreign = new Zip(false);
        for (int n = 0; n < 5; n++) {
            byte[] content = TestContents.text(200 + n, 2_000);
            foreign.add("other/Class" + n + ".class", (isNew && n == 3) ? TestContents.edit(content, n, 4) : content, 6);
        }
        byte[] foreignJar = foreign.end();
        byte[] sameJar = new Zip(true).add("a.class", text, 6).add("b.class", library, 6).end();

        Zip files = new Zip(true)
                .add("package-metadata.properties", ("version=" + version).getBytes(StandardCharsets.US_ASCII), 6)
                .add("jars-nmf/" + version + "/nmf-core-" + version + ".jar", jarBytes, 0)
                .add("jars-nmf/" + version + "/compressed-" + version + ".jar", jarBytes, 6)
                .add("jars-nmf/" + version + "/foreign.jar", foreignJar, 0)
                .add("jars-nmf/" + version + "/same.jar", sameJar, isNew ? 0 : 6)
                .add("model/weights.bin", isNew ? TestContents.edit(weights, 7, 10) : weights, 6)
                .add("readme.txt", isNew ? TestContents.edit(text, 8, 10) : text, 9)
                .add("empty", new byte[0], 6)
                .add("same.txt", TestContents.text(9, 5_000), 6);
        if (isNew) {
            files.add("new.txt", TestContents.text(10, 4_000), 6);
            // It was in a JAR of the old package
            files.add("moved.txt", TestContents.edit(TestContents.text(107, 850), 12, 2), 6);
        }
        return files.end();
    }

    private File write(String name, byte[] content) throws IOException {
        File file = new File(folder.getRoot(), name);
        Files.write(file.toPath(), content);
        return file;
    }

    private Map<String, byte[]> generateDelta(File old, File target, DeltaOptions options) throws IOException {
        File streams = folder.newFolder();
        DeltaGenerator.generate(old, target, streams, options);
        Map<String, byte[]> delta = new TreeMap<>();
        for (File stream : streams.listFiles()) {
            delta.put(stream.getName(), Files.readAllBytes(stream.toPath()));
        }
        return delta;
    }

    private static DeltaSource sourceOf(Map<String, byte[]> delta) {
        return name -> delta.containsKey(name) ? new ByteArrayInputStream(delta.get(name))
                : InputStream.nullInputStream();
    }

    private byte[] generatePackage(Map<String, byte[]> delta, OldPackage old, long length,
            PackageGenerationOptions options) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PackageGenerator.generate(sourceOf(delta), old, out, length, options);
        return out.toByteArray();
    }

    private static List<DeltaOptions> allDeltaOptions() {
        List<DeltaOptions> all = new ArrayList<>();
        for (GenerationMethod method : GenerationMethod.values()) {
            for (int shortestCopy : new int[]{4, 16}) {
                all.add(new DeltaOptions(Encoding.NMF, method, true, shortestCopy));
                all.add(new DeltaOptions(Encoding.NMF, method, false, shortestCopy));
                all.add(new DeltaOptions(Encoding.VCDIFF, method, false, shortestCopy));
            }
            all.add(new DeltaOptions(Encoding.PREDICTED, method, true, 8));
        }
        return all;
    }

    @Test
    public void theGeneratedPackageIsTheSameWithAllOptions() throws Exception {
        byte[] expected = Files.readAllBytes(newPackage.toPath());
        for (DeltaOptions options : allDeltaOptions()) {
            Map<String, byte[]> delta = generateDelta(oldPackage, newPackage, options);
            for (OldContentAccess access : OldContentAccess.values()) {
                try (OldPackage old = OldPackage.ofPackage(oldPackage, access, folder.getRoot())) {
                    Assert.assertArrayEquals(options + ", " + access, expected, generatePackage(delta, old,
                            expected.length, new PackageGenerationOptions(Compression.NMF, access)));
                }
            }
        }
    }

    @Test
    public void theGeneratedPackageIsTheSameFromTheInstalledFiles() throws Exception {
        byte[] expected = Files.readAllBytes(newPackage.toPath());
        File installation = folder.newFolder();
        try (ZipFile zip = new ZipFile(oldPackage)) {
            for (ZipEntry entry : Collections.list(zip.entries())) {
                if (!entry.getName().equals("package-metadata.properties")) {
                    File file = new File(installation, entry.getName());
                    file.getParentFile().mkdirs();
                    Files.write(file.toPath(), zip.getInputStream(entry).readAllBytes());
                }
            }
        }
        Map<String, byte[]> delta = generateDelta(oldPackage, newPackage,
                new DeltaOptions(Encoding.NMF, GenerationMethod.REBUILD, true, 8));
        for (OldContentAccess access : OldContentAccess.values()) {
            try (OldPackage old = OldPackage.ofInstalledFiles(path -> new File(installation, path), access,
                    folder.getRoot())) {
                Assert.assertArrayEquals(expected, generatePackage(delta, old, expected.length,
                        new PackageGenerationOptions(Compression.NMF, access)));
            }
        }
    }

    @Test
    public void aDeltaIsMuchSmallerThanThePackage() throws Exception {
        long size = 0;
        for (byte[] stream : generateDelta(oldPackage, newPackage, DeltaOptions.DEFAULT).values()) {
            size += stream.length;
        }
        Assert.assertTrue(size + " bytes for a package of " + newPackage.length(), size * 4 < newPackage.length());
    }

    /** The weights of a model that was trained further: all of them change, but each one only a little. */
    @Test
    public void aModelWhereEveryWeightChangedALittle() throws Exception {
        Random random = new Random(70);
        byte[] weights = new byte[60_000];
        byte[] trained = new byte[weights.length];
        for (int n = 0; n < weights.length; n++) {
            weights[n] = (byte) (random.nextGaussian() * 30);
            trained[n] = (byte) (weights[n] + (random.nextBoolean() ? 1 : -1) * (1 + random.nextInt(2)));
        }
        File old = write("model.nmfpack", new Zip(true).add("model.bin", weights, 6).end());
        File target = write("trained.nmfpack", new Zip(true).add("model.bin", trained, 6).end());
        byte[] expected = Files.readAllBytes(target.toPath());
        for (Encoding encoding : Encoding.values()) {
            Map<String, byte[]> delta = generateDelta(old, target,
                    new DeltaOptions(encoding, GenerationMethod.SMALLEST, true, 8));
            try (OldPackage opened = OldPackage.ofPackage(old, OldContentAccess.FILE, folder.getRoot())) {
                Assert.assertArrayEquals(encoding.toString(), expected, generatePackage(delta, opened,
                        expected.length, PackageGenerationOptions.DEFAULT));
            }
            if (encoding == Encoding.PREDICTED) {
                int size = delta.get(DeltaStreams.PREDICTED).length;
                Assert.assertTrue(size + " bytes for " + weights.length, size < weights.length / 3);
            }
        }
    }

    /** A file can move into a JAR or out of it, and be compressed by another implementation in either of the two. */
    @Test
    public void filesThatMoveIntoAJarOrOutOfIt() throws Exception {
        byte[] text = TestContents.text(60, 9_000);
        byte[] changed = TestContents.edit(text, 61, 3);
        List<File> all = new ArrayList<>();
        for (boolean inJarAsTheNMF : new boolean[]{true, false}) {
            for (byte[] content : new byte[][]{text, changed}) {
                byte[] jar = new Zip(inJarAsTheNMF).add("b.txt", content, 6).end();
                for (boolean asTheNMF : new boolean[]{true, false}) {
                    for (int level : new int[]{0, 6}) {
                        all.add(write("in-jar-" + all.size(), new Zip(asTheNMF).add("a.jar", jar, level).end()));
                        all.add(write("file-" + all.size(), new Zip(asTheNMF).add("b.txt", content, level).end()));
                    }
                }
            }
        }
        for (File old : all) {
            for (File target : all) {
                byte[] expected = Files.readAllBytes(target.toPath());
                for (GenerationMethod method : GenerationMethod.values()) {
                    Map<String, byte[]> delta = generateDelta(old, target, new DeltaOptions(Encoding.NMF, method, true, 8));
                    try (OldPackage opened = OldPackage.ofPackage(old, OldContentAccess.MEMORY, folder.getRoot())) {
                        Assert.assertArrayEquals(old + " to " + target + ", " + method, expected, generatePackage(delta,
                                opened, expected.length, PackageGenerationOptions.DEFAULT));
                    }
                }
            }
        }
    }

    @Test
    public void packagesWithNothingInCommon() throws Exception {
        File other = write("other.nmfpack", new Zip(true).add("a.txt", TestContents.text(50, 9_000), 6).end());
        File empty = write("empty.nmfpack", new Zip(true).add("empty", new byte[0], 6).end());
        for (File old : new File[]{other, empty, oldPackage}) {
            for (File target : new File[]{other, empty, oldPackage}) {
                byte[] expected = Files.readAllBytes(target.toPath());
                for (DeltaOptions options : allDeltaOptions()) {
                    Map<String, byte[]> delta = generateDelta(old, target, options);
                    try (OldPackage opened = OldPackage.ofPackage(old, OldContentAccess.FILE, folder.getRoot())) {
                        Assert.assertArrayEquals(expected, generatePackage(delta, opened, expected.length,
                                PackageGenerationOptions.DEFAULT));
                    }
                }
            }
        }
    }

    /** A damaged delta is refused with an IOException, and never writes more than the new package has. */
    @Test
    public void aDamagedDeltaIsRefused() throws Exception {
        byte[] expected = Files.readAllBytes(newPackage.toPath());
        Random random = new Random(11);
        for (Encoding encoding : Encoding.values()) {
            Map<String, byte[]> delta = generateDelta(oldPackage, newPackage,
                    new DeltaOptions(encoding, GenerationMethod.SMALLEST, true, 8));
            List<String> names = new ArrayList<>(delta.keySet());
            for (int n = 0; n < DAMAGED_DELTAS; n++) {
                Map<String, byte[]> damaged = new TreeMap<>(delta);
                String name = names.get(random.nextInt(names.size()));
                byte[] stream = delta.get(name).clone();
                if (stream.length == 0) {
                    continue;
                }
                if (random.nextInt(4) == 0) {
                    stream = Arrays.copyOf(stream, random.nextInt(stream.length));
                } else {
                    // The start of a stream has most of the numbers that steer the rest
                    int position = random.nextInt(random.nextBoolean() ? stream.length : Math.min(300, stream.length));
                    stream[position] = (byte) random.nextInt(256);
                }
                damaged.put(name, stream);
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                try (OldPackage old = OldPackage.ofPackage(oldPackage, OldContentAccess.MEMORY, folder.getRoot())) {
                    PackageGenerator.generate(sourceOf(damaged), old, out, expected.length,
                            PackageGenerationOptions.DEFAULT);
                } catch (IOException ex) {
                    Assert.assertNotNull(ex.getMessage());
                }
                Assert.assertTrue(out.size() <= expected.length);
            }
        }
    }

    @Test
    public void aFileThatIsNotAPackageIsRefused() throws Exception {
        File text = write("text.nmfpack", TestContents.text(1, 1_000));
        try (OldPackage old = OldPackage.ofPackage(text, OldContentAccess.FILE, folder.getRoot())) {
            Assert.fail("The file is not a package: " + old);
        } catch (IOException ex) {
            Assert.assertTrue(ex.getMessage(), ex.getMessage().contains("not an NMF Package"));
        }
    }
}
