/* ----------------------------------------------------------------------------
 * Copyright (C) 2027      European Space Agency
 *                         European Space Operations Centre
 *                         Darmstadt
 *                         Germany
 * ----------------------------------------------------------------------------
 * System                : ESA NanoSat MO Framework
 * ----------------------------------------------------------------------------
 * Licensed under European Space Agency Public License (ESA-PL) Weak Copyleft - v2.4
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

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermissions;
import org.junit.Assert;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * Checks the permissions of the installation directory of an App. Only the
 * directory itself gets the App's group (NMF-2026-020), so it must keep the
 * other Apps out, and its content must be readable without this group.
 */
public class AppInstallationDirTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void onlyTheAppCanEnterAndItCanReadAllFiles() throws Exception {
        File appDir = folder.newFolder("canary");
        Assume.assumeTrue("Skipping: the filesystem has no POSIX permissions",
                Files.getFileStore(appDir.toPath()).supportsFileAttributeView("posix"));
        String group = Files.readAttributes(appDir.toPath(), PosixFileAttributes.class).group().getName();
        Path lib = Files.createDirectory(appDir.toPath().resolve("lib"));
        Path jar = Files.createFile(lib.resolve("app.jar"));
        Path script = Files.createFile(appDir.toPath().resolve("start_app.sh"));
        for (Path path : new Path[]{jar, script, lib}) {
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rwx------"));
        }

        NMFPackageManager.giveInstallationDirToApp(appDir, group);

        Assert.assertEquals("other Apps must not enter the directory", "rwxr-x---", modeOf(appDir.toPath()));
        for (Path path : new Path[]{lib, jar, script}) {
            Assert.assertEquals("the App must be able to read " + path, "rwxr-xr-x", modeOf(path));
        }
    }

    private static String modeOf(Path path) throws Exception {
        return PosixFilePermissions.toString(Files.getPosixFilePermissions(path));
    }
}
