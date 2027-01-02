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

import esa.mo.nmf.environment.LinuxUsersGroups;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermissions;
import org.junit.Assert;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * Checks that an install or update of an App changes only its logs directory
 * itself, and nothing in it: the App can replace anything in there with a link
 * to a file of the Supervisor at the same time (NMF-2026-019).
 */
public class AppLogDirTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private File logDir;
    private String group;

    @Before
    public void createTheLogDir() throws Exception {
        logDir = folder.newFolder("app_canary");
        Assume.assumeTrue("Skipping: the filesystem has no POSIX permissions",
                Files.getFileStore(logDir.toPath()).supportsFileAttributeView("posix"));
        group = Files.readAttributes(logDir.toPath(), PosixFileAttributes.class).group().getName();
    }

    @Test
    public void onlyTheLogDirItselfIsOpenedToTheApp() throws Exception {
        Files.setPosixFilePermissions(logDir.toPath(), PosixFilePermissions.fromString("rwx------"));
        Path log = Files.createFile(logDir.toPath().resolve("old.log"));
        Files.setPosixFilePermissions(log, PosixFilePermissions.fromString("rw-------"));

        NMFPackageManager.giveLogDirToApp(logDir, group);

        Assert.assertEquals("the App must be able to write in its logs directory", "rwxrwx---",
                PosixFilePermissions.toString(Files.getPosixFilePermissions(logDir.toPath())));
        Assert.assertEquals("a file in the logs directory must be left as it is", "rw-------",
                PosixFilePermissions.toString(Files.getPosixFilePermissions(log)));
    }

    @Test
    public void theGroupOfADirectoryIsRecognised() throws Exception {
        Assert.assertTrue(LinuxUsersGroups.hasGroup(logDir, group));
        Assert.assertFalse(LinuxUsersGroups.hasGroup(logDir, "app-of-nobody"));
    }
}
