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
package esa.mo.nmf.testbed.performance.delta;

import esa.mo.nmf.nmfpackage.NMFPackageBuilder;
import esa.mo.nmf.nmfpackage.NMFPackageDelta;
import esa.mo.nmf.nmfpackage.delta.Compression;
import esa.mo.nmf.nmfpackage.delta.DeltaOptions;
import esa.mo.nmf.nmfpackage.delta.Encoding;
import esa.mo.nmf.nmfpackage.delta.GenerationMethod;
import esa.mo.nmf.nmfpackage.delta.OldContentAccess;
import esa.mo.nmf.nmfpackage.delta.PackageGenerationOptions;
import esa.mo.nmf.nmfpackage.metadata.MetadataNMF;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Measures the NMF Package Delta on two versions of a package. The process and
 * the results are in {@code core/nmf-package-delta/Benchmark_Results.md}.
 *
 * <pre>
 * package        &lt;name&gt; &lt;version&gt; &lt;folder with the files&gt; &lt;output folder&gt;
 * ground         &lt;old package&gt; &lt;new package&gt; &lt;output folder&gt;
 * ground-options &lt;old package&gt; &lt;new package&gt; &lt;output folder&gt;
 * board          &lt;old package&gt; &lt;delta&gt; [&lt;runs&gt;]
 * board-options  &lt;old package&gt; &lt;delta&gt; [&lt;runs&gt;]
 * </pre>
 *
 * The first part creates a package. The parts for the ground generate the
 * deltas, with every encoding or with every option, and print their sizes. The
 * parts for the board generate the new package from a delta, with the default
 * options or with every option of the Supervisor, and print how long it takes.
 * Only these have to run on the computer of a spacecraft. Each delta and each
 * generated package is verified.
 */
public final class PackageDeltaBenchmark {

    private static final int DEFAULT_RUNS = 4;

    /** Every package and delta has the same date, so that a repeated benchmark has the same files. */
    private static final Instant TIMESTAMP = Instant.parse("2026-12-30T00:00:00Z");

    /** For the results. What the NMF itself prints is left out, as it would be in between. */
    private static final PrintStream OUT = System.out;

    private PackageDeltaBenchmark() {
    }

    /**
     * Runs one of the parts of the benchmark.
     *
     * @param args the part, and its arguments
     * @throws IOException if a file is not a package, or on a problem with a
     * file
     */
    public static void main(String[] args) throws IOException {
        System.setOut(new PrintStream(OutputStream.nullOutputStream()));
        Logger.getLogger("").setLevel(Level.WARNING);
        String part = (args.length == 0) ? "" : args[0];
        int runs = (args.length == 4 && part.startsWith("board")) ? Integer.parseInt(args[3]) : DEFAULT_RUNS;

        if (part.equals("package") && args.length == 5) {
            createPackage(args[1], args[2], new File(args[3]), new File(args[4]));
        } else if (part.equals("ground") && args.length == 4) {
            compareEncodings(new File(args[1]), new File(args[2]), new File(args[3]));
        } else if (part.equals("ground-options") && args.length == 4) {
            compareDeltaOptions(new File(args[1]), new File(args[2]), new File(args[3]));
        } else if (part.equals("board") && args.length >= 3) {
            generatePackage(new File(args[1]), new File(args[2]), runs);
        } else if (part.equals("board-options") && args.length >= 3) {
            comparePackageGenerationOptions(new File(args[1]), new File(args[2]), runs);
        } else {
            OUT.println("package        <name> <version> <folder with the files> <output folder>");
            OUT.println("ground         <old package> <new package> <output folder>");
            OUT.println("ground-options <old package> <new package> <output folder>");
            OUT.println("board          <old package> <delta> [<runs>]");
            OUT.println("board-options  <old package> <delta> [<runs>]");
        }
    }

    private static void createPackage(String name, String version, File content, File folder) throws IOException {
        File[] files = content.listFiles();
        if (files == null || files.length == 0) {
            throw new IOException("The folder has no files: " + content);
        }
        Arrays.sort(files, Comparator.comparing(File::getName));
        NMFPackageBuilder builder = new NMFPackageBuilder(new MetadataNMF(name, version));
        builder.setTimestamp(TIMESTAMP);
        for (File file : files) {
            builder.addFileOrDirectory(file);
        }
        Files.createDirectories(folder.toPath());
        File created = builder.createPackage(folder);
        OUT.println(created + ": " + created.length() + " bytes");
    }

    private static void compareEncodings(File oldPackage, File newPackage, File folder) throws IOException {
        printGroundHeader(oldPackage, newPackage);
        for (Encoding encoding : Encoding.values()) {
            createDelta(oldPackage, newPackage, folder, new DeltaOptions(encoding,
                    GenerationMethod.SMALLEST, encoding != Encoding.VCDIFF, 8));
        }
    }

    private static void compareDeltaOptions(File oldPackage, File newPackage, File folder) throws IOException {
        printGroundHeader(oldPackage, newPackage);
        for (Encoding encoding : Encoding.values()) {
            for (boolean corrections : (encoding == Encoding.VCDIFF) ? new boolean[]{false}
                    : new boolean[]{true, false}) {
                for (GenerationMethod method : GenerationMethod.values()) {
                    // The predicted encoding takes longer, and has the same copies as the one of the NMF
                    for (int shortestCopy : (encoding == Encoding.PREDICTED) ? new int[]{8}
                            : new int[]{4, 8, 16, 32}) {
                        createDelta(oldPackage, newPackage, folder,
                                new DeltaOptions(encoding, method, corrections, shortestCopy));
                    }
                }
            }
        }
    }

    private static void printGroundHeader(File oldPackage, File newPackage) {
        printComputer();
        OUT.println("# " + oldPackage + " (" + oldPackage.length() + " bytes) to "
                + newPackage + " (" + newPackage.length() + " bytes)");
        OUT.printf("%-10s %-9s %-12s %14s %14s %9s %9s%n", "encoding", "method", "corrections", "shortest copy",
                "delta [bytes]", "share", "time [s]");
    }

    /** Creates a delta, which is verified, and prints its size and how long it took. */
    private static void createDelta(File oldPackage, File newPackage, File folder, DeltaOptions options)
            throws IOException {
        long start = System.nanoTime();
        File delta = NMFPackageDelta.create(oldPackage, newPackage, folder, options, TIMESTAMP);
        OUT.printf(Locale.ROOT, "%-10s %-9s %-12s %14d %14d %8.2f%% %9.1f%n", options.encoding(), options.method(),
                options.corrections(), options.shortestCopy(), delta.length(),
                100.0 * delta.length() / newPackage.length(), (System.nanoTime() - start) / 1e9);
        String name = options.encoding() + "-" + options.method() + (options.corrections() ? "-corrections-" : "-")
                + options.shortestCopy() + ".nmfpack";
        Files.move(delta.toPath(), new File(folder, name).toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    private static void generatePackage(File oldPackage, File deltaFile, int runs) throws IOException {
        Path folder = Files.createTempDirectory(Path.of("").toAbsolutePath(), "benchmark");
        try (NMFPackageDelta delta = new NMFPackageDelta(deltaFile)) {
            Times times = measure(() -> delta.generateFromPackage(oldPackage, folder.toFile(),
                    PackageGenerationOptions.DEFAULT), runs);
            OUT.printf("%-50s %10d of %10d bytes %s, heap limit %d MB, memory of the process %s%n",
                    deltaFile, deltaFile.length(), delta.getMetadata().getNewSize(), times,
                    Runtime.getRuntime().maxMemory() / (1 << 20), readMemoryOfTheProcess());
        } finally {
            delete(folder.toFile());
        }
    }

    private static void comparePackageGenerationOptions(File oldPackage, File deltaFile, int runs)
            throws IOException {
        Path folder = Files.createTempDirectory(Path.of("").toAbsolutePath(), "benchmark");
        try (NMFPackageDelta delta = new NMFPackageDelta(deltaFile)) {
            File installation = Files.createDirectory(folder.resolve("installation")).toFile();
            install(oldPackage, installation.toPath());
            printComputer();
            OUT.println("# " + deltaFile + " (" + deltaFile.length() + " bytes), generates "
                    + delta.getMetadata().getNewSize() + " bytes");
            OUT.printf("%-12s %-12s %-16s%n", "compression", "old content", "old package");
            for (Compression compression : Compression.values()) {
                for (OldContentAccess access : OldContentAccess.values()) {
                    PackageGenerationOptions options = new PackageGenerationOptions(compression, access);
                    OUT.printf("%-12s %-12s %-16s %s%n", compression, access, "package",
                            measure(() -> delta.generateFromPackage(oldPackage, folder.toFile(), options), runs));
                    OUT.printf("%-12s %-12s %-16s %s%n", compression, access, "installed files",
                            measure(() -> delta.generateFromInstalledFiles(installation, folder.toFile(), options),
                                    runs));
                }
            }
        } finally {
            delete(folder.toFile());
        }
    }

    private static void printComputer() {
        OUT.println("# Java " + System.getProperty("java.version") + ", " + System.getProperty("os.arch") + ", "
                + Runtime.getRuntime().availableProcessors() + " processors, heap limit "
                + Runtime.getRuntime().maxMemory() / (1 << 20) + " MB");
    }

    /** A generation of a package, which is measured. */
    @FunctionalInterface
    private interface Generation {

        File run() throws IOException;
    }

    /**
     * How long the generation of a package took: the first time, when Java
     * still compiles its code, as in a Supervisor that does it once, and the
     * median of the next times.
     */
    private record Times(List<Double> times, String failure) {

        @Override
        public String toString() {
            if (failure != null) {
                return failure;
            }
            String first = String.format(Locale.ROOT, "first %7.2f s", times.get(0));
            List<Double> later = times.stream().skip(1).sorted().toList();
            return later.isEmpty() ? first
                    : first + String.format(Locale.ROOT, ", then %7.2f s", later.get(later.size() / 2));
        }
    }

    private static Times measure(Generation generation, int runs) {
        List<Double> times = new ArrayList<>();
        try {
            for (int n = 0; n < runs; n++) {
                long start = System.nanoTime();
                File generated = generation.run();
                times.add((System.nanoTime() - start) / 1e9);
                Files.delete(generated.toPath()); // A package that exists is not generated again
            }
        } catch (IOException ex) {
            return new Times(times, "failed: " + ex.getMessage());
        } catch (OutOfMemoryError ex) {
            return new Times(times, "not enough memory");
        }
        return new Times(times, null);
    }

    /** Returns the most memory that this process had so far, with everything that Java needs. Only on Linux. */
    private static String readMemoryOfTheProcess() throws IOException {
        File status = new File("/proc/self/status");
        if (status.isFile()) {
            for (String line : Files.readAllLines(status.toPath())) {
                if (line.startsWith("VmHWM:")) {
                    return Long.parseLong(line.replaceAll("\\D", "")) / 1024 + " MB";
                }
            }
        }
        return "not known";
    }

    /** Puts the files of a package where an installation puts them. */
    private static void install(File nmfPackage, Path root) throws IOException {
        try (ZipFile zip = new ZipFile(nmfPackage)) {
            for (ZipEntry entry : Collections.list(zip.entries())) {
                Path target = root.resolve(entry.getName()).normalize();
                if (!target.startsWith(root)) {
                    throw new IOException("The package has a file outside its folder: " + entry.getName());
                }
                Files.createDirectories(target.getParent());
                Files.copy(zip.getInputStream(entry), target);
            }
        }
    }

    private static void delete(File file) throws IOException {
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) {
                delete(child);
            }
        }
        Files.deleteIfExists(file.toPath());
    }
}
