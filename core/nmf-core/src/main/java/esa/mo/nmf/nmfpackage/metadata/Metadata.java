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
package esa.mo.nmf.nmfpackage.metadata;

import esa.mo.helpertools.misc.Const;
import esa.mo.nmf.nmfpackage.NMFPackageFile;
import esa.mo.nmf.nmfpackage.NMFPackageManager;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.ByteArrayOutputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.ccsds.moims.mo.mal.structures.Time;

/**
 * The Metadata class holds the metadata of a NMF Package.
 *
 * @author Cesar Coelho
 */
public class Metadata {

    /** File name of the metadata receipt bundled inside every NMF Package. */
    public static final String FILENAME = "package-metadata.properties";

    /** Property key for the package creation timestamp. */
    public static final String PACKAGE_TIMESTAMP = "info.creation-timestamp";
    /** Property key for the metadata format version. */
    public static final String PACKAGE_METADATA_VERSION = "info.metadata-version";
    /**
     * The latest metadata format version written by this library. Version 5
     * added the version of the NMF that an App was built against, so that the
     * App can be told apart from the framework it was compiled for; packages
     * written before it carry no such field. Version 6 replaced the CRC-32 of
     * each file with its SHA-256.
     */
    public static final String METADATA_VERSION_LATEST = "6";

    /**
     * The first metadata format version that checks each file by its SHA-256.
     * A package written before it has only the CRC-32 of each file, which
     * catches accidental corruption but not a deliberate change.
     */
    public static final int METADATA_VERSION_SHA256 = 6;

    /** Property key for the package name. */
    public static final String PACKAGE_NAME = "info.name";
    /** Property key for the package version. */
    public static final String PACKAGE_VERSION = "info.version";

    // PACKAGE_TYPE: "app", "nmf-update", "mission-update", "dependency", "java"
    /** Property key for the package type; one of the {@code TYPE_*} values. */
    public static final String PACKAGE_TYPE = "info.type";
    /** Package type value for an App. */
    public static final String TYPE_APP = "app";
    /** Package type value for a shared dependency. */
    public static final String TYPE_DEPENDENCY = "dependency";
    /** Package type value for a Java runtime update. */
    public static final String TYPE_UPDATE_JAVA = "java";
    /** Package type value for a mission baseline update. */
    public static final String TYPE_UPDATE_MISSION = "mission";
    /** Package type value for an NMF baseline update. */
    public static final String TYPE_UPDATE_NMF = "nmf";
    /** Package type value for a delta package. */
    public static final String TYPE_DELTA = "delta";

    /** Property key for the number of files listed in the package. */
    public static final String FILE_COUNT = "zipped.file.count";
    /** Property key prefix for the path of each listed file. */
    public static final String FILE_PATH = "zipped.file.path";
    /**
     * Property key prefix for the CRC-32 checksum of each listed file, in a
     * package written before metadata version 6.
     */
    public static final String FILE_CRC = "zipped.file.crc";
    /** Property key prefix for the SHA-256 checksum of each listed file. */
    public static final String FILE_SHA256 = "zipped.file.sha256";

    /** A SHA-256 checksum: 64 lowercase hexadecimal digits. */
    private static final Pattern VALID_SHA256 = Pattern.compile("[0-9a-f]{64}");

    /** The backing properties holding all metadata entries. */
    protected final Properties properties;
    private ArrayList<NMFPackageFile> files;

    /**
     * Constructor of the Metadata class.
     *
     * @param properties The properties to be part of the metadata.
     */
    public Metadata(final Properties properties) {
        this.files = null;
        this.properties = this.newOrderedProperties();
        final Time time = new Time(System.currentTimeMillis());
        final String timestamp = time.toReadableString();
        this.properties.put(Metadata.PACKAGE_TIMESTAMP, timestamp);
        this.properties.put(PACKAGE_METADATA_VERSION, METADATA_VERSION_LATEST);
        this.properties.putAll(properties);

        /*
        if (files != null) {
            this.properties.put(FILE_COUNT, String.valueOf(files.size()));

            for (int i = 0; i < files.size(); i++) {
                NMFPackageFile file = files.get(i);
                String index = "." + i;
                String crc = String.valueOf(file.getCRC());
                this.properties.put(FILE_PATH + index, file.getPath());
                this.properties.put(FILE_CRC + index, crc);
            }
        }
        */
    }

    /**
     * Adds or overwrites a metadata property.
     *
     * @param key the property key
     * @param value the property value
     */
    public void addProperty(String key, String value) {
        properties.put(key, value);
    }

    /**
     * Returns the metadata format version of this package.
     *
     * @return the metadata version
     * @throws IllegalStateException if the metadata version is not a number,
     * which {@link #load(InputStream)} refuses
     */
    public int getMetadataVersion() {
        String version = properties.getProperty(PACKAGE_METADATA_VERSION);
        try {
            return Integer.parseInt(version);
        } catch (NumberFormatException ex) {
            throw new IllegalStateException("The metadata version is not a number: " + version, ex);
        }
    }

    /**
     * Returns the package name.
     *
     * @return the package name
     */
    public String getPackageName() {
        return properties.getProperty(PACKAGE_NAME);
    }

    /**
     * Returns the package version.
     *
     * @return the package version
     */
    public String getPackageVersion() {
        return properties.getProperty(PACKAGE_VERSION);
    }

    /**
     * Returns the package creation timestamp.
     *
     * @return the creation timestamp
     */
    public String getPackageTimestamp() {
        return properties.getProperty(PACKAGE_TIMESTAMP);
    }

    /**
     * Returns the package type; one of the {@code TYPE_*} values.
     *
     * @return the package type
     */
    public String getPackageType() {
        return properties.getProperty(PACKAGE_TYPE);
    }

    /**
     * Returns this metadata as an {@link MetadataApp} if the package is an App.
     *
     * @return the app metadata, or {@code null} if this package is not an App
     */
    public MetadataApp castToApp() {
        if (!isApp()) {
            return null;
        }
        return new MetadataApp(this.properties);
    }

    /**
     * Returns this metadata as a {@link MetadataMission} if the package carries
     * a mission baseline.
     *
     * @return the mission metadata, or {@code null} if this package is not one
     */
    public MetadataMission castToMission() {
        if (!isMission()) {
            return null;
        }
        return new MetadataMission(this.properties);
    }

    /**
     * Returns this metadata as a {@link MetadataDelta} if the package is a delta.
     *
     * @return the delta metadata, or {@code null} if this package is not one
     */
    public MetadataDelta castToDelta() {
        if (!isDelta()) {
            return null;
        }
        return new MetadataDelta(this.properties);
    }

    /**
     * Returns the list of files declared in the package, parsing them from the properties on
     * first access.
     *
     * @return the list of package files
     * @throws IOException if the file count is not a number, a listed file has
     * no path, or its checksum is missing or malformed: a SHA-256 from
     * metadata version 6, a CRC-32 before it
     */
    public synchronized ArrayList<NMFPackageFile> getFiles() throws IOException {
        if (files != null) {
            return files;
        }

        String countValue = properties.getProperty(FILE_COUNT, "0");
        int count;
        try {
            count = Integer.parseInt(countValue);
        } catch (NumberFormatException ex) {
            throw new InvalidPackageException("The file count is not a number: " + countValue, ex);
        }

        ArrayList<NMFPackageFile> parsed = new ArrayList<>();
        boolean bySHA256 = this.getMetadataVersion() >= METADATA_VERSION_SHA256;

        for (int i = 0; i < count; i++) {
            String index = "." + i;
            String path = properties.getProperty(FILE_PATH + index);
            if (path == null) {
                throw new InvalidPackageException("The file " + i + " has no path");
            }

            if (bySHA256) {
                String sha256 = properties.getProperty(FILE_SHA256 + index);
                if (!isValidSHA256(sha256)) {
                    throw new InvalidPackageException("The SHA-256 of the file " + path
                            + " is missing or is not 64 lowercase hexadecimal digits: " + sha256);
                }
                parsed.add(new NMFPackageFile(path, sha256));
                continue;
            }

            String crcValue = properties.getProperty(FILE_CRC + index);
            long crc;
            try {
                crc = Long.parseLong(crcValue);
            } catch (NumberFormatException ex) {
                throw new InvalidPackageException("The CRC of the file " + path + " is not a number: " + crcValue, ex);
            }
            parsed.add(new NMFPackageFile(path, crc));
        }

        files = parsed;
        return files;
    }

    /**
     * Writes the metadata to the given output stream.
     * <p>
     * The same metadata is always written as the same bytes, so that a package
     * built twice from the same files is the same file. {@link Properties}
     * writes the time of writing as a comment, in the local time zone, and ends
     * its lines as the platform does. The comment is left out, since the
     * creation timestamp gives the time, and every line ends with a line feed.
     *
     * @param outStream the stream to write to
     * @throws IOException if writing fails
     */
    public void store(OutputStream outStream) throws IOException {
        ByteArrayOutputStream written = new ByteArrayOutputStream();
        properties.store(written, "NMF Package Metadata");
        // Properties writes in ISO 8859-1, and escapes any other character
        String[] lines = written.toString(StandardCharsets.ISO_8859_1).split("\r?\n");
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            // The second line is the comment with the time of writing
            if (i != 1) {
                text.append(lines[i]).append('\n');
            }
        }
        outStream.write(text.toString().getBytes(StandardCharsets.ISO_8859_1));
    }

    /**
     * Writes the metadata to the given file, creating parent directories as needed.
     *
     * @param file the file to write to
     * @throws FileNotFoundException if the file cannot be created
     * @throws IOException if writing fails
     */
    public void store(File file) throws FileNotFoundException, IOException {
        String parent = file.getParent();

        if (parent != null) {
            new File(parent).mkdirs();
        }

        try ( FileOutputStream sigfos = new FileOutputStream(file)) {
            this.store(sigfos);
        }
    }

    /**
     * Parses a ZipFile, finds the receipt file and generates the respective
     * Metadata.
     *
     * @param zipFile The zip file with the receipt file.
     * @return The metadata of the NMF Package.
     * @throws IOException If the file cannot be parsed.
     */
    public static Metadata parseZipFile(final ZipFile zipFile) throws IOException {
        ZipEntry receipt = zipFile.getEntry(FILENAME);

        if (receipt == null) {
            throw new InvalidPackageException("The " + FILENAME + " file does not exist!");
        }

        // Try to open the the receipt file inside the Zip file
        // and parse it into a Metadata object
        Metadata metadata;
        try ( InputStream stream = zipFile.getInputStream(receipt)) {
            metadata = Metadata.load(stream);
        }

        // Every package read from disk is checked here, before its name is used
        // for a directory, a user or a command (install, upgrade and uninstall).
        if (!isValidPackageName(metadata.getPackageName())) {
            throw new InvalidPackageException("The package name '" + metadata.getPackageName()
                    + "' is not valid. A package name may only contain letters, digits, "
                    + "'.', '_', '+' and '-', and must start with a letter or a digit.");
        }

        // The values of an App go into its start script, so they are checked too.
        if (metadata.isApp()) {
            metadata.castToApp().checkLaunchValues();

            // An App is listed in the Directory under its name, where ground and
            // the other Apps look up the Supervisor by its own (NMF-2026-011)
            if (Const.NANOSAT_MO_SUPERVISOR_NAME.equals(metadata.getPackageName())) {
                throw new InvalidPackageException("An App cannot be named '" + Const.NANOSAT_MO_SUPERVISOR_NAME
                        + "': the name is the Supervisor's.");
            }
        }

        return metadata;
    }

    /**
     * The form a package name must have. The name becomes a directory name, part
     * of the App's Linux user name and part of the command that starts the App,
     * so it is limited to one plain file name: letters, digits, '.', '_', '+' and
     * '-', starting with a letter or a digit (which also excludes "." and "..").
     */
    private static final Pattern VALID_PACKAGE_NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._+-]{0,127}");

    /**
     * Returns whether the given name is a valid package name.
     *
     * @param name the name to check
     * @return {@code true} if the name can safely be used as a package name
     */
    public static boolean isValidPackageName(final String name) {
        return name != null && VALID_PACKAGE_NAME.matcher(name).matches();
    }

    /** Returns whether the given value is a SHA-256: 64 lowercase hexadecimal digits. */
    static boolean isValidSHA256(final String value) {
        return value != null && VALID_SHA256.matcher(value).matches();
    }

    /**
     * Loads metadata from the given input stream.
     *
     * @param inStream the stream to read from
     * @return the loaded metadata
     * @throws IOException if reading fails, or if the metadata version, the
     * file count or a CRC is not a number
     */
    public static Metadata load(InputStream inStream) throws IOException {
        Properties props = new Properties();
        props.load(inStream);
        Metadata metadata = new Metadata(props);

        // A package is not to be trusted: its numbers are checked once here,
        // so that a malformed package is refused before anything is installed
        String version = metadata.properties.getProperty(PACKAGE_METADATA_VERSION);
        try {
            Integer.parseInt(version);
        } catch (NumberFormatException ex) {
            throw new InvalidPackageException("The metadata version is not a number: " + version, ex);
        }
        metadata.getFiles();

        return metadata;
    }

    /**
     * Loads metadata from the given file.
     *
     * @param file the file to read from
     * @return the loaded metadata
     * @throws IOException if reading fails
     */
    public static Metadata load(File file) throws IOException {
        Metadata loadedMetadata;
        try ( InputStream stream = new FileInputStream(file)) {
            loadedMetadata = Metadata.load(stream);
        }
        return loadedMetadata;
    }

    @SuppressWarnings("serial")
    private Properties newOrderedProperties() {
        return new Properties() {
            @Override
            public synchronized Enumeration<Object> keys() {
                return Collections.enumeration(new TreeSet<>(super.keySet()));
            }

            @Override
            public synchronized Set<Map.Entry<Object, Object>> entrySet() {
                return Collections.synchronizedSet(
                        super.entrySet()
                                .stream()
                                .sorted(Comparator.comparing(e -> e.getKey().toString()))
                                .collect(Collectors.toCollection(LinkedHashSet::new)));
            }
        };
    }

    /**
     * Whether this package carries an App.
     *
     * @return {@code true} if the package is an App (or a pre-version-4 package)
     */
    public boolean isApp() {
        // Before version 4, all NMF Packages were used to carry Apps
        // Version 4 is more dynamic and allows NMF Packages to carry other
        // types of data, such as: NMF updates, NMF Mission updates, JREs, etc
        if (this.getMetadataVersion() < 4) {
            return true;
        }

        return TYPE_APP.equals(this.getPackageType());
    }

    /**
     * Whether this package carries a Java runtime update.
     *
     * @return {@code true} if the package type is {@code java}
     */
    public boolean isJava() {
        return TYPE_UPDATE_JAVA.equals(this.getPackageType());
    }

    /**
     * Whether this package carries an NMF baseline update.
     *
     * @return {@code true} if the package type is {@code nmf}
     */
    public boolean isNMF() {
        return TYPE_UPDATE_NMF.equals(this.getPackageType());
    }

    /**
     * Whether this package carries a mission baseline update.
     *
     * @return {@code true} if the package type is {@code mission}
     */
    public boolean isMission() {
        return TYPE_UPDATE_MISSION.equals(this.getPackageType());
    }

    /**
     * Whether this package carries a shared dependency.
     *
     * @return {@code true} if the package type is {@code dependency}
     */
    public boolean isDependency() {
        return TYPE_DEPENDENCY.equals(this.getPackageType());
    }

    /**
     * Whether this package is a delta, which another package is generated from.
     * A delta is never installed itself.
     *
     * @return {@code true} if the package type is {@code delta}
     */
    public boolean isDelta() {
        return TYPE_DELTA.equals(this.getPackageType());
    }

    /**
     * Whether this package delivers a component of an NMF Software Baseline
     * (framework JARs, mission JARs or a Java runtime), as opposed to an App or
     * a shared dependency. Such packages trigger the baseline checksum
     * regeneration in the Package Manager.
     *
     * @return {@code true} for {@code nmf}, {@code mission} and {@code java}
     * package types.
     */
    public boolean isBaselineComponent() {
        return isNMF() || isMission() || isJava();
    }

    /**
     * Compares this metadata with another by creation timestamp, name and version.
     *
     * @param other the metadata to compare against
     * @return {@code true} if the timestamp, name and version all match
     */
    public boolean sameAs(Metadata other) {
        // Starts with the timestamp because this is most of the times unique!
        if (!this.getPackageTimestamp().equals(other.getPackageTimestamp())) {
            Logger.getLogger(NMFPackageManager.class.getName()).log(
                    Level.FINE, "The creation timestamp does not match!");
            return false;
        }

        if (!this.getPackageName().equals(other.getPackageName())) {
            Logger.getLogger(NMFPackageManager.class.getName()).log(
                    Level.FINE, "The name does not match!");
            return false;
        }

        if (!this.getPackageVersion().equals(other.getPackageVersion())) {
            Logger.getLogger(NMFPackageManager.class.getName()).log(
                    Level.FINE, "The version does not match!");
            return false;
        }

        return true;
    }

    /**
     * Prints the metadata in a readable string.
     *
     * @return The metadata as a string.
     */
    public String print() {
        StringBuilder str = new StringBuilder();

        for (Map.Entry<Object, Object> entry : properties.entrySet()) {
            str.append("  >> ").append(entry.getKey()).append(" = ")
                    .append(entry.getValue()).append("\n");
        }

        return str.toString();
    }
}
