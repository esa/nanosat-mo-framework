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

import esa.mo.nmf.environment.Deployment;
import esa.mo.nmf.nmfpackage.metadata.Metadata;
import esa.mo.nmf.nmfpackage.metadata.MetadataApp;
import esa.mo.nmf.nmfpackage.metadata.MetadataDependency;
import esa.mo.nmf.nmfpackage.metadata.MetadataNMF;
import esa.mo.nmf.nmfpackage.utils.ChecksumGenerator;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * Holds what is installed together with an App.
 *
 * An App names the libraries that it needs. They are installed with it, from
 * the packages in the same folder, but ground approves only the package of the
 * App. These tests hold that nothing is installed with an App but the libraries
 * that it lists, that they replace nothing, and that an App with a library that
 * is refused changes nothing on board (NMF-2026-020).
 */
public class AppDependenciesTest {

    /** The entry of the package of an App with the SHA-256 of each library. */
    private static final String CHECKSUMS = "pack.app.dependencies-sha256";

    private static final String LIBRARY = "math-1.0.jar";
    private static final String LIBRARY_PACKAGE = "math-1.0.nmfpack";
    private static final String LIBRARY_PATH = Deployment.DIR_JARS_SHARED + "/" + LIBRARY;
    private static final String CONTENT = "the library";

    /** Why the package of a library is refused. */
    private static final String OTHER_LIBRARY = "is not the one that the App was built with";

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final NMFPackageManager manager = new NMFPackageManager(null);
    private File root;
    private File packages;
    private File previousRoot;

    @Before
    public void useATemporaryNMFRoot() throws Exception {
        root = tmp.newFolder(Deployment.DIR_NMF);
        packages = tmp.newFolder("packages");
        previousRoot = setNMFRoot(root);
    }

    @After
    public void restoreTheNMFRoot() throws Exception {
        setNMFRoot(previousRoot);
    }

    @Test
    public void theListedLibraryIsInstalledWithTheApp() throws Exception {
        writeLibrary(CONTENT);

        install(appNeedingTheLibrary("1.0"));

        Map<String, String> files = installedFiles();
        Assert.assertEquals("The library must be installed", CONTENT, files.get(LIBRARY_PATH));
        Assert.assertTrue("The App must be installed", files.containsKey("apps/probe/probe.jar"));
        Assert.assertTrue("The library has a receipt of its own, as any package",
                receiptOf("math").isFile());
    }

    @Test
    public void anotherAppIsNotInstalledAsALibrary() throws Exception {
        install(write("tool-1.0.nmfpack", app("tool", "1.0"), Map.of("apps/tool/tool.jar", "the tool")));
        MetadataApp other = app("tool", "9.9");
        other.setAppPermissions(List.of("Supervisor.SM.CommandExecutor"));
        write(LIBRARY_PACKAGE, other, Map.of("apps/tool/tool.jar", "other code"));

        assertInstallRefused(appNeedingTheLibrary("1.0"), OTHER_LIBRARY);
    }

    @Test
    public void aVersionOfTheNMFIsNotInstalledAsALibrary() throws Exception {
        install(write("nmf-6.1.nmfpack", new MetadataNMF("nmf", "6.1"), Map.of("jars-nmf/6.1/core.jar", "the NMF")));
        write(LIBRARY_PACKAGE, new MetadataNMF("nmf", "6.1"), Map.of("jars-nmf/6.1/core.jar", "other code"));

        assertInstallRefused(appNeedingTheLibrary("1.0"), OTHER_LIBRARY);
    }

    @Test
    public void aLibraryWithAnotherContentIsRefused() throws Exception {
        writeLibrary("other code");

        assertInstallRefused(appNeedingTheLibrary("1.0"), OTHER_LIBRARY);
    }

    @Test
    public void aLibraryWithFurtherFilesIsRefused() throws Exception {
        install(write("other-1.0.nmfpack", new MetadataDependency("other", "1.0"),
                Map.of(Deployment.DIR_JARS_SHARED + "/other-1.0.jar", "another library")));
        write(LIBRARY_PACKAGE, new MetadataDependency("math", "1.0"), Map.of(LIBRARY_PATH, CONTENT,
                Deployment.DIR_JARS_SHARED + "/other-1.0.jar", "other code"));

        assertInstallRefused(appNeedingTheLibrary("1.0"), OTHER_LIBRARY);
    }

    @Test
    public void aLibraryCannotTakeTheNameOfAnInstalledApp() throws Exception {
        install(write("tool-1.0.nmfpack", app("tool", "1.0"), Map.of("apps/tool/tool.jar", "the tool")));
        // Its receipt would replace the one of the App, which would then not be listed any more
        write(LIBRARY_PACKAGE, new MetadataDependency("tool", "9.9"), Map.of(LIBRARY_PATH, CONTENT));

        assertInstallRefused(appNeedingTheLibrary("1.0"), "has the name of an installed package");
    }

    @Test
    public void anInstalledLibraryIsNotReplaced() throws Exception {
        writeLibrary(CONTENT);
        install(appNeedingTheLibrary("1.0"));

        // Another App lists the same library, with another content, and brings it along
        write(LIBRARY_PACKAGE, new MetadataDependency("math", "1.0"), Map.of(LIBRARY_PATH, "other code"));
        MetadataApp other = app("other", "1.0", LIBRARY);
        other.addProperty(CHECKSUMS, sha256("other code"));

        assertInstallRefused(write("other-1.0.nmfpack", other, Map.of("apps/other/other.jar", "the App")),
                "It is not replaced");
    }

    @Test
    public void anInstalledSnapshotOfALibraryIsReplaced() throws Exception {
        String path = Deployment.DIR_JARS_SHARED + "/math-1.0-SNAPSHOT.jar";
        for (String content : List.of("first build", "second build")) {
            write("math-1.0-SNAPSHOT.nmfpack", new MetadataDependency("math", "1.0-SNAPSHOT"), Map.of(path, content));
            MetadataApp app = app("probe", "1.0-SNAPSHOT", "math-1.0-SNAPSHOT.jar");
            app.addProperty(CHECKSUMS, sha256(content));

            install(write("probe-1.0-SNAPSHOT.nmfpack", app, Map.of("apps/probe/probe.jar", "the App")));

            Assert.assertEquals("A SNAPSHOT is a build in development, so it can be replaced",
                    content, installedFiles().get(path));
        }
    }

    @Test
    public void anInstalledLibraryNeedsNoPackage() throws Exception {
        writeLibrary(CONTENT);
        install(new File(packages, LIBRARY_PACKAGE));
        Files.delete(new File(packages, LIBRARY_PACKAGE).toPath());

        install(appNeedingTheLibrary("1.0"));

        Assert.assertTrue("The App must be installed", installedFiles().containsKey("apps/probe/probe.jar"));
    }

    @Test
    public void allLibrariesAreCheckedBeforeOneIsInstalled() throws Exception {
        writeLibrary(CONTENT);
        MetadataApp app = app("probe", "1.0", LIBRARY, "missing-1.0.jar");
        app.addProperty(CHECKSUMS, sha256(CONTENT) + ";" + sha256("missing"));

        assertInstallRefused(write("probe-1.0.nmfpack", app, Map.of("apps/probe/probe.jar", "the App")),
                "missing-1.0.jar was not found");
    }

    @Test
    public void aRefusedUpdateKeepsTheInstalledApp() throws Exception {
        install(write("probe-1.0.nmfpack", app("probe", "1.0"), Map.of("apps/probe/probe.jar", "the App")));
        File update = appNeedingTheLibrary("2.0");

        assertUpdateRefused(update, "was not found");
        writeLibrary("other code");
        assertUpdateRefused(update, OTHER_LIBRARY);

        writeLibrary(CONTENT);
        manager.update(update.getPath(), root, List.of());
        Assert.assertEquals("The listed library must be installed", CONTENT, installedFiles().get(LIBRARY_PATH));
        Assert.assertEquals("2.0", Metadata.load(receiptOf("probe")).getPackageVersion());
    }

    @Test
    public void anAppWithoutTheChecksumsNeedsItsLibrariesInstalled() throws Exception {
        writeLibrary(CONTENT);
        // As built before the App listed them: ground cannot approve the library with the App
        File pack = write("probe-1.0.nmfpack", app("probe", "1.0", LIBRARY), Map.of("apps/probe/probe.jar", "the App"));
        assertInstallRefused(pack, "Install the package of the library first");

        install(new File(packages, LIBRARY_PACKAGE));
        install(pack);

        Assert.assertTrue("The App must be installed", installedFiles().containsKey("apps/probe/probe.jar"));
    }

    @Test
    public void thereMustBeOneChecksumForEachLibrary() throws Exception {
        writeLibrary(CONTENT);
        for (String checksums : List.of(sha256(CONTENT) + ";" + sha256("another library"),
                "not a checksum", sha256(CONTENT).toUpperCase())) {
            MetadataApp app = app("probe", "1.0", LIBRARY);
            app.addProperty(CHECKSUMS, checksums);

            assertInstallRefused(write("probe-1.0.nmfpack", app, Map.of("apps/probe/probe.jar", "the App")),
                    CHECKSUMS + " is not valid");
        }
    }

    private void install(File pack) throws IOException {
        manager.install(pack.getPath(), root, List.of());
    }

    private void assertInstallRefused(File pack, String reason) throws IOException {
        Map<String, String> before = installedFiles();
        try {
            install(pack);
            Assert.fail("The App must be refused, but it was installed. It changed: " + changedSince(before));
        } catch (IOException refused) {
            Assert.assertEquals("An App that is refused must change nothing", Map.of(), changedSince(before));
            assertReason(reason, refused);
        }
    }

    private void assertUpdateRefused(File pack, String reason) throws IOException {
        Map<String, String> before = installedFiles();
        try {
            manager.update(pack.getPath(), root, List.of());
            Assert.fail("The update must be refused, but it was installed. It changed: " + changedSince(before));
        } catch (IOException refused) {
            Assert.assertEquals("The installed App must stay as it is", Map.of(), changedSince(before));
            assertReason(reason, refused);
        }
    }

    private static void assertReason(String reason, IOException refused) {
        Assert.assertTrue("Refused for another reason: " + refused.getMessage(),
                refused.getMessage().contains(reason));
    }

    /** The files that are new, gone or have another content, with the start of their content. */
    private Map<String, String> changedSince(Map<String, String> before) throws IOException {
        Map<String, String> now = installedFiles();
        Map<String, String> changed = new TreeMap<>();
        Stream.concat(before.keySet().stream(), now.keySet().stream()).forEach(path -> {
            String content = now.getOrDefault(path, "(gone)");
            if (!content.equals(before.get(path))) {
                changed.put(path, content.substring(0, Math.min(40, content.length())).replace('\n', ' '));
            }
        });
        return changed;
    }

    /** All files under the NMF root, with their content. */
    private Map<String, String> installedFiles() throws IOException {
        Map<String, String> files = new TreeMap<>();
        try (Stream<Path> paths = Files.walk(root.toPath())) {
            for (Path path : paths.filter(Files::isRegularFile).toList()) {
                files.put(root.toPath().relativize(path).toString().replace(File.separatorChar, '/'),
                        Files.readString(path, StandardCharsets.ISO_8859_1));
            }
        }
        return files;
    }

    private static File receiptOf(String name) {
        return new File(Deployment.getInstallationsTrackerDir(), name + ".receipt");
    }

    /** Writes the package of the App of these tests, which lists the library with its content. */
    private File appNeedingTheLibrary(String version) throws IOException {
        MetadataApp app = app("probe", version, LIBRARY);
        app.addProperty(CHECKSUMS, sha256(CONTENT));
        return write("probe-" + version + ".nmfpack", app, Map.of("apps/probe/probe.jar", "the App " + version));
    }

    private void writeLibrary(String content) throws IOException {
        write(LIBRARY_PACKAGE, new MetadataDependency("math", "1.0"), Map.of(LIBRARY_PATH, content));
    }

    private static MetadataApp app(String name, String version, String... libraries) {
        return new MetadataApp(name, version, "esa.mo.nmf.apps.Probe", name + ".jar",
                null, null, new ArrayList<>(List.of(libraries)), "6.1");
    }

    private static String sha256(String content) throws IOException {
        return ChecksumGenerator.sha256Hex(new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8)));
    }

    /** Writes a package by hand into the folder of packages, under any file name, as anyone could. */
    private File write(String fileName, Metadata metadata, Map<String, String> files) throws IOException {
        metadata.addProperty(Metadata.FILE_COUNT, String.valueOf(files.size()));
        int i = 0;
        for (Map.Entry<String, String> file : files.entrySet()) {
            metadata.addProperty(Metadata.FILE_PATH + "." + i, file.getKey());
            metadata.addProperty(Metadata.FILE_SHA256 + "." + i, sha256(file.getValue()));
            i++;
        }
        ByteArrayOutputStream properties = new ByteArrayOutputStream();
        metadata.store(properties);

        File pack = new File(packages, fileName);
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(pack))) {
            zip.putNextEntry(new ZipEntry(Metadata.FILENAME));
            zip.write(properties.toByteArray());
            zip.closeEntry();
            for (Map.Entry<String, String> file : files.entrySet()) {
                zip.putNextEntry(new ZipEntry(file.getKey()));
                zip.write(file.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return pack;
    }

    /** Points the framework at the given NMF root, answering the one it used before. */
    private static File setNMFRoot(File dir) throws Exception {
        Field field = Deployment.class.getDeclaredField("pathNMF");
        field.setAccessible(true);
        File previous = (File) field.get(null);
        field.set(null, dir);
        return previous;
    }
}
