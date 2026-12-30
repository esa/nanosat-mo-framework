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
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Generates a new package from an old one and a delta. This is the part that
 * runs on board, and that also verifies a delta on ground.
 */
public final class PackageGenerator {

    /**
     * The version of the format of the deltas that this version of the NMF
     * writes and reads.
     */
    public static final int FORMAT_VERSION = DeltaFormat.VERSION;

    private static final Content NOTHING = Content.of(new byte[0]);

    private final OldPackage old;
    private final PackageGenerationOptions options;
    private final DeltaInput structure;
    private final ContentDecoder decoder;
    private final List<String> oldFiles = new ArrayList<>();
    private final PackageOutput out;

    /** The old part that was used last. */
    private int lastFile = -1;
    private int lastPart;

    private PackageGenerator(OldPackage old, DeltaSource delta, DeltaInput structure, OutputStream out,
            long length, PackageGenerationOptions options) throws IOException {
        this.old = old;
        this.options = options;
        this.structure = structure;
        this.out = new PackageOutput(out, length);

        Encoding encoding = readEncoding(structure);
        long count = structure.readNumber(65535, "the number of old files");
        for (long n = 0; n < count; n++) {
            int pathLength = (int) structure.readNumber(4096, "the length of a path");
            oldFiles.add(new String(structure.readBytes(pathLength), StandardCharsets.UTF_8));
        }
        this.decoder = ContentDecoder.open(encoding, delta);
    }

    /**
     * Reads which encoding a delta has.
     *
     * @param delta the streams of the delta
     * @return the encoding
     * @throws IOException if the delta is not valid, or cannot be read
     */
    public static Encoding readEncoding(DeltaSource delta) throws IOException {
        try (DeltaInput structure = new DeltaInput(delta.open(DeltaStreams.STRUCTURE), DeltaStreams.STRUCTURE)) {
            return readEncoding(structure);
        }
    }

    /** The encoding is the first number of the structure. */
    private static Encoding readEncoding(DeltaInput structure) throws IOException {
        return DeltaFormat.ENCODINGS.get(
                (int) structure.readNumber(DeltaFormat.ENCODINGS.size() - 1, "the encoding"));
    }

    /**
     * Generates a package. The caller has to check that the package is the one
     * it should be, with its SHA-256.
     *
     * @param delta the streams of the delta
     * @param old the old package
     * @param out where the new package is written
     * @param length the length of the new package; not more than this is
     * written
     * @param options how the package is generated
     * @throws IOException if the delta is not valid or does not belong to the
     * old package, or on a problem with a file
     */
    public static void generate(DeltaSource delta, OldPackage old, OutputStream out, long length,
            PackageGenerationOptions options) throws IOException {
        try (DeltaInput structure = new DeltaInput(delta.open(DeltaStreams.STRUCTURE), DeltaStreams.STRUCTURE)) {
            PackageGenerator generator = new PackageGenerator(old, delta, structure, out, length, options);
            try {
                generator.generate();
            } finally {
                generator.decoder.close();
            }
        }
    }

    private void generate() throws IOException {
        int headersLength = (int) structure.readNumber(
                Math.min(out.left(), DeltaFormat.LARGEST_HEADERS), "the length of the headers");
        byte[] headers = structure.readBytes(headersLength);
        int position = 0;

        long count = structure.readNumber(65535, "the number of files");
        for (long n = 0; n < count; n++) {
            int length = (int) structure.readNumber(headers.length - position, "the length of a header");
            out.write(headers, position, length);
            position += length;
            generateFile();
        }
        out.write(headers, position, headers.length - position);

        if (out.left() != 0) {
            throw new IOException("The delta is not valid: the new package is " + out.left()
                    + " bytes shorter than it should be");
        }
    }

    private void generateFile() throws IOException {
        int kind = (int) structure.readNumber(DeltaFormat.LAST_FILE_KIND, "the kind of a file");
        switch (kind) {
            case DeltaFormat.FILE_SAME:
                copyFile();
                break;
            case DeltaFormat.FILE_ENTRIES:
                try (OutputStream file = compress(out, readLevel())) {
                    generateEntries(file);
                }
                break;
            case DeltaFormat.FILE_CONTENT:
                try (OutputStream file = compress(out, readLevel())) {
                    PackageFile oldFile = readSource();
                    rebuild(oldFile == null ? NOTHING : oldFile.part(lastPart), readLength(), file);
                }
                break;
            default:
                PackageFile oldFile = readSource();
                rebuild(oldFile == null ? NOTHING : oldFile.storedPart(lastPart), readLength(), out);
                break;
        }
    }

    private void copyFile() throws IOException {
        PackageFile file = openOldFile(structure.readNumber(oldFiles.size() - 1L, "the number of an old file"));
        // One more than the compression level, or 0 when no level gives the bytes of the package
        int level = (int) structure.readNumber(10, "the compression level") - 1;
        boolean storedFormIsSame = structure.readNumber(1, "whether the file is stored in the same way") == 1;

        if (storedFormIsSame && (level < 0 || file.hasStoredForm())) {
            file.storedPart(0).copyTo(out);
            return;
        }
        try (OutputStream content = compress(out, Math.max(level, 0))) {
            file.content().copyTo(content);
        }
    }

    private void generateEntries(OutputStream file) throws IOException {
        PackageFile oldFile = readSource();
        long length = structure.readNumber(DeltaFormat.LARGEST_HEADERS, "the length of the headers of a JAR");
        ByteArrayOutputStream rebuilt = new ByteArrayOutputStream((int) Math.min(length, 1 << 20));
        rebuild(oldFile == null ? NOTHING : oldFile.part(lastPart), length, rebuilt);
        byte[] headers = rebuilt.toByteArray();
        int position = 0;

        long count = structure.readNumber(65535, "the number of entries");
        for (long n = 0; n < count; n++) {
            int kindAndSource = (int) structure.readNumber(
                    DeltaFormat.ENTRY_KINDS * DeltaFormat.SOURCES - 1L, "the kind of an entry");
            long headerLength = ZipLayout.guessHeaderLength(headers, position) + structure.readSigned();
            if (headerLength < 0 || headerLength > headers.length - position) {
                throw new IOException("The delta is not valid: a header of a JAR is outside its headers");
            }
            file.write(headers, position, (int) headerLength);
            position += (int) headerLength;
            generateEntry(kindAndSource % DeltaFormat.ENTRY_KINDS,
                    readSource(kindAndSource / DeltaFormat.ENTRY_KINDS), file);
        }
        file.write(headers, position, headers.length - position);
    }

    private void generateEntry(int kind, PackageFile oldFile, OutputStream file) throws IOException {
        if (kind == DeltaFormat.ENTRY_SAME) {
            if (oldFile == null) {
                throw new IOException("The delta is not valid: an entry is copied from nowhere");
            }
            oldFile.storedPart(lastPart).copyTo(file);
        } else if (kind == DeltaFormat.ENTRY_CONTENT) {
            int level = readLevel();
            long length = readLength();
            try (OutputStream entry = compress(file, level)) {
                rebuild(oldFile == null ? NOTHING : oldFile.part(lastPart), length, entry);
            }
        } else {
            rebuild(oldFile == null ? NOTHING : oldFile.storedPart(lastPart), readLength(), file);
        }
    }

    private void rebuild(Content oldContent, long length, OutputStream target) throws IOException {
        decoder.decode(oldContent, length, target);
    }

    private int readLevel() throws IOException {
        return (int) structure.readNumber(9, "the compression level");
    }

    private long readLength() throws IOException {
        // Whatever is written compresses to at least this much of the new package
        long largest = (out.left() + 1024) * DeltaFormat.LARGEST_RATIO;
        return structure.readNumber(largest, "the length of a content");
    }

    private PackageFile readSource() throws IOException {
        return readSource((int) structure.readNumber(DeltaFormat.SOURCES - 1L, "the kind of source"));
    }

    /** Reads which old part is used next, and returns its file, or null for none. */
    private PackageFile readSource(int source) throws IOException {
        if (source == DeltaFormat.SOURCE_NONE) {
            return null;
        }
        long part;
        if (source == DeltaFormat.SOURCE_OTHER_FILE) {
            lastFile = (int) structure.readNumber(oldFiles.size() - 1L, "the number of an old file");
            part = structure.readNumber(65535, "the number of an old entry");
        } else {
            part = lastPart + 1L + (source == DeltaFormat.SOURCE_SAME_FILE ? structure.readSigned() : 0);
        }
        if (lastFile < 0 || part < 0 || part > 65535) {
            throw new IOException("The delta is not valid: it uses an old entry that does not exist");
        }
        lastPart = (int) part;
        return openOldFile(lastFile);
    }

    private PackageFile openOldFile(long number) throws IOException {
        return old.open(oldFiles.get((int) number));
    }

    /** Returns a stream that compresses with a level, or leaves the bytes as they are for level 0. */
    private OutputStream compress(OutputStream target, int level) {
        if (level > 0) {
            return options.compression().compress(target, level);
        }
        return new FilterOutputStream(target) {
            @Override
            public void write(byte[] b, int off, int len) throws IOException {
                target.write(b, off, len);
            }

            @Override
            public void close() {
                // What is below stays open
            }
        };
    }

    /** The new package, which cannot get longer than it should be. */
    private static final class PackageOutput extends OutputStream {

        private final OutputStream target;
        private long left;

        PackageOutput(OutputStream target, long length) {
            this.target = target;
            this.left = length;
        }

        long left() {
            return left;
        }

        @Override
        public void write(int b) throws IOException {
            write(new byte[]{(byte) b}, 0, 1);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            if (len > left) {
                throw new IOException("The delta is not valid: the new package is longer than it should be");
            }
            target.write(b, off, len);
            left -= len;
        }
    }
}
