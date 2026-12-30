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
import java.io.IOException;
import java.util.List;

/**
 * A file of a package, and the parts that a delta is made of. A JAR, or any
 * other zip file, has one part for each of its entries, numbered from 1, and
 * part 0 is its headers: all the bytes that are not the data of an entry. Any
 * other file has one part only, number 0, with all its bytes.
 */
final class PackageFile implements Closeable {

    private final Content stored;
    private final int method;
    private final Content content;
    private final List<ZipLayout.Entry> entries;
    private final Closeable resource;
    private final ContentStore parts;

    /**
     * Constructor.
     *
     * @param stored the bytes of the file as they are in the package, or null
     * when only the content of the file is there
     * @param method how the file is compressed in the package
     * @param content the content of the file
     * @param parts keeps the parts that have to be decompressed
     * @param resource what is closed together with this file
     * @throws IOException if the file cannot be read
     */
    PackageFile(Content stored, int method, Content content, ContentStore parts, Closeable resource)
            throws IOException {
        this.stored = stored;
        this.method = method;
        this.content = content;
        this.parts = parts;
        this.resource = resource;
        ZipLayout layout = ZipLayout.of(content);
        this.entries = (layout == null) ? List.of() : layout.entries();
    }

    /** Whether the bytes of the file are there as they are in the package, and not only its content. */
    boolean hasStoredForm() {
        return stored != null;
    }

    int method() {
        return method;
    }

    Content content() {
        return content;
    }

    /** Returns the entries of a zip file, or an empty list for any other file. */
    List<ZipLayout.Entry> entries() {
        return entries;
    }

    ZipLayout.Entry entry(int part) throws IOException {
        if (part < 1 || part > entries.size()) {
            throw new IOException("A JAR of the old package does not have the entry " + part
                    + ", but only " + entries.size());
        }
        return entries.get(part - 1);
    }

    /** Returns a part, decompressed. It can be used until the next part is asked for. */
    Content part(int part) throws IOException {
        if (part == 0) {
            return entries.isEmpty() ? content : Content.of(headers());
        }
        ZipLayout.Entry entry = entry(part);
        return (entry.method() == ZipLayout.STORED) ? storedPart(part)
                : parts.inflate(storedPart(part), entry.length());
    }

    /**
     * Returns the bytes of a part as they are stored: the ones of an entry in
     * its JAR, or the ones of the whole file in the package.
     */
    Content storedPart(int part) throws IOException {
        if (part == 0) {
            if (stored == null) {
                throw new IOException("This delta needs the old package itself: the installed files are not enough");
            }
            return stored;
        }
        ZipLayout.Entry entry = entry(part);
        return content.part(entry.start(), entry.storedLength());
    }

    private byte[] headers() throws IOException {
        DeltaOutput headers = new DeltaOutput();
        long position = 0;
        for (ZipLayout.Entry entry : entries) {
            content.part(position, entry.start() - position).copyTo(headers);
            position = entry.end();
        }
        content.part(position, content.length() - position).copyTo(headers);
        return headers.toByteArray();
    }

    @Override
    public void close() throws IOException {
        parts.close();
        resource.close();
    }
}
