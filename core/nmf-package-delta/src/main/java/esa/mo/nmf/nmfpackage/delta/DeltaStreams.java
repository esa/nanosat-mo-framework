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

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.Deflater;

/**
 * The streams of a delta while it is generated. Each stream holds one kind of
 * data, since data of the same kind compresses better together.
 */
final class DeltaStreams {

    /** What each file of the new package is generated from. */
    static final String STRUCTURE = "structure";
    /** The NMF encoding: how many bytes are added and copied, and from where. */
    static final String STEPS = "steps";
    /** The NMF encoding: the bytes that are not in the old package. */
    static final String NEW_BYTES = "new-bytes";
    /** The NMF encoding: how many copied bytes there are before each one that is corrected. */
    static final String CORRECTION_GAPS = "correction-gaps";
    /** The NMF encoding: what is added to each byte that is corrected. */
    static final String CORRECTION_VALUES = "correction-values";
    /** The predicted encoding: everything that the NMF encoding has in several streams. */
    static final String PREDICTED = "predicted";
    /** The VCDIFF encoding: one VCDIFF delta after the other. */
    static final String VCDIFF = "vcdiff";

    private final Map<String, DeltaOutput> streams = new LinkedHashMap<>();

    DeltaOutput get(String name) {
        return streams.computeIfAbsent(name, key -> new DeltaOutput());
    }

    Map<String, DeltaOutput> all() {
        return streams;
    }

    void add(DeltaStreams other) throws IOException {
        for (Map.Entry<String, DeltaOutput> stream : other.streams.entrySet()) {
            stream.getValue().writeTo(get(stream.getKey()));
        }
    }

    /** Returns about how many bytes the streams take in the delta, where they are compressed. */
    long compressedSize() {
        long size = 0;
        byte[] buffer = new byte[65536];
        for (DeltaOutput stream : streams.values()) {
            Deflater deflater = new Deflater(Deflater.BEST_COMPRESSION, true);
            deflater.setInput(stream.toByteArray());
            deflater.finish();
            while (!deflater.finished()) {
                size += deflater.deflate(buffer);
            }
            deflater.end();
        }
        return size;
    }
}
