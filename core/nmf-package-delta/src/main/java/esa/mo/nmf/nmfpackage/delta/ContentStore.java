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

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * Keeps the contents of a package reachable at any position, in memory or in a
 * file, as the {@link OldContentAccess} says.
 */
final class ContentStore implements Closeable {

    /** A content up to this size is always decompressed in memory: a file would only be slower. */
    private static final int SMALL = 1 << 22;

    private final OldContentAccess access;
    private final Path folder;
    /** The temporary file of the last large content; there is one at a time. */
    private FileChannel temporaryFile;

    ContentStore(OldContentAccess access, File folder) {
        this.access = access;
        this.folder = folder.toPath();
    }

    /** Returns bytes that are in a file already. */
    Content ofFile(FileChannel file, long start, long length) throws IOException {
        Content content = Content.ofFile(file, start, length);
        if (access == OldContentAccess.MEMORY) {
            return Content.of(content.readAll());
        }
        return (access == OldContentAccess.MAPPED_FILE) ? Content.ofMappedFile(file, start, length) : content;
    }

    /**
     * Decompresses a content. When it is a large one, the last large one can no
     * longer be used.
     *
     * @param stored the content in the deflate format
     * @param length its length, decompressed
     * @return the decompressed content
     * @throws IOException if it is not valid, or on a problem with a file
     */
    Content inflate(Content stored, long length) throws IOException {
        if (access == OldContentAccess.MEMORY || length <= SMALL) {
            ByteArrayOutputStream out = new ByteArrayOutputStream((int) Math.min(length, SMALL));
            inflate(stored, length, out);
            return Content.of(out.toByteArray());
        }
        close();
        Path path = Files.createTempFile(folder, "nmf-old-content", ".tmp");
        temporaryFile = FileChannel.open(path, StandardOpenOption.READ, StandardOpenOption.WRITE,
                StandardOpenOption.DELETE_ON_CLOSE);
        inflate(stored, length, Channels.newOutputStream(temporaryFile));
        return (access == OldContentAccess.MAPPED_FILE) ? Content.ofMappedFile(temporaryFile, 0, length)
                : Content.ofFile(temporaryFile, 0, length);
    }

    private static void inflate(Content stored, long length, OutputStream out) throws IOException {
        Inflater inflater = new Inflater(true);
        try {
            byte[] in = new byte[Content.PIECE];
            byte[] piece = new byte[4 * Content.PIECE];
            long read = 0;
            long written = 0;
            while (!inflater.finished()) {
                if (inflater.needsInput()) {
                    int count = (int) Math.min(in.length, stored.length() - read);
                    if (count == 0) {
                        throw new IOException("A compressed file of the old package ends too early");
                    }
                    stored.read(read, in, 0, count);
                    inflater.setInput(in, 0, count);
                    read += count;
                }
                int count = inflater.inflate(piece);
                written += count;
                if (written > length || inflater.needsDictionary()) {
                    break;
                }
                out.write(piece, 0, count);
            }
            if (written != length) {
                throw new IOException("A compressed file of the old package does not have the length it should");
            }
        } catch (DataFormatException ex) {
            throw new IOException("A file of the old package cannot be decompressed", ex);
        } finally {
            inflater.end();
        }
    }

    @Override
    public void close() throws IOException {
        if (temporaryFile != null) {
            temporaryFile.close();
            temporaryFile = null;
        }
    }
}
