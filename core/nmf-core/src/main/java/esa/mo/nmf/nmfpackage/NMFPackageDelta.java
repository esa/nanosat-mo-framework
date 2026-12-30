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

import esa.mo.helpertools.misc.Const;
import esa.mo.nmf.nmfpackage.delta.DeltaGenerator;
import esa.mo.nmf.nmfpackage.delta.DeltaOptions;
import esa.mo.nmf.nmfpackage.delta.DeltaSummary;
import esa.mo.nmf.nmfpackage.delta.Effort;
import esa.mo.nmf.nmfpackage.delta.Encoding;
import esa.mo.nmf.nmfpackage.delta.OldPackage;
import esa.mo.nmf.nmfpackage.delta.PackageGenerationOptions;
import esa.mo.nmf.nmfpackage.delta.PackageGenerator;
import esa.mo.nmf.nmfpackage.metadata.InvalidPackageException;
import esa.mo.nmf.nmfpackage.metadata.Metadata;
import esa.mo.nmf.nmfpackage.metadata.MetadataDelta;
import esa.mo.nmf.nmfpackage.utils.ChecksumGenerator;
import esa.mo.nmf.nmfpackage.utils.HelperNMFPackage;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.zip.ZipEntry;

/**
 * A delta package: what has to be uploaded to generate a new NMF Package on
 * board, from an old one that is already there. The generated package is
 * identical to the new package, byte for byte, and is then installed as any
 * other package.
 * <p>
 * This is a beta feature.
 *
 * @author Cesar Coelho
 */
public final class NMFPackageDelta implements AutoCloseable {

    private static final Logger LOGGER = Logger.getLogger(NMFPackageDelta.class.getName());

    /** Suffix of a package that is not complete yet, which the Package Management service does not list. */
    private static final String UNFINISHED_SUFFIX = ".part";

    private final File file;
    private final NMFPackage delta;
    private final MetadataDelta metadata;

    /**
     * Opens a delta package, and checks that it is complete and that this
     * version of the NMF can read it.
     *
     * @param file The delta package.
     * @throws IOException If the file is not a delta package, is damaged, or
     * cannot be read.
     */
    public NMFPackageDelta(File file) throws IOException {
        this.file = file;
        this.delta = new NMFPackage(file.getPath());
        try {
            this.metadata = delta.getMetadata().castToDelta();
            if (metadata == null) {
                throw new InvalidPackageException("The package is not a delta, but of type '"
                        + delta.getMetadata().getPackageType() + "': " + file.getName());
            }
            metadata.checkDeltaValues();
            if (metadata.getFormat() != PackageGenerator.FORMAT_VERSION) {
                throw new InvalidPackageException("The delta has the format " + metadata.getFormat()
                        + ", but this version of the NMF reads the format " + PackageGenerator.FORMAT_VERSION);
            }
            delta.verifyPackageIntegrity();
        } catch (IOException ex) {
            delta.close();
            throw ex;
        }
    }

    /**
     * Returns the metadata of the delta.
     *
     * @return the metadata of the delta
     */
    public MetadataDelta getMetadata() {
        return metadata;
    }

    /**
     * Checks that the delta has the encoding of one of the levels of
     * {@link Effort}. Only these encodings are supported on board. The others can
     * be read as well, but only to compare them on ground.
     *
     * @throws IOException If the delta has another encoding, or cannot be read.
     */
    public void checkEncoding() throws IOException {
        Encoding encoding = PackageGenerator.readEncoding(this::openStream);
        if (!Effort.hasEncoding(encoding)) {
            throw new InvalidPackageException("The encoding " + encoding + " of the delta is not supported on board. "
                    + "The delta must be generated with one of the efforts: " + Effort.names());
        }
    }

    /**
     * Finds the old package that the delta was made from, by its metadata and
     * its SHA-256.
     *
     * @param packagesFolder The folder with the packages.
     * @return The old package, or null if it is not in the folder.
     * @throws IOException If the folder or a package cannot be read.
     */
    public File findOldPackage(File packagesFolder) throws IOException {
        File[] files = packagesFolder.listFiles((folder, name) -> name.endsWith("." + Const.NMF_PACKAGE_SUFFIX));
        if (files == null) {
            throw new IOException("The packages folder could not be read: " + packagesFolder);
        }
        Arrays.sort(files, Comparator.comparing(File::getName));
        for (File candidate : files) {
            if (isOldPackage(candidate) && metadata.getOldSHA256().equals(ChecksumGenerator.sha256Hex(candidate))) {
                return candidate;
            }
        }
        return null;
    }

    private boolean isOldPackage(File candidate) {
        try (NMFPackage other = new NMFPackage(candidate.getPath())) {
            return metadata.getPackageName().equals(other.getMetadata().getPackageName())
                    && metadata.getOldVersion().equals(other.getMetadata().getPackageVersion());
        } catch (IOException ex) {
            LOGGER.log(Level.FINE, "Not a package that a delta can use: " + candidate.getName(), ex);
            return false;
        }
    }

    /**
     * Checks that the new package can be generated in a folder, before any work
     * is done.
     *
     * @param folder The folder where the new package is to be written.
     * @throws IOException If the folder has the new package already, or does not
     * have the space for it. A package with a SNAPSHOT version is not final, so
     * it may be there: it is then replaced.
     */
    public void checkFolder(File folder) throws IOException {
        refuseToReplace(getNewPackageFile(folder));
        if (folder.getUsableSpace() < metadata.getNewSize()) {
            throw new IOException("There is not enough space for the new package: it has "
                    + metadata.getNewSize() + " bytes, and " + folder.getUsableSpace() + " are free");
        }
    }

    private void refuseToReplace(File newPackage) throws IOException {
        if (newPackage.exists() && !NMFPackageManager.isSnapshotVersion(metadata.getNewVersion())) {
            throw new IOException("The package already exists: " + newPackage.getName());
        }
    }

    private File getNewPackageFile(File folder) {
        return new File(folder, metadata.getPackageName() + "-" + metadata.getNewVersion()
                + "." + Const.NMF_PACKAGE_SUFFIX);
    }

    /**
     * Generates the new package from the old package.
     *
     * @param oldPackage The old package.
     * @param folder The folder where the new package is written.
     * @param options How the package is generated.
     * @return The new package.
     * @throws IOException If the old package is not the one that the delta was
     * made from, if the folder has the new package already (see
     * {@link #checkFolder}), if the generated package is not the one it should
     * be, or on a problem with a file. No package is left behind then.
     */
    public File generateFromPackage(File oldPackage, File folder, PackageGenerationOptions options)
            throws IOException {
        String sha256 = ChecksumGenerator.sha256Hex(oldPackage);
        if (!metadata.getOldSHA256().equals(sha256)) {
            throw new IOException("The old package is not the one that the delta was made from: "
                    + oldPackage.getName() + " has the SHA-256 " + sha256);
        }
        try (OldPackage old = OldPackage.ofPackage(oldPackage, options.oldContent(), folder)) {
            return generate(old, folder, options);
        }
    }

    /**
     * Generates the new package from the files that were installed from the old
     * package, which is then not needed itself.
     *
     * @param nmfRoot The NMF root that the old package is installed in.
     * @param folder The folder where the new package is written.
     * @param options How the package is generated.
     * @return The new package.
     * @throws IOException If a file is not installed, if the folder has the new
     * package already (see {@link #checkFolder}), if the generated package is
     * not the one it should be, for example because an installed file has
     * changed, or on a problem with a file. No package is left behind then.
     */
    public File generateFromInstalledFiles(File nmfRoot, File folder, PackageGenerationOptions options)
            throws IOException {
        Path root = nmfRoot.getCanonicalFile().toPath();
        Metadata oldPackage = metadata.getOldPackage();
        try (OldPackage old = OldPackage.ofInstalledFiles(
                path -> HelperNMFPackage.resolveInsideArea(root, oldPackage, path).toFile(),
                options.oldContent(), folder)) {
            return generate(old, folder, options);
        }
    }

    private File generate(OldPackage old, File folder, PackageGenerationOptions options) throws IOException {
        checkFolder(folder);
        File generated = getNewPackageFile(folder);
        File unfinished = new File(folder, generated.getName() + UNFINISHED_SUFFIX);
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (FileOutputStream out = new FileOutputStream(unfinished);
                    DigestOutputStream checked = new DigestOutputStream(new BufferedOutputStream(out, 65536), digest)) {
                PackageGenerator.generate(this::openStream, old, checked, metadata.getNewSize(), options);
                checked.flush();
                out.getFD().sync(); // The package must survive a loss of power once it has its name
            }
            String sha256 = HexFormat.of().formatHex(digest.digest());
            if (!metadata.getNewSHA256().equals(sha256)) {
                throw new IOException("The generated package is not the one it should be: its SHA-256 is "
                        + sha256 + " instead of " + metadata.getNewSHA256());
            }
            refuseToReplace(generated); // It may have been uploaded in the meantime
            Files.move(unfinished.toPath(), generated.toPath(),
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            return generated;
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("Every Java platform has SHA-256", ex);
        } finally {
            Files.deleteIfExists(unfinished.toPath());
        }
    }

    /** Opens one of the streams of the delta. A stream without any data is not in the package. */
    private InputStream openStream(String name) throws IOException {
        ZipEntry entry = delta.getZipFileEntry(NMFPackageBuilder.DIR_DELTA + "/" + name);
        return (entry == null) ? InputStream.nullInputStream() : delta.open(entry);
    }

    /**
     * Creates the delta between two packages, on ground. It ends with a
     * verification step: the new package is generated from the old package and
     * the delta, and has to be identical to the new package.
     *
     * @param oldPackage The package that is on board.
     * @param newPackage The package to be generated on board.
     * @param folder The folder where the delta is written.
     * @param options How the delta is generated.
     * @param timestamp The time that the delta is stamped with, or null for the
     * time it is created.
     * @return The delta package.
     * @throws IOException If one of the files is not a package, if they are not
     * two versions of the same one, if the verification fails, or on a problem
     * with a file. No delta is left behind then.
     */
    public static File create(File oldPackage, File newPackage, File folder, DeltaOptions options,
            Instant timestamp) throws IOException {
        Metadata oldMetadata = readMetadata(oldPackage);
        Metadata newMetadata = readMetadata(newPackage);
        if (!oldMetadata.getPackageName().equals(newMetadata.getPackageName())
                || !String.valueOf(oldMetadata.getPackageType()).equals(newMetadata.getPackageType())) {
            throw new InvalidPackageException("A delta is made from two versions of the same package, but these are "
                    + oldMetadata.getPackageName() + " (" + oldMetadata.getPackageType() + ") and "
                    + newMetadata.getPackageName() + " (" + newMetadata.getPackageType() + ")");
        }
        MetadataDelta metadata = new MetadataDelta(PackageGenerator.FORMAT_VERSION,
                oldMetadata, ChecksumGenerator.sha256Hex(oldPackage),
                newMetadata, ChecksumGenerator.sha256Hex(newPackage), newPackage.length());
        metadata.checkDeltaValues();

        Files.createDirectories(folder.toPath());
        Path work = Files.createTempDirectory(folder.toPath(), "delta");
        try {
            File streams = Files.createDirectory(work.resolve("streams")).toFile();
            DeltaSummary summary = DeltaGenerator.generate(oldPackage, newPackage, streams, options);
            NMFPackageBuilder builder = new NMFPackageBuilder(metadata);
            builder.setTimestamp(timestamp);
            File[] files = streams.listFiles();
            Arrays.sort(files, Comparator.comparing(File::getName));
            for (File stream : files) {
                if (stream.length() > 0) {
                    builder.addFileOrDirectory(stream);
                }
            }
            File created = builder.createPackage(work.toFile());
            verify(created, oldPackage, newPackage, Files.createDirectory(work.resolve("verification")).toFile());

            Path target = folder.toPath().resolve(created.getName());
            Files.move(created.toPath(), target, StandardCopyOption.REPLACE_EXISTING);
            LOGGER.log(Level.INFO, "The delta {0} has {1} bytes, and generates a package of {2} bytes: {3}",
                    new Object[]{target.getFileName(), String.valueOf(Files.size(target)),
                        String.valueOf(newPackage.length()), summary});
            return target.toFile();
        } finally {
            delete(work.toFile());
        }
    }

    private static void verify(File created, File oldPackage, File newPackage, File folder) throws IOException {
        try (NMFPackageDelta delta = new NMFPackageDelta(created)) {
            File generated = delta.generateFromPackage(oldPackage, folder, PackageGenerationOptions.DEFAULT);
            long difference = Files.mismatch(generated.toPath(), newPackage.toPath());
            if (difference != -1) {
                throw new IOException("The verification of the delta failed: the generated package differs from "
                        + newPackage.getName() + " at the byte " + difference);
            }
        }
    }

    private static Metadata readMetadata(File file) throws IOException {
        try (NMFPackage nmfPackage = new NMFPackage(file.getPath())) {
            return nmfPackage.getMetadata();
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

    @Override
    public void close() throws IOException {
        delta.close();
    }

    @Override
    public String toString() {
        return file.getName();
    }
}
