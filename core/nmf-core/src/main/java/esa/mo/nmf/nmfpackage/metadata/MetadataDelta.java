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
package esa.mo.nmf.nmfpackage.metadata;

import java.util.Properties;
import java.util.regex.Pattern;

/**
 * The MetadataDelta class holds the metadata of a delta package: which package
 * is generated from it, and from which old package.
 * <p>
 * The name of the delta is the name of the package that it generates, and its
 * version is {@code <old version>-to-<new version>}. The two versions are also
 * separate fields, since a version can contain a {@code -}.
 *
 * @author Cesar Coelho
 */
public class MetadataDelta extends Metadata {

    /** Property key for the version of the format of the delta. */
    public static final String DELTA_FORMAT = "pack.delta.format";
    /** Property key for the type of the package that is generated. */
    public static final String DELTA_PACKAGE_TYPE = "pack.delta.package-type";
    /** Property key for the version of the old package. */
    public static final String DELTA_OLD_VERSION = "pack.delta.old.version";
    /** Property key for the SHA-256 of the old package. */
    public static final String DELTA_OLD_SHA256 = "pack.delta.old.sha256";
    /** Property key for the version of the package that is generated. */
    public static final String DELTA_NEW_VERSION = "pack.delta.new.version";
    /** Property key for the SHA-256 of the package that is generated. */
    public static final String DELTA_NEW_SHA256 = "pack.delta.new.sha256";
    /** Property key for the size of the package that is generated, in bytes. */
    public static final String DELTA_NEW_SIZE = "pack.delta.new.size";

    /** A version becomes part of a file name, so it is limited to the characters of one. */
    private static final Pattern VALID_VERSION = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._+-]{0,127}");
    private static final Pattern VALID_SHA256 = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern VALID_NUMBER = Pattern.compile("[0-9]{1,18}");

    /**
     * Constructor for the MetadataDelta class.
     *
     * @param format The version of the format of the delta.
     * @param oldPackage The metadata of the old package.
     * @param oldSHA256 The SHA-256 of the old package.
     * @param newPackage The metadata of the package that is generated.
     * @param newSHA256 The SHA-256 of the package that is generated.
     * @param newSize The size of the package that is generated, in bytes.
     */
    public MetadataDelta(int format, Metadata oldPackage, String oldSHA256,
            Metadata newPackage, String newSHA256, long newSize) {
        super(new Properties());
        properties.put(Metadata.PACKAGE_TYPE, Metadata.TYPE_DELTA);
        properties.put(Metadata.PACKAGE_NAME, newPackage.getPackageName());
        properties.put(Metadata.PACKAGE_VERSION,
                oldPackage.getPackageVersion() + "-to-" + newPackage.getPackageVersion());
        properties.put(DELTA_FORMAT, String.valueOf(format));
        properties.put(DELTA_PACKAGE_TYPE, newPackage.getPackageType());
        properties.put(DELTA_OLD_VERSION, oldPackage.getPackageVersion());
        properties.put(DELTA_OLD_SHA256, oldSHA256);
        properties.put(DELTA_NEW_VERSION, newPackage.getPackageVersion());
        properties.put(DELTA_NEW_SHA256, newSHA256);
        properties.put(DELTA_NEW_SIZE, String.valueOf(newSize));
    }

    /**
     * Constructor for the MetadataDelta class, from properties already read.
     *
     * @param properties The properties of the package.
     */
    public MetadataDelta(Properties properties) {
        super(properties);
    }

    /**
     * Checks that every field is there and is well-formed. The versions become
     * part of file names, so this is done before any of them is used.
     *
     * @throws InvalidPackageException if a field is missing or not valid
     */
    public void checkDeltaValues() throws InvalidPackageException {
        check(DELTA_FORMAT, VALID_NUMBER);
        check(DELTA_PACKAGE_TYPE, VALID_VERSION);
        check(DELTA_OLD_VERSION, VALID_VERSION);
        check(DELTA_OLD_SHA256, VALID_SHA256);
        check(DELTA_NEW_VERSION, VALID_VERSION);
        check(DELTA_NEW_SHA256, VALID_SHA256);
        check(DELTA_NEW_SIZE, VALID_NUMBER);
    }

    private void check(String key, Pattern valid) throws InvalidPackageException {
        String value = properties.getProperty(key);
        if (value == null || !valid.matcher(value).matches()) {
            throw new InvalidPackageException("The delta has a value that is missing or not valid: "
                    + key + " = " + value);
        }
    }

    /**
     * Returns the version of the format of the delta.
     *
     * @return the version of the format
     */
    public long getFormat() {
        return Long.parseLong(properties.getProperty(DELTA_FORMAT));
    }

    /**
     * Returns the metadata of the old package, as far as it is known: its type,
     * its name and its version.
     *
     * @return the metadata of the old package
     */
    public Metadata getOldPackage() {
        Properties old = new Properties();
        old.put(Metadata.PACKAGE_TYPE, properties.getProperty(DELTA_PACKAGE_TYPE));
        old.put(Metadata.PACKAGE_NAME, getPackageName());
        old.put(Metadata.PACKAGE_VERSION, getOldVersion());
        return new Metadata(old);
    }

    /**
     * Returns the version of the old package.
     *
     * @return the version of the old package
     */
    public String getOldVersion() {
        return properties.getProperty(DELTA_OLD_VERSION);
    }

    /**
     * Returns the SHA-256 of the old package.
     *
     * @return the SHA-256, in lowercase hexadecimal digits
     */
    public String getOldSHA256() {
        return properties.getProperty(DELTA_OLD_SHA256);
    }

    /**
     * Returns the version of the package that is generated.
     *
     * @return the version of the new package
     */
    public String getNewVersion() {
        return properties.getProperty(DELTA_NEW_VERSION);
    }

    /**
     * Returns the SHA-256 of the package that is generated.
     *
     * @return the SHA-256, in lowercase hexadecimal digits
     */
    public String getNewSHA256() {
        return properties.getProperty(DELTA_NEW_SHA256);
    }

    /**
     * Returns the size of the package that is generated.
     *
     * @return the size, in bytes
     */
    public long getNewSize() {
        return Long.parseLong(properties.getProperty(DELTA_NEW_SIZE));
    }
}
