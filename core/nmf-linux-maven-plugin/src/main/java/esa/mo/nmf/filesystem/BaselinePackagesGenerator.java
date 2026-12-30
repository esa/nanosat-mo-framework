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

import esa.mo.helpertools.misc.Const;
import esa.mo.nmf.environment.Deployment;
import esa.mo.nmf.environment.DeploymentTooling;
import esa.mo.nmf.nmfpackage.NMFPackage;
import esa.mo.nmf.nmfpackage.NMFPackageBuilder;
import esa.mo.nmf.nmfpackage.NMFPackageFile;
import esa.mo.nmf.nmfpackage.NMFPackageManager;
import esa.mo.nmf.nmfpackage.metadata.Metadata;
import esa.mo.nmf.nmfpackage.utils.ChecksumGenerator;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Puts the factory version of the software baseline in the filesystem, as NMF
 * Packages: one with the JARs of the NMF, and one with the JARs of the mission.
 * They are kept in the packages folder and are installed from there, so that
 * the baseline is known on board like any other package. The next version of
 * them can then also be generated on board from a delta.
 *
 * @author Cesar Coelho
 */
public class BaselinePackagesGenerator {

    private static final Logger LOGGER = Logger.getLogger(BaselinePackagesGenerator.class.getName());

    private final File nmfRootDir;

    /**
     * The Constructor.
     *
     * @param nmfRootDir The NMF root directory of the generated filesystem.
     */
    public BaselinePackagesGenerator(File nmfRootDir) {
        this.nmfRootDir = nmfRootDir;
    }

    /**
     * Creates a package from JARs.
     *
     * @param metadata The metadata of the package.
     * @param jars The JARs, by file name.
     * @param timestamp The time that the package is stamped with, or
     * {@code null} for the time it is created.
     * @param folder The folder where the package is written.
     * @return The package.
     */
    public static File createPackage(Metadata metadata, SortedMap<String, File> jars, Instant timestamp, File folder) {
        NMFPackageBuilder builder = new NMFPackageBuilder(metadata);
        builder.setTimestamp(timestamp);
        // In name order, so that every build gives the same package
        for (File jar : jars.values()) {
            builder.addFileOrDirectory(jar);
        }
        return builder.createPackage(folder);
    }

    /**
     * Compares JARs with the ones of a package.
     *
     * @param packageFile The package.
     * @param jars The JARs, by file name.
     * @return The names of the JARs that are only on one of the two sides, or
     * that have another content. Empty if the package has exactly these JARs.
     * @throws IOException if the package or a JAR cannot be read.
     */
    public static SortedSet<String> compareJars(File packageFile, SortedMap<String, File> jars) throws IOException {
        SortedSet<String> different = new TreeSet<>(jars.keySet());
        for (NMFPackageFile file : readMetadata(packageFile).getFiles()) {
            String name = new File(file.getPath()).getName();
            File jar = jars.get(name);
            if (jar != null && ChecksumGenerator.sha256Hex(jar).equals(file.getSHA256())) {
                different.remove(name);
            } else {
                different.add(name);
            }
        }
        return different;
    }

    /**
     * Adds a package of the software baseline to the filesystem: it is copied to
     * the packages folder, and installed from there. It replaces what an earlier
     * build of the same version left in the filesystem.
     *
     * @param packageFile The package, of the type nmf or mission.
     * @throws IOException if the package cannot be copied or installed.
     */
    public void add(File packageFile) throws IOException {
        Metadata metadata = readMetadata(packageFile);
        File packagesDir = new File(nmfRootDir, Deployment.DIR_PACKAGES);
        Files.createDirectories(packagesDir.toPath());

        DeploymentTooling.initialize(nmfRootDir);
        try {
            NMFPackageManager manager = new NMFPackageManager(null);
            removeEarlierBuild(manager, packagesDir, metadata);
            File inFilesystem = new File(packagesDir, metadata.getPackageName() + "-"
                    + metadata.getPackageVersion() + "." + Const.NMF_PACKAGE_SUFFIX);
            Files.copy(packageFile.toPath(), inFilesystem.toPath(), StandardCopyOption.REPLACE_EXISTING);
            manager.install(inFilesystem.getPath(), nmfRootDir);
        } finally {
            DeploymentTooling.reset();
        }
    }

    /**
     * Removes the package that an earlier build of the same version left, as the
     * filesystem is not always built with a clean. It may have another name, or
     * JARs that are not used any more.
     */
    private static void removeEarlierBuild(NMFPackageManager manager, File packagesDir, Metadata metadata)
            throws IOException {
        // A version that a baseline uses can be neither replaced nor uninstalled.
        // The files of the baselines are generated again after the packages, with
        // the other bootloader files.
        for (String role : new String[]{Deployment.ROLE_FACTORY, Deployment.ROLE_PRIMARY, Deployment.ROLE_SECONDARY}) {
            Files.deleteIfExists(Deployment.getBaselineFile(role).toPath());
        }

        for (File file : packagesDir.listFiles((dir, name) -> name.endsWith("." + Const.NMF_PACKAGE_SUFFIX))) {
            Metadata earlier;
            try {
                earlier = readMetadata(file);
            } catch (IOException ex) {
                LOGGER.log(Level.FINE, "Not a complete package: " + file, ex);
                continue;
            }
            if (metadata.getPackageType().equals(earlier.getPackageType())
                    && metadata.getPackageVersion().equals(earlier.getPackageVersion())) {
                manager.uninstall(earlier, false);
                Files.delete(file.toPath());
            }
        }
    }

    private static Metadata readMetadata(File packageFile) throws IOException {
        try (NMFPackage nmfPackage = new NMFPackage(packageFile.getPath())) {
            return nmfPackage.getMetadata();
        }
    }
}
