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

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/**
 * Generates the delta between an old and a new package. This is the part that
 * runs on ground. The new package has to be verified afterwards, by generating
 * it with the {@link PackageGenerator}.
 * <p>
 * Files and JAR entries are matched by content, never by name.
 */
public final class DeltaGenerator {

    /** The metadata of a package is always carried, since it is not one of the installed files. */
    private static final String METADATA_FILE = "package-metadata.properties";
    private static final int UNKNOWN_LEVEL = -1;

    private final DeltaOptions options;
    private final OldPackage.Archive old;
    private final List<String> oldPaths = new ArrayList<>();
    private final Map<String, Integer> oldFilesByContent = new HashMap<>();
    private final Map<String, List<SimilarityIndex.OldPart>> oldEntriesByStored = new HashMap<>();
    private final SimilarityIndex oldContents = new SimilarityIndex();
    private final SimilarityIndex oldStored = new SimilarityIndex();

    private final DeltaStreams streams = new DeltaStreams();
    private final DeltaOutput structure = new DeltaOutput();
    /** Only there for the predicted encoding, which has everything in one stream. */
    private final PredictedEncoder predictedEncoder;
    /** The old files that the delta uses, by their number in the old package, with their number in the delta. */
    private final Map<Integer, Integer> usedFiles = new HashMap<>();
    private final List<String> usedPaths = new ArrayList<>();
    private int lastFile = -1;
    private int lastPart;
    private int lastLevel = 6;

    private int sameFiles;
    private int sameEntries;
    private int copied;
    private int rebuilt;
    private int added;
    private boolean needsOldPackage;

    private DeltaGenerator(OldPackage.Archive old, DeltaOptions options) {
        this.old = old;
        this.options = options;
        this.predictedEncoder = (options.encoding() == Encoding.PREDICTED)
                ? new PredictedEncoder(streams.get(DeltaStreams.PREDICTED)) : null;
    }

    /**
     * Generates the delta between two packages.
     *
     * @param oldPackage the package that is on board
     * @param newPackage the package to be generated on board
     * @param folder where the streams of the delta are written, one file each
     * @param options how the delta is generated
     * @return what the delta was made of
     * @throws IOException if a file is not a package, or on a problem with a
     * file
     */
    public static DeltaSummary generate(File oldPackage, File newPackage, File folder, DeltaOptions options)
            throws IOException {
        try (OldPackage.Archive old = (OldPackage.Archive) OldPackage.ofPackage(oldPackage,
                OldContentAccess.MEMORY, folder);
                OldPackage.Archive target = (OldPackage.Archive) OldPackage.ofPackage(newPackage,
                        OldContentAccess.MEMORY, folder)) {
            DeltaGenerator generator = new DeltaGenerator(old, options);
            generator.readOldPackage();
            generator.generate(target);
            for (Map.Entry<String, DeltaOutput> stream : generator.streams.all().entrySet()) {
                try (OutputStream out = Files.newOutputStream(new File(folder, stream.getKey()).toPath())) {
                    stream.getValue().writeTo(out);
                }
            }
            return new DeltaSummary(generator.sameFiles, generator.sameEntries, generator.copied,
                    generator.rebuilt, generator.added, generator.needsOldPackage);
        }
    }

    private void readOldPackage() throws IOException {
        for (ZipLayout.Entry entry : old.entries()) {
            if (METADATA_FILE.equals(entry.name())) {
                continue;
            }
            int number = oldPaths.size();
            oldPaths.add(entry.name());
            PackageFile file = old.open(entry.name());
            oldFilesByContent.putIfAbsent(sha256(file.content()), number);
            oldContents.add(new SimilarityIndex.OldPart(number, 0), file.part(0).readAll());
            if (file.entries().isEmpty() && options.method() != GenerationMethod.REBUILD) {
                oldStored.add(new SimilarityIndex.OldPart(number, 0), file.storedPart(0).readAll());
            }
            for (int part = 1; part <= file.entries().size(); part++) {
                SimilarityIndex.OldPart oldPart = new SimilarityIndex.OldPart(number, part);
                oldEntriesByStored.computeIfAbsent(sha256(file.storedPart(part)), key -> new ArrayList<>())
                        .add(oldPart);
                if (options.method() != GenerationMethod.COPY) {
                    oldContents.add(oldPart, file.part(part).readAll());
                }
                if (options.method() != GenerationMethod.REBUILD) {
                    oldStored.add(oldPart, file.storedPart(part).readAll());
                }
            }
        }
    }

    private void generate(OldPackage.Archive target) throws IOException {
        byte[] headers = target.headers();
        structure.writeNumber(headers.length);
        structure.writeBytes(headers, 0, headers.length);
        List<ZipLayout.Entry> files = target.entries();
        structure.writeNumber(files.size());
        long position = 0;
        for (ZipLayout.Entry entry : files) {
            structure.writeNumber(entry.start() - position);
            position = entry.end();
            addFile(target.open(entry.name()));
        }

        if (predictedEncoder != null) {
            predictedEncoder.finish();
        }

        // The old files that are used are known now, and are written before the rest
        DeltaOutput start = streams.get(DeltaStreams.STRUCTURE);
        start.writeNumber(DeltaFormat.ENCODINGS.indexOf(options.encoding()));
        start.writeNumber(usedPaths.size());
        for (String path : usedPaths) {
            byte[] bytes = path.getBytes(StandardCharsets.UTF_8);
            start.writeNumber(bytes.length);
            start.writeBytes(bytes, 0, bytes.length);
        }
        structure.writeTo(start);
    }

    private void addFile(PackageFile file) throws IOException {
        byte[] content = file.content().readAll();
        byte[] stored = file.storedPart(0).readAll();
        int level = (file.method() == ZipLayout.STORED) ? 0 : findLevel(content, stored);
        Integer same = oldFilesByContent.get(sha256(file.content()));

        if (same != null) {
            boolean sameStored = Arrays.equals(stored, old.open(oldPaths.get(same)).storedPart(0).readAll());
            if (sameStored || level != UNKNOWN_LEVEL) {
                structure.writeNumber(DeltaFormat.FILE_SAME);
                structure.writeNumber(use(same));
                structure.writeNumber(level + 1);
                structure.writeNumber(sameStored ? 1 : 0);
                needsOldPackage |= level == UNKNOWN_LEVEL;
                sameFiles++;
                return;
            }
        }
        if (level != UNKNOWN_LEVEL && !file.entries().isEmpty()) {
            addEntries(file, level);
            return;
        }

        Candidate best = encodeSmallest(DeltaFormat.FILE_CONTENT, content, DeltaFormat.FILE_STORED, stored, level);
        structure.writeNumber(best.kind);
        if (best.kind == DeltaFormat.FILE_CONTENT) {
            structure.writeNumber(level);
        }
        structure.writeNumber(sourceKind(best.source));
        writeSource(best.source);
        structure.writeNumber(best.data.length);
        addToDelta(best);
        count(best, DeltaFormat.FILE_CONTENT);
    }

    private void addEntries(PackageFile file, int fileLevel) throws IOException {
        structure.writeNumber(DeltaFormat.FILE_ENTRIES);
        structure.writeNumber(fileLevel);
        byte[] headers = file.part(0).readAll();
        Candidate encoded = encode(DeltaFormat.FILE_CONTENT, false, headers);
        structure.writeNumber(sourceKind(encoded.source));
        writeSource(encoded.source);
        structure.writeNumber(headers.length);
        addToDelta(encoded);

        structure.writeNumber(file.entries().size());
        int position = 0;
        long end = 0;
        for (int part = 1; part <= file.entries().size(); part++) {
            ZipLayout.Entry entry = file.entries().get(part - 1);
            int headerLength = (int) (entry.start() - end);
            int guess = ZipLayout.guessHeaderLength(headers, position);
            end = entry.end();
            position += headerLength;
            addEntry(file, part, entry, headerLength - guess);
        }
    }

    private void addEntry(PackageFile file, int part, ZipLayout.Entry entry, int headerDifference)
            throws IOException {
        SimilarityIndex.OldPart same = findSame(sha256(file.storedPart(part)));
        if (same != null) {
            writeEntryKind(DeltaFormat.ENTRY_SAME, same, headerDifference);
            sameEntries++;
            return;
        }

        byte[] stored = file.storedPart(part).readAll();
        byte[] content = file.part(part).readAll();
        int level = (entry.method() == ZipLayout.STORED) ? 0 : findLevel(content, stored);
        Candidate best = encodeSmallest(DeltaFormat.ENTRY_CONTENT, content, DeltaFormat.ENTRY_STORED, stored, level);
        writeEntryKind(best.kind, best.source, headerDifference);
        if (best.kind == DeltaFormat.ENTRY_CONTENT) {
            structure.writeNumber(level);
        }
        structure.writeNumber(best.data.length);
        addToDelta(best);
        count(best, DeltaFormat.ENTRY_CONTENT);
    }

    /** Adds an encoded content to the delta. The board decodes the contents in the order in which they are added. */
    private void addToDelta(Candidate candidate) throws IOException {
        if (predictedEncoder == null) {
            streams.add(candidate.streams);
        } else {
            predictedEncoder.encode(candidate.oldData, candidate.data, candidate.copies);
        }
    }

    private void count(Candidate candidate, int rebuiltKind) {
        if (candidate.source == null) {
            added++;
        } else if (candidate.kind == rebuiltKind) {
            rebuilt++;
        } else {
            copied++;
        }
    }

    /** Returns an old entry with the same bytes: the next one if it has them, since it is the shortest to write. */
    private SimilarityIndex.OldPart findSame(String sha256) {
        List<SimilarityIndex.OldPart> parts = oldEntriesByStored.get(sha256);
        if (parts == null) {
            return null;
        }
        for (SimilarityIndex.OldPart part : parts) {
            if (part.file() == lastFile && part.part() == lastPart + 1) {
                return part;
            }
        }
        for (SimilarityIndex.OldPart part : parts) {
            if (part.file() == lastFile) {
                return part;
            }
        }
        return parts.get(0);
    }

    private void writeEntryKind(int kind, SimilarityIndex.OldPart source, int headerDifference) {
        structure.writeNumber(kind + (long) DeltaFormat.ENTRY_KINDS * sourceKind(source));
        structure.writeSigned(headerDifference);
        writeSource(source);
    }

    private int sourceKind(SimilarityIndex.OldPart source) {
        if (source == null) {
            return DeltaFormat.SOURCE_NONE;
        }
        if (source.file() != lastFile) {
            return DeltaFormat.SOURCE_OTHER_FILE;
        }
        return (source.part() == lastPart + 1) ? DeltaFormat.SOURCE_NEXT : DeltaFormat.SOURCE_SAME_FILE;
    }

    private void writeSource(SimilarityIndex.OldPart source) {
        if (source == null) {
            return;
        }
        if (source.file() != lastFile) {
            structure.writeNumber(use(source.file()));
            structure.writeNumber(source.part());
        } else if (source.part() != lastPart + 1) {
            structure.writeSigned(source.part() - (lastPart + 1L));
        }
        lastFile = source.file();
        lastPart = source.part();
    }

    /** Returns the number that an old file has in the delta. */
    private int use(int file) {
        return usedFiles.computeIfAbsent(file, key -> {
            usedPaths.add(oldPaths.get(file));
            return usedPaths.size() - 1;
        });
    }

    /** One way to generate a content, with what it takes in the delta. */
    private static final class Candidate {

        private final int kind;
        private final boolean isStored;
        private final SimilarityIndex.OldPart source;
        private final byte[] data;
        private final byte[] oldData;
        private final DeltaStreams streams = new DeltaStreams();
        private List<Copy> copies = List.of();
        private long size = -1;

        Candidate(int kind, boolean isStored, SimilarityIndex.OldPart source, byte[] data, byte[] oldData) {
            this.kind = kind;
            this.isStored = isStored;
            this.source = source;
            this.data = data;
            this.oldData = oldData;
        }

        /** Whether it takes a file as it is stored in the old package, which its installed file does not have. */
        boolean needsOldPackage() {
            return isStored && source != null && source.part() == 0;
        }

        long copiedBytes() {
            return copies.stream().mapToLong(Copy::length).sum();
        }

        /** Returns about how many bytes it takes in the delta. */
        long size() {
            if (size == -1) {
                size = streams.compressedSize();
            }
            return size;
        }
    }

    private static Candidate smaller(Candidate one, Candidate other) {
        if (one == null) {
            return other;
        }
        return (one.size() <= other.size()) ? one : other;
    }

    /**
     * Encodes a file or an entry with the method of the options.
     *
     * @param contentKind the kind for method B, which rebuilds the content
     * @param content its content
     * @param storedKind the kind for method A, which copies the stored bytes
     * @param stored its bytes as they are stored
     * @param level the level that the content is compressed with, 0 if it is
     * not compressed, or -1 if no level gives the stored bytes, so that method
     * B is not possible
     * @return the smallest result
     */
    private Candidate encodeSmallest(int contentKind, byte[] content, int storedKind, byte[] stored, int level)
            throws IOException {
        Candidate best = null;
        if (level != UNKNOWN_LEVEL && (options.method() != GenerationMethod.COPY || level == 0)) {
            best = encode(contentKind, false, content);
        }
        if (best == null || (options.method() != GenerationMethod.REBUILD && level != 0)) {
            Candidate copied = encode(storedKind, true, stored);
            // The installed files are to be enough as the old package, whenever that is possible
            if (best == null || !copied.needsOldPackage()) {
                best = smaller(best, copied);
            }
        }
        needsOldPackage |= best.needsOldPackage();
        return best;
    }

    /**
     * Encodes a content from each of the old parts that are similar to it.
     *
     * @param kind what is written in the structure of the delta
     * @param isStored whether the content is in the form that a zip file stores
     * it in, or decompressed. The old part is taken in the same form
     * @param data the content
     * @return the smallest result
     */
    private Candidate encode(int kind, boolean isStored, byte[] data) throws IOException {
        SimilarityIndex index = isStored ? oldStored : oldContents;
        Candidate best = null;
        for (SimilarityIndex.OldPart source : index.findSimilar(data)) {
            best = smaller(best, encode(new Candidate(kind, isStored, source, data, readOldPart(source, isStored))));
        }
        if (best == null) {
            best = encode(new Candidate(kind, isStored, null, data, new byte[0]));
        }

        // The weights of an AI model that was trained further can all differ, but each one only a little
        if (!isStored && hasCorrections() && best.copiedBytes() < data.length / 2) {
            for (SimilarityIndex.OldPart source : index.findSameLength(data.length)) {
                Candidate inPlace = new Candidate(kind, isStored, source, data, readOldPart(source, isStored));
                best = smaller(best, encode(inPlace, List.of(new Copy(0, 0, data.length))));
            }
        }
        return best;
    }

    private byte[] readOldPart(SimilarityIndex.OldPart part, boolean isStored) throws IOException {
        PackageFile file = old.open(oldPaths.get(part.file()));
        return (isStored ? file.storedPart(part.part()) : file.part(part.part())).readAll();
    }

    /** Whether the bytes of a copy can differ from the old ones, which VCDIFF cannot do. */
    private boolean hasCorrections() {
        return options.corrections() && options.encoding() != Encoding.VCDIFF;
    }

    private Candidate encode(Candidate candidate) {
        CopyFinder finder = new CopyFinder(candidate.oldData, options.shortestCopy());
        return encode(candidate, hasCorrections() ? finder.findCopies(candidate.data)
                : finder.findExactCopies(candidate.data));
    }

    private Candidate encode(Candidate candidate, List<Copy> copies) {
        candidate.copies = copies;
        if (options.encoding() == Encoding.VCDIFF) {
            VCDIFFEncoder.encode(candidate.oldData, candidate.data, copies, candidate.streams);
        } else {
            // For the predicted encoding, this only tells which candidate is the smallest
            NMFEncoder.encode(candidate.oldData, candidate.data, copies, candidate.streams);
        }
        return candidate;
    }

    /** Finds the level with which the NMF compression gives the bytes of the package, or -1 if none does. */
    private int findLevel(byte[] content, byte[] stored) {
        for (int n = 0; n <= 9; n++) {
            int level = (n == 0) ? lastLevel : n;
            if ((n == 0 || level != lastLevel) && compressesTo(content, level, stored)) {
                lastLevel = level;
                return level;
            }
        }
        return UNKNOWN_LEVEL;
    }

    private static boolean compressesTo(byte[] content, int level, byte[] expected) {
        Comparison comparison = new Comparison(expected);
        try (OutputStream out = Compression.NMF.compress(comparison, level)) {
            for (int position = 0; position < content.length && comparison.isSame; position += 65536) {
                out.write(content, position, Math.min(65536, content.length - position));
            }
        } catch (IOException ex) {
            throw new IllegalStateException("Comparing two arrays cannot fail", ex);
        }
        return comparison.isSame && comparison.position == expected.length;
    }

    /** Compares what is written to it with what it should be. */
    private static final class Comparison extends OutputStream {

        private final byte[] expected;
        private int position;
        private boolean isSame = true;

        Comparison(byte[] expected) {
            this.expected = expected;
        }

        @Override
        public void write(int b) {
            write(new byte[]{(byte) b}, 0, 1);
        }

        @Override
        public void write(byte[] b, int off, int len) {
            isSame = isSame && position + len <= expected.length
                    && Arrays.equals(b, off, off + len, expected, position, position + len);
            position += len;
        }
    }

    private static String sha256(Content content) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            content.copyTo(new DigestOutputStream(OutputStream.nullOutputStream(), digest));
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("Every Java platform has SHA-256", ex);
        }
    }
}
