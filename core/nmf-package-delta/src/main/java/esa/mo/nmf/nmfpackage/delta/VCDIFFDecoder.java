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
import java.io.OutputStream;
import java.util.Arrays;

/**
 * Builds a new content from an old one and a VCDIFF delta (RFC 3284). It reads
 * any delta with the default code table and without secondary compression,
 * except one that copies from an earlier window of the new content, which would
 * have to stay reachable. One window is held in memory at a time.
 */
final class VCDIFFDecoder implements ContentDecoder {

    /** The largest window and the largest section that are held in memory. */
    private static final int LARGEST = 1 << 26;

    private final DeltaInput in;

    VCDIFFDecoder(DeltaSource delta) throws IOException {
        this.in = new DeltaInput(delta.open(DeltaStreams.VCDIFF), DeltaStreams.VCDIFF);
    }

    @Override
    public void decode(Content old, long newLength, OutputStream out) throws IOException {
        if (!Arrays.equals(VCDIFFFormat.MAGIC, in.readBytes(VCDIFFFormat.MAGIC.length))) {
            throw new IOException("The delta is not valid: a VCDIFF delta does not start as it should");
        }
        if (in.readByte() != 0) {
            throw new IOException("The VCDIFF delta has secondary compression or a code table of its own,"
                    + " which are not supported");
        }
        long written = 0;
        while (written < newLength) {
            byte[] window = decodeWindow(old, newLength - written);
            out.write(window);
            written += window.length;
        }
    }

    private byte[] decodeWindow(Content old, long mostBytes) throws IOException {
        int indicator = in.readByte();
        Content source = Content.of(new byte[0]);
        if (indicator == VCDIFFFormat.WINDOW_HAS_SOURCE) {
            long length = readInteger(old.length(), "the length of the source segment");
            long start = readInteger(old.length() - length, "the start of the source segment");
            source = old.part(start, length);
        } else if (indicator != 0) {
            throw new IOException("The VCDIFF delta has a window of a kind that is not supported: " + indicator);
        }

        readInteger(Long.MAX_VALUE, "the length of the window");
        int targetLength = (int) readInteger(Math.min(mostBytes, LARGEST), "the length of the new window");
        if (in.readByte() != 0) {
            throw new IOException("The VCDIFF delta has compressed sections, which are not supported");
        }
        int dataLength = (int) readInteger(targetLength, "the length of the new bytes");
        int instructionsLength = (int) readInteger(LARGEST, "the length of the instructions");
        int addressesLength = (int) readInteger(LARGEST, "the length of the addresses");
        Section data = new Section(in.readBytes(dataLength));
        Section instructions = new Section(in.readBytes(instructionsLength));
        Section addresses = new Section(in.readBytes(addressesLength));

        byte[] target = new byte[targetLength];
        VCDIFFFormat.AddressCache cache = new VCDIFFFormat.AddressCache();
        int position = 0;
        while (instructions.hasMore()) {
            VCDIFFFormat.Code code = VCDIFFFormat.CODES[instructions.readByte()];
            position = run(code.type(), code.size(), code.mode(), position, target, source,
                    data, instructions, addresses, cache);
            position = run(code.secondType(), code.secondSize(), code.secondMode(), position, target, source,
                    data, instructions, addresses, cache);
        }
        if (position != targetLength) {
            throw new IOException("The delta is not valid: a VCDIFF window has " + position
                    + " bytes instead of " + targetLength);
        }
        return target;
    }

    private static int run(int type, int codeSize, int mode, int position, byte[] target, Content source,
            Section data, Section instructions, Section addresses, VCDIFFFormat.AddressCache cache)
            throws IOException {
        if (type == VCDIFFFormat.NOOP) {
            return position;
        }
        long size = (codeSize != 0) ? codeSize : instructions.readInteger();
        if (size < 0 || size > target.length - position) {
            throw new IOException("The delta is not valid: a VCDIFF instruction goes past the end of its window");
        }
        int length = (int) size;

        if (type == VCDIFFFormat.ADD) {
            data.read(target, position, length);
        } else if (type == VCDIFFFormat.RUN) {
            Arrays.fill(target, position, position + length, (byte) data.readByte());
        } else {
            long here = source.length() + position;
            long address = readAddress(mode, here, addresses, cache);
            if (address < 0 || address >= here) {
                throw new IOException("The delta is not valid: a VCDIFF copy is from outside its window");
            }
            int fromSource = (int) Math.min(length, Math.max(source.length() - address, 0));
            if (fromSource > 0) {
                source.read(address, target, position, fromSource);
            }
            // The rest is from the window itself, and may include bytes that this copy writes
            for (int n = fromSource; n < length; n++) {
                target[position + n] = target[(int) (address + n - source.length())];
            }
        }
        return position + length;
    }

    private static long readAddress(int mode, long here, Section addresses, VCDIFFFormat.AddressCache cache)
            throws IOException {
        long address;
        if (mode == VCDIFFFormat.MODE_SELF) {
            address = addresses.readInteger();
        } else if (mode == VCDIFFFormat.MODE_HERE) {
            address = here - addresses.readInteger();
        } else if (mode < VCDIFFFormat.FIRST_SAME_MODE) {
            address = cache.near[mode - VCDIFFFormat.FIRST_NEAR_MODE] + addresses.readInteger();
        } else {
            address = cache.same[(mode - VCDIFFFormat.FIRST_SAME_MODE) * 256 + addresses.readByte()];
        }
        if (address >= 0) {
            cache.add(address);
        }
        return address;
    }

    private long readInteger(long limit, String what) throws IOException {
        long value = 0;
        for (int n = 0; n < 9; n++) {
            int next = in.readByte();
            value = value << 7 | next & 0x7F;
            if ((next & 0x80) == 0) {
                if (value > limit) {
                    break;
                }
                return value;
            }
        }
        throw new IOException("The VCDIFF delta is not valid, or needs too much memory: " + what
                + " can be at most " + limit);
    }

    @Override
    public void close() throws IOException {
        in.close();
    }

    /** One section of a window. */
    private static final class Section {

        private final byte[] bytes;
        private int position;

        Section(byte[] bytes) {
            this.bytes = bytes;
        }

        boolean hasMore() {
            return position < bytes.length;
        }

        int readByte() throws IOException {
            if (position == bytes.length) {
                throw new IOException("The delta is not valid: a VCDIFF section ends too early");
            }
            return bytes[position++] & 0xFF;
        }

        void read(byte[] target, int offset, int length) throws IOException {
            if (length > bytes.length - position) {
                throw new IOException("The delta is not valid: a VCDIFF section ends too early");
            }
            System.arraycopy(bytes, position, target, offset, length);
            position += length;
        }

        long readInteger() throws IOException {
            long value = 0;
            for (int n = 0; n < 9; n++) {
                int next = readByte();
                value = value << 7 | next & 0x7F;
                if ((next & 0x80) == 0) {
                    return value;
                }
            }
            throw new IOException("The delta is not valid: a VCDIFF number is too long");
        }
    }
}
