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

import esa.mo.nmf.accesscontrol.Permissions;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import java.util.regex.Pattern;

/**
 * The MetadataApp class holds the metadata of an App in a NMF Package.
 *
 * @author Cesar Coelho
 */
public class MetadataApp extends Metadata {

    /** Property key for the App's main class. */
    public static final String APP_MAINCLASS = "pack.app.mainclass";
    /** Property key for the App's main JAR. */
    public static final String APP_MAIN_JAR = "pack.app.mainjar";
    /** Property key for the App's maximum JVM heap size. */
    public static final String APP_MAX_HEAP = "pack.app.maxheap";
    /** Property key for the App's minimum JVM heap size. */
    public static final String APP_MIN_HEAP = "pack.app.minheap";
    /** Property key for the App's dependency JAR filenames, separated by {@code ;}. */
    public static final String APP_DEPENDENCIES = "pack.app.dependencies";
    /**
     * Property key for the SHA-256 of each dependency JAR, in the same order as
     * {@link #APP_DEPENDENCIES} and separated by {@code ;}. Absent from packages
     * built before NMF 6.1.
     */
    public static final String APP_DEPENDENCIES_SHA256 = "pack.app.dependencies-sha256";
    /**
     * Property key for the version of the NMF that the App was built against.
     * Absent from packages written before metadata version 5, where the version
     * the App was compiled for is simply not known.
     */
    public static final String APP_NMF_VERSION = "pack.app.nmf-version";
    /**
     * Property key for the permissions that the App declares, separated by
     * {@code ;}. Absent if the App declares none, and has only the baseline.
     */
    public static final String APP_PERMISSIONS = "pack.app.permissions";
    /**
     * Property key, in the receipt of an installed App, for the permissions it
     * was granted: those it declares that ground acknowledged at installation,
     * separated by {@code ;}. Never part of a package.
     */
    public static final String APP_GRANTED_PERMISSIONS = "pack.app.granted-permissions";

    /** A JVM heap size: a number with an optional k, m, g or t suffix. */
    private static final Pattern VALID_HEAP_SIZE = Pattern.compile("[0-9]{1,10}[kKmMgGtT]?");

    /**
     * A jar file name: letters, digits, '.', '_', '+' and '-', starting with a
     * letter or a digit (which also excludes "." and "..").
     */
    private static final Pattern VALID_JAR_NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._+-]{0,254}");

    /**
     * Constructor for the MetadataApp class.
     *
     * @param packageName The name of the package.
     * @param version The version of the package.
     * @param mainclass The mainclass of the package.
     * @param mainJar The main jar of the package.
     * @param maxHeap The Maximum Heap of the package.
     * @param minHeap The Minimum Heap of the package.
     * @param dependencies The jar filenames dependencies of the App.
     * @param nmfVersion The version of the NMF that the App was built against.
     */
    public MetadataApp(final String packageName, final String version,
            final String mainclass, final String mainJar, final String maxHeap,
            final String minHeap, final ArrayList<String> dependencies,
            final String nmfVersion) {
        super(new Properties());
        properties.put(Metadata.PACKAGE_TYPE, Metadata.TYPE_APP);
        properties.put(Metadata.PACKAGE_NAME, packageName);
        properties.put(Metadata.PACKAGE_VERSION, version);
        properties.put(MetadataApp.APP_MAINCLASS, mainclass);
        properties.put(MetadataApp.APP_MAIN_JAR, mainJar);
        properties.put(MetadataApp.APP_MAX_HEAP, maxHeap == null ? "128m" : maxHeap);
        properties.put(MetadataApp.APP_MIN_HEAP, minHeap == null ? "32m" : minHeap);

        if (nmfVersion != null) {
            properties.put(MetadataApp.APP_NMF_VERSION, nmfVersion);
        }

        if (dependencies != null && !dependencies.isEmpty()) {
            StringBuilder str = new StringBuilder();
            for (String dep : dependencies) {
                str.append(dep).append(";");
            }
            properties.put(APP_DEPENDENCIES, removeLastChar(str.toString()));
        }
    }

    /**
     * Constructor for the MetadataApp class.
     *
     * @param props The initial properties for the package.
     */
    MetadataApp(Properties props) {
        super(props);
    }

    /**
     * Returns the App's main class.
     *
     * @return the fully-qualified main class name
     */
    public String getAppMainclass() {
        return properties.getProperty(APP_MAINCLASS);
    }

    /**
     * Returns the App's main JAR filename.
     *
     * @return the main JAR filename
     */
    public String getAppMainJar() {
        return properties.getProperty(APP_MAIN_JAR);
    }

    /**
     * Returns the App's maximum JVM heap size.
     *
     * @return the maximum heap size (for example {@code 128m})
     */
    public String getAppMaxHeap() {
        return properties.getProperty(APP_MAX_HEAP);
    }

    /**
     * Returns the App's minimum JVM heap size.
     *
     * @return the minimum heap size (for example {@code 32m})
     */
    public String getAppMinHeap() {
        return properties.getProperty(APP_MIN_HEAP);
    }

    /**
     * Returns the version of the NMF that the App was built against.
     *
     * @return the NMF version, or {@code null} if the package was written
     * before metadata version 5 and therefore does not record it
     */
    public String getAppNMFVersion() {
        return properties.getProperty(APP_NMF_VERSION);
    }

    /**
     * Returns why the App cannot run on the NMF of the given major version, or
     * NULL if it can. An App runs only on the major version of the NMF that it
     * was built against, as a new major version changes the interfaces that
     * the App uses. An App whose package records no NMF version cannot be
     * checked, so it cannot run either.
     *
     * @param nmfMajorVersion The major version of the NMF that runs.
     * @return The reason, or NULL if the App can run on that NMF.
     */
    public String whyNotRunnableOn(int nmfMajorVersion) {
        String appVersion = getAppNMFVersion();
        if (appVersion == null || appVersion.trim().isEmpty()) {
            return "The App " + getPackageName() + " records no NMF version, as packages written before "
                    + "NMF 5.0 do, so it is not known to run on NMF " + nmfMajorVersion;
        }
        int appMajor;
        try {
            appMajor = Integer.parseInt(appVersion.trim().split("\\.")[0]);
        } catch (NumberFormatException ex) {
            return "The App " + getPackageName() + " records an NMF version that is not valid: " + appVersion;
        }
        if (appMajor != nmfMajorVersion) {
            return "The App " + getPackageName() + " was built against NMF " + appVersion
                    + ", which is not the major version of the NMF that runs: " + nmfMajorVersion;
        }
        return null;
    }

    /**
     * Returns the App's dependency JAR filenames.
     *
     * @return the list of dependency filenames, empty if the App has none
     */
    public ArrayList<String> getAppDependencies() {
        String d = properties.getProperty(APP_DEPENDENCIES);
        if (d == null) {
            return new ArrayList<>();
        }

        ArrayList<String> deps = new ArrayList<>();
        deps.addAll(Arrays.asList(d.split(";")));
        return deps;
    }

    /**
     * Returns the SHA-256 of each of the App's dependency JARs.
     *
     * @return the checksums in the same order as {@link #getAppDependencies()},
     * empty if the package does not list them
     */
    public List<String> getAppDependenciesSHA256() {
        String checksums = properties.getProperty(APP_DEPENDENCIES_SHA256);
        if (checksums == null || checksums.isEmpty()) {
            return new ArrayList<>();
        }
        return new ArrayList<>(Arrays.asList(checksums.split(";")));
    }

    /**
     * Sets the SHA-256 of each of the App's dependency JARs.
     *
     * @param checksums the checksums in the same order as
     * {@link #getAppDependencies()}; null or empty for none
     */
    public void setAppDependenciesSHA256(final List<String> checksums) {
        if (checksums == null || checksums.isEmpty()) {
            properties.remove(APP_DEPENDENCIES_SHA256);
        } else {
            properties.put(APP_DEPENDENCIES_SHA256, String.join(";", checksums));
        }
    }

    /**
     * Returns the App's dependency JARs as a classpath string of absolute paths, resolved
     * against the given shared-libraries folder.
     *
     * @param sharedLibsFolder the folder containing the shared dependency JARs
     * @return a {@code :}-separated classpath string, empty if the App has no dependencies
     */
    public String getAppDependenciesFullPaths(File sharedLibsFolder) {
        String d = properties.getProperty(APP_DEPENDENCIES);
        if (d == null) {
            return "";
        }

        StringBuilder out = new StringBuilder();
        String absolutePath = sharedLibsFolder.getAbsolutePath();
        String[] splits = d.split(";");
        for (String split : splits) {
            out.append(absolutePath).append(File.separator).append(split).append(":");
        }

        return removeLastChar(out.toString());
    }

    /**
     * Returns the permissions that the App declares.
     *
     * @return the permissions, empty if the App declares none
     */
    public List<String> getAppPermissions() {
        String p = properties.getProperty(APP_PERMISSIONS);
        if (p == null || p.isEmpty()) {
            return new ArrayList<>();
        }
        return new ArrayList<>(Arrays.asList(p.split(";")));
    }

    /**
     * Sets the permissions that the App declares.
     *
     * @param permissions the permissions; null or empty for none
     */
    public void setAppPermissions(final List<String> permissions) {
        if (permissions == null || permissions.isEmpty()) {
            properties.remove(APP_PERMISSIONS);
        } else {
            properties.put(APP_PERMISSIONS, String.join(";", permissions));
        }
    }

    /**
     * Returns the permissions that the App was granted at installation, as
     * recorded in its receipt.
     *
     * @return the granted permissions, empty if none
     */
    public List<String> getGrantedPermissions() {
        String p = properties.getProperty(APP_GRANTED_PERMISSIONS);
        if (p == null || p.isEmpty()) {
            return new ArrayList<>();
        }
        return new ArrayList<>(Arrays.asList(p.split(";")));
    }

    /**
     * Records the permissions that the App was granted at installation.
     *
     * @param permissions the granted permissions; null or empty for none
     */
    public void setGrantedPermissions(final List<String> permissions) {
        if (permissions == null || permissions.isEmpty()) {
            properties.remove(APP_GRANTED_PERMISSIONS);
        } else {
            properties.put(APP_GRANTED_PERMISSIONS, String.join(";", permissions));
        }
    }

    /**
     * Returns the permissions that the App declares and that are in the given
     * acknowledged ones: what it is granted.
     *
     * @param acknowledged the permissions that ground acknowledged; null for none
     * @return the granted permissions, in the order they are declared
     */
    public List<String> grantedFrom(final List<String> acknowledged) {
        List<String> granted = new ArrayList<>();
        for (String permission : getAppPermissions()) {
            if (acknowledged != null && acknowledged.contains(permission)) {
                granted.add(permission);
            }
        }
        return granted;
    }

    /**
     * Whether the App declares any dependency JARs.
     *
     * @return {@code true} if the App has at least one dependency
     */
    public boolean hasDependencies() {
        String dependencies = properties.getProperty(APP_DEPENDENCIES);
        return (dependencies != null) && !dependencies.isEmpty();
    }

    /**
     * Checks the values of the App that go into its start script: the main
     * class, the main jar, the heap sizes and the dependencies. They come from
     * the package, so each one must have the form of its kind, and none can
     * hold a character that a shell or the Windows command line would act on.
     * If the package lists the SHA-256 of the dependencies, there must be one
     * for each.
     *
     * @throws IOException if a value is missing or does not have its form
     */
    public void checkLaunchValues() throws IOException {
        if (!isValidMainClass(getAppMainclass())) {
            throw invalid(APP_MAINCLASS, getAppMainclass(), "a Java class name, such as com.example.MyApp");
        }
        if (!isValidJarName(getAppMainJar())) {
            throw invalid(APP_MAIN_JAR, getAppMainJar(), "a jar file name");
        }
        if (!isValidHeapSize(getAppMaxHeap())) {
            throw invalid(APP_MAX_HEAP, getAppMaxHeap(), "a heap size, such as 128m");
        }
        if (!isValidHeapSize(getAppMinHeap())) {
            throw invalid(APP_MIN_HEAP, getAppMinHeap(), "a heap size, such as 32m");
        }
        if (hasDependencies()) {
            for (String dependency : getAppDependencies()) {
                if (!isValidJarName(dependency)) {
                    throw invalid(APP_DEPENDENCIES, dependency, "a list of jar file names, separated by ';'");
                }
            }
        }
        List<String> checksums = getAppDependenciesSHA256();
        if (!checksums.isEmpty() && (checksums.size() != getAppDependencies().size()
                || !checksums.stream().allMatch(Metadata::isValidSHA256))) {
            throw invalid(APP_DEPENDENCIES_SHA256, String.join(";", checksums),
                    "a list with the SHA-256 of each dependency, separated by ';'");
        }
        for (String permission : getAppPermissions()) {
            if (!Permissions.isValid(permission)) {
                throw invalid(APP_PERMISSIONS, permission,
                        "a list of permissions, such as Supervisor.Platform.Camera or App.<name>.*, separated by ';'");
            }
        }
    }

    private static InvalidPackageException invalid(String key, String value, String form) {
        return new InvalidPackageException("The value '" + value + "' of " + key + " is not valid. It must be " + form + ".");
    }

    /**
     * Returns whether the given name is a valid main class: a Java binary name,
     * that is, Java identifiers separated by dots.
     *
     * @param name the name to check
     * @return {@code true} if the name is a valid main class
     */
    public static boolean isValidMainClass(final String name) {
        if (name == null || name.isEmpty() || name.length() > 255) {
            return false;
        }
        for (String identifier : name.split("\\.", -1)) {
            if (identifier.isEmpty() || !Character.isJavaIdentifierStart(identifier.charAt(0))) {
                return false;
            }
            for (int i = 0; i < identifier.length(); i++) {
                char c = identifier.charAt(i);
                // isJavaIdentifierPart also accepts control characters, which are ignorable
                if (!Character.isJavaIdentifierPart(c) || Character.isIdentifierIgnorable(c)) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Returns whether the given value is a valid JVM heap size.
     *
     * @param size the value to check
     * @return {@code true} if the value is a number with an optional k, m, g or t suffix
     */
    public static boolean isValidHeapSize(final String size) {
        return size != null && VALID_HEAP_SIZE.matcher(size).matches();
    }

    /**
     * Returns whether the given name is a valid jar file name.
     *
     * @param name the name to check
     * @return {@code true} if the name is one plain file name
     */
    public static boolean isValidJarName(final String name) {
        return name != null && VALID_JAR_NAME.matcher(name).matches();
    }

    private String removeLastChar(String input) {
        return input.substring(0, input.length() - 1); // Removes last: ";"
    }

}
