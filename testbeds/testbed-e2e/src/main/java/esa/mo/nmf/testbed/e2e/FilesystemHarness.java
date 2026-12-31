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
package esa.mo.nmf.testbed.e2e;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.regex.Pattern;

/**
 * A copy of the generated NMF filesystem, for the tests that change it.
 *
 * A test that installs, upgrades or rolls something back leaves the filesystem
 * in a state that the tests written for a single, freshly generated one are not
 * prepared for. Rather than have each of those tests put back what it changed,
 * which only works for the changes it remembered to undo, they work on a copy
 * of their own and leave it as dirty as they like.
 *
 * The copy is taken rather than a second filesystem generated, so that what is
 * exercised is the same filesystem the other tests run against, down to the
 * Apps that were installed into it.
 *
 * @author Cesar Coelho
 */
public class FilesystemHarness {

    private static final Pattern ACCESS_CONTROL = Pattern.compile("(?m)^access-control=.*$");

    private static final Pattern APPS_ISOLATION = Pattern.compile("(?m)^apps-isolation=.*$");

    /** The root of the copy. */
    protected final File nmfDir;

    /**
     * Takes a copy of the generated filesystem, replacing any earlier copy at
     * the destination so that a run never inherits the state of the last one.
     *
     * @param destination Where to place the copy.
     * @throws IOException if the filesystem cannot be copied, or the copy
     * cannot be written.
     */
    public FilesystemHarness(final File destination) throws IOException {
        String source = System.getProperty(SupervisorHarness.PROP_FILESYSTEM);
        if (source == null) {
            throw new IOException("System property '" + SupervisorHarness.PROP_FILESYSTEM
                    + "' is not set. Run via Maven (mvn test) so the filesystem is generated first.");
        }

        this.nmfDir = destination;
        deleteRecursively(destination);
        copyRecursively(new File(source).toPath(), destination.toPath());
    }

    /**
     * Returns the root of the copied filesystem.
     *
     * @return The root of the filesystem.
     */
    public File getNmfDir() {
        return nmfDir;
    }

    /**
     * Sets the access control mode that the Supervisor starts with, in the
     * bootloader configuration of the copy.
     *
     * @param mode The mode: off, audit or enforce.
     * @throws IOException if the configuration cannot be changed, or sets no
     * mode.
     */
    public void setAccessControl(final String mode) throws IOException {
        setInConfig(ACCESS_CONTROL, "access-control=" + mode);
    }

    /**
     * Sets the isolation mode that the Supervisor runs its Apps with, in the
     * bootloader configuration of the copy.
     *
     * @param mode The mode, such as none or docker-containers.
     * @throws IOException if the configuration cannot be changed, or sets no
     * mode.
     */
    public void setAppsIsolation(final String mode) throws IOException {
        setInConfig(APPS_ISOLATION, "apps-isolation=" + mode);
    }

    /**
     * Sets how much the Supervisor writes into its log in a day, in the logging
     * configuration of the copy.
     *
     * @param kilobytes The maximum size, in KB.
     * @throws IOException if the configuration cannot be changed.
     */
    public void setMaximumLogSize(final int kilobytes) throws IOException {
        addToLogging("esa.mo.nmf.supervisor.maxLogSizePerDayKb=" + kilobytes);
    }

    /**
     * Sets how much each App writes into its log in a day, in the logging
     * configuration of the copy.
     *
     * @param kilobytes The maximum size, in KB.
     * @throws IOException if the configuration cannot be changed.
     */
    public void setMaximumLogSizeOfTheApps(final int kilobytes) throws IOException {
        addToLogging("esa.mo.nmf.apps.maxLogSizePerDayKb=" + kilobytes);
    }

    private void addToLogging(final String line) throws IOException {
        // The last value of a property is the one that is used
        Path logging = new File(new File(nmfDir, "etc"), "logging.properties").toPath();
        Files.writeString(logging, "\n" + line + "\n", StandardOpenOption.APPEND);
    }

    /**
     * Deletes the logs in a folder of the copy, which also has the logs of the
     * filesystem that it was made from.
     *
     * @param folder The folder in the logs of the NMF, such as supervisor.
     * @throws IOException if a log cannot be deleted.
     */
    public void deleteLogs(final String folder) throws IOException {
        for (File log : logs(folder)) {
            Files.delete(log.toPath());
        }
    }

    /**
     * Returns the text of all the logs in a folder of the copy.
     *
     * @param folder The folder in the logs of the NMF, such as supervisor.
     * @return The text, which is empty if there is no log.
     * @throws IOException if a log cannot be read.
     */
    public String readLogs(final String folder) throws IOException {
        StringBuilder text = new StringBuilder();
        for (File log : logs(folder)) {
            text.append(Files.readString(log.toPath()));
        }
        return text.toString();
    }

    private File[] logs(final String folder) {
        File[] logs = new File(new File(nmfDir, "logs"), folder).listFiles();
        return (logs == null) ? new File[0] : logs;
    }

    private void setInConfig(final Pattern setting, final String line) throws IOException {
        Path config = new File(new File(nmfDir, "bootloader"), "config.properties").toPath();
        String text = new String(Files.readAllBytes(config), StandardCharsets.UTF_8);
        if (!setting.matcher(text).find()) {
            throw new IOException("The bootloader configuration has no " + setting + " setting: " + text);
        }
        Files.write(config, setting.matcher(text).replaceAll(line).getBytes(StandardCharsets.UTF_8));
    }

    private static void copyRecursively(final Path source, final Path destination) throws IOException {
        Files.walkFileTree(source, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs)
                    throws IOException {
                Files.createDirectories(destination.resolve(source.relativize(dir)));
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs)
                    throws IOException {
                Path target = destination.resolve(source.relativize(file));
                Files.copy(file, target, StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.COPY_ATTRIBUTES);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static void deleteRecursively(final File file) throws IOException {
        if (!file.exists()) {
            return;
        }
        Files.walkFileTree(file.toPath(), new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path path, BasicFileAttributes attrs)
                    throws IOException {
                Files.delete(path);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException ex) throws IOException {
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
