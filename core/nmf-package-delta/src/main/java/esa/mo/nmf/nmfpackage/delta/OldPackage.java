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
package esa.mo.nmf.nmfpackage.delta;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The old package that a new one is generated from: the package itself, or the
 * files that were installed from it.
 */
public abstract class OldPackage implements Closeable {

    /** Files are used one after the other, so few of them have to stay open. */
    private static final int MOST_OPEN_FILES = 2;

    private final Map<String, PackageFile> openFiles = new LinkedHashMap<>(8, 0.75f, true);

    OldPackage() {
    }

    /**
     * Finds the installed file that has a path in the old package.
     */
    @FunctionalInterface
    public interface InstalledFiles {

        /**
         * Finds an installed file.
         *
         * @param path the path of the file in the package
         * @return the installed file
         * @throws IOException if the path is not one that the package can
         * install to
         */
        File locate(String path) throws IOException;
    }

    /**
     * Opens an old package.
     *
     * @param file the package
     * @param access how its content is kept
     * @param temporaryFolder where temporary files are created, if any is
     * needed
     * @return the old package
     * @throws IOException if the file is not a package or cannot be read
     */
    public static OldPackage ofPackage(File file, OldContentAccess access, File temporaryFolder)
            throws IOException {
        FileChannel channel = FileChannel.open(file.toPath(), StandardOpenOption.READ);
        try {
            return new Archive(file, channel, access, temporaryFolder);
        } catch (IOException ex) {
            channel.close();
            throw ex;
        }
    }

    /**
     * Uses the files that were installed from an old package, when the package
     * itself is no longer there.
     *
     * @param files finds the installed files
     * @param access how their content is kept
     * @param temporaryFolder where temporary files are created, if any is
     * needed
     * @return the old package
     */
    public static OldPackage ofInstalledFiles(InstalledFiles files, OldContentAccess access,
            File temporaryFolder) {
        return new Installation(files, access, temporaryFolder);
    }

    /**
     * Opens a file of the old package. The files that were opened before can be
     * closed by it, except for the last one.
     *
     * @param path the path of the file in the package
     * @return the file
     * @throws IOException if there is no such file, or it cannot be read
     */
    final PackageFile open(String path) throws IOException {
        PackageFile file = openFiles.get(path);
        if (file == null) {
            while (openFiles.size() >= MOST_OPEN_FILES) {
                openFiles.remove(openFiles.keySet().iterator().next()).close();
            }
            file = openFile(path);
            openFiles.put(path, file);
        }
        return file;
    }

    abstract PackageFile openFile(String path) throws IOException;

    @Override
    public void close() throws IOException {
        for (PackageFile file : openFiles.values()) {
            file.close();
        }
        openFiles.clear();
    }

    /** The package itself. */
    static final class Archive extends OldPackage {

        private final FileChannel channel;
        private final OldContentAccess access;
        private final File temporaryFolder;
        private final Map<String, ZipLayout.Entry> entries = new LinkedHashMap<>();

        Archive(File file, FileChannel channel, OldContentAccess access, File temporaryFolder)
                throws IOException {
            this.channel = channel;
            this.access = access;
            this.temporaryFolder = temporaryFolder;
            ZipLayout layout = ZipLayout.of(Content.ofFile(channel, 0, channel.size()));
            if (layout == null) {
                throw new IOException("The file is not an NMF Package: " + file);
            }
            for (ZipLayout.Entry entry : layout.entries()) {
                entries.put(entry.name(), entry);
            }
        }

        /** Returns the files of the package, in the order of their data. */
        List<ZipLayout.Entry> entries() {
            return new ArrayList<>(entries.values());
        }

        /** Returns the bytes of the package that are not the data of a file. */
        byte[] headers() throws IOException {
            DeltaOutput headers = new DeltaOutput();
            Content all = Content.ofFile(channel, 0, channel.size());
            long position = 0;
            for (ZipLayout.Entry entry : entries.values()) {
                all.part(position, entry.start() - position).copyTo(headers);
                position = entry.end();
            }
            all.part(position, all.length() - position).copyTo(headers);
            return headers.toByteArray();
        }

        @Override
        PackageFile openFile(String path) throws IOException {
            ZipLayout.Entry entry = entries.get(path);
            if (entry == null) {
                throw new IOException("The old package does not have the file " + path);
            }
            ContentStore store = new ContentStore(access, temporaryFolder);
            Content stored = store.ofFile(channel, entry.start(), entry.storedLength());
            Content content = (entry.method() == ZipLayout.STORED) ? stored
                    : store.inflate(stored, entry.length());
            return new PackageFile(stored, entry.method(), content,
                    new ContentStore(access, temporaryFolder), store);
        }

        @Override
        public void close() throws IOException {
            super.close();
            channel.close();
        }
    }

    /** The files that were installed from the package. */
    private static final class Installation extends OldPackage {

        private final InstalledFiles files;
        private final OldContentAccess access;
        private final File temporaryFolder;

        Installation(InstalledFiles files, OldContentAccess access, File temporaryFolder) {
            this.files = files;
            this.access = access;
            this.temporaryFolder = temporaryFolder;
        }

        @Override
        PackageFile openFile(String path) throws IOException {
            File file = files.locate(path);
            if (!file.isFile()) {
                throw new IOException("The old package is not on board, and one of its files is not installed: "
                        + path);
            }
            FileChannel channel = FileChannel.open(file.toPath(), StandardOpenOption.READ);
            try {
                Content content = new ContentStore(access, temporaryFolder).ofFile(channel, 0, channel.size());
                return new PackageFile(null, ZipLayout.STORED, content,
                        new ContentStore(access, temporaryFolder), channel);
            } catch (IOException ex) {
                channel.close();
                throw ex;
            }
        }
    }
}
