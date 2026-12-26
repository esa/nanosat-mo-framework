/* ----------------------------------------------------------------------------
 * Copyright (C) 2022      European Space Agency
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
import esa.mo.nmf.environment.Deployment;
import esa.mo.nmf.nmfpackage.metadata.Metadata;
import esa.mo.nmf.nmfpackage.utils.ChecksumGenerator;
import esa.mo.nmf.nmfpackage.utils.HelperNMFPackage;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * The NMF Package Builder class.
 *
 * @author Cesar Coelho
 */
public class NMFPackageBuilder {

    private static final int BUFFER = 2048;

    /** Suffix of a JAR file, which is stored in a package without compressing it again. */
    private static final String JAR_SUFFIX = ".jar";
    private final ArrayList<String> inputFiles = new ArrayList<>();
    private final ArrayList<String> locations = new ArrayList<>();
    private final Metadata metadata;
    private final String rootPath;

    /**
     * The Constructor for the PackageBuilder class.
     *
     * @param metadata The metadata of the package.
     */
    public NMFPackageBuilder(Metadata metadata) {
        this.metadata = metadata;
        String path = "";

        if (metadata.isApp()) {
            path = Deployment.DIR_APPS + File.separator + metadata.getPackageName();
        }
        if (metadata.isJava()) {
            path = Deployment.DIR_JAVA;
        }
        if (metadata.isDependency()) {
            path = Deployment.DIR_JARS_SHARED;
        }
        if (metadata.isNMF()) {
            // A core baseline lives in its own versioned directory, so both
            // the previous and the new version can coexist for fallback.
            path = Deployment.DIR_JARS_NMF + File.separator + metadata.getPackageVersion();
        }
        if (metadata.isMission()) {
            // A mission baseline is versioned the same way and for the same
            // reason. It is versioned apart from the framework: the bootloader
            // reads a version for each and builds the classpath from both, so
            // one can move without the other.
            path = Deployment.DIR_JARS_MISSION + File.separator + metadata.getPackageVersion();
        }

        this.rootPath = path + File.separator;
    }

    /**
     * Adds a File or Directory to the builder.
     *
     * @param path The path to the file or directory.
     * @param nest The nest of the file or directory.
     */
    public void addFileOrDirectory(String path, String nest) {
        File f = new File(path);

        if (f.isDirectory()) {
            nest += f.getName() + File.separator;

            for (File n : f.listFiles()) {
                addFileOrDirectory(n.getAbsolutePath(), nest);
            }
        } else {
            inputFiles.add(f.getAbsolutePath());
            locations.add(rootPath + nest + f.getName());
        }
    }

    /**
     * Adds a file or directory (recursively) to the package, at the root of the package layout.
     *
     * @param file the file or directory to add
     */
    public void addFileOrDirectory(File file) {
        addFileOrDirectory(file.getAbsolutePath(), "");
    }

    /**
     * Creates an NMF Package with the selected metadata in the selected
     * destination folder.
     *
     * @param destinationFolder The destination folder where to store the NMF
     * Package.
     * @return The created NMF Package File.
     */
    public File createPackage(File destinationFolder) {
        String path = destinationFolder.getAbsolutePath();
        return create(metadata, inputFiles, locations, path);
    }

    /**
     * Adds the CRC-32 of a file of a baseline package, next to its SHA-256.
     * A 5.1 Supervisor checks the files of a package by their CRC-32 only, so
     * this lets it install a 6.0 NMF and mission baseline, which is how a
     * spacecraft running 5.1 is upgraded in flight. 6.0 checks the files by
     * their SHA-256 and ignores the CRC-32.
     *
     * @deprecated Only for the upgrade from 5.1; to be removed in 6.1, together
     * with the CRC-32 in the packages it builds.
     * @param metadata The metadata of the package.
     * @param index The index of the file in the metadata.
     * @param file The path of the file.
     * @throws IOException if the file cannot be read.
     */
    @Deprecated(since = "6.0", forRemoval = true)
    private static void addCRCFor51(Metadata metadata, String index, String file) throws IOException {
        long crc = HelperNMFPackage.calculateCRCFromFile(file);
        metadata.addProperty(Metadata.FILE_CRC + index, String.valueOf(crc));
    }

    private static File create(Metadata metadata, ArrayList<String> filesInput,
            ArrayList<String> newLocationsInput, String destinationFolder) {
        final ArrayList<String> files = new ArrayList<>(filesInput);
        final ArrayList<String> newLocations = new ArrayList<>(newLocationsInput);
        int size = newLocations.size();

        for (int i = 0; i < size; i++) {
            try {
                String path = newLocations.get(i);
                String sha256 = ChecksumGenerator.sha256Hex(new File(files.get(i)));
                String index = "." + i;
                metadata.addProperty(Metadata.FILE_PATH + index, path);
                metadata.addProperty(Metadata.FILE_SHA256 + index, sha256);
                if (metadata.isBaselineComponent()) {
                    addCRCFor51(metadata, index, files.get(i));
                }
            } catch (IOException ex) {
                Logger.getLogger(NMFPackageBuilder.class.getName()).log(Level.SEVERE,
                        "There was a problem during the SHA-256 calculation.", ex);
            }
        }

        metadata.addProperty(Metadata.FILE_COUNT, String.valueOf(size));

        // Generate metadata.properties
        Logger.getLogger(NMFPackageBuilder.class.getName()).log(
                Level.INFO, "Generating metadata file...");

        String tempDir = (destinationFolder != null) ? destinationFolder : System.getProperty("java.io.tmpdir");
        File metadataFile = new File(tempDir, Metadata.FILENAME);

        try {
            metadata.store(metadataFile); // Store the metadata file
        } catch (IOException ex) {
            Logger.getLogger(NMFPackageBuilder.class.getName()).log(
                    Level.SEVERE, "The file could not be stored!", ex);
        }

        // Add the metadata file to the list of Files to be zipped
        files.add(metadataFile.getPath());
        newLocations.add(Metadata.FILENAME);
        // -------------------------------------------------------------------

        // -------------------------------------------------------------------
        // Compress:
        Logger.getLogger(NMFPackageBuilder.class.getName()).log(
                Level.INFO, "Creating compressed NMF Package...");

        String name = metadata.getPackageName() + "-"
                + metadata.getPackageVersion() + "." + Const.NMF_PACKAGE_SUFFIX;
        String destinationPath = (destinationFolder == null) ? name
                : destinationFolder + File.separator + name;
        zipFiles(destinationPath, files, newLocations);

        // Delete temporary files:
        metadataFile.delete();

        return new File(destinationPath);
    }

    private static void zipFiles(String outputPath, ArrayList<String> from,
            ArrayList<String> newLocations) {
        try (ZipOutputStream out = new ZipOutputStream(
                new BufferedOutputStream(new FileOutputStream(outputPath)))) {
            byte[] data = new byte[BUFFER];

            for (int i = 0; i < from.size(); i++) {
                String file = from.get(i);
                String newPath = newLocations.get(i);
                System.out.println("    (" + i + ") Selecting file: " + file
                        + "\n    (" + i + ") To NMF Package path: " + newPath);
                try (BufferedInputStream origin = new BufferedInputStream(
                        new FileInputStream(file), BUFFER)) {
                    ZipEntry entry = new ZipEntry(newPath);
                    if (newPath.endsWith(JAR_SUFFIX)) {
                        storeUncompressed(entry, new File(file));
                    }
                    out.putNextEntry(entry);

                    int count;
                    while ((count = origin.read(data, 0, BUFFER)) != -1) {
                        out.write(data, 0, count);
                    }
                }
            }
        } catch (IOException ex) {
            Logger.getLogger(NMFPackageBuilder.class.getName()).log(
                    Level.SEVERE, "The Files could not be zipped!", ex);
        }
    }

    /**
     * Makes a JAR file entry stored as it is rather than compressed again. A
     * JAR is already compressed, so compressing it again gains little, and a
     * stored JAR lets a package be regenerated from an older package and a
     * delta by copying bytes only, without compressing anything.
     *
     * @param entry the entry of the JAR file in the package
     * @param jar the JAR file
     * @throws IOException if the JAR file cannot be read
     */
    private static void storeUncompressed(ZipEntry entry, File jar) throws IOException {
        CRC32 crc = new CRC32();
        try (BufferedInputStream in = new BufferedInputStream(new FileInputStream(jar), BUFFER)) {
            byte[] data = new byte[BUFFER];
            int count;
            while ((count = in.read(data, 0, BUFFER)) != -1) {
                crc.update(data, 0, count);
            }
        }
        entry.setMethod(ZipEntry.STORED);
        entry.setSize(jar.length());
        entry.setCompressedSize(jar.length());
        entry.setCrc(crc.getValue());
    }
}
