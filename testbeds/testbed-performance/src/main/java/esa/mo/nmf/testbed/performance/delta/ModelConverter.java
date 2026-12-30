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
package esa.mo.nmf.testbed.performance.delta;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Converts a published AI model to the type of numbers that is used on board,
 * for {@link PackageDeltaBenchmark}.
 *
 * <pre>
 * &lt;model.safetensors&gt; &lt;float32|float16|int8&gt; &lt;output file&gt; [&lt;other model.safetensors&gt; &lt;prefix&gt;]
 * </pre>
 *
 * The output file has the layers in the order of their names. For int8, the
 * weights of each channel are divided by a scale of their own, as usual for on
 * board models, and the layers with one dimension stay in float32. With the
 * last two arguments, the layers whose name starts with the prefix are the ones
 * of the other model, as if only these had been trained again.
 */
public final class ModelConverter {

    /** A layer in the header of a file, for example: "a.b":{"dtype":"F32","shape":[2,3],"data_offsets":[0,24]}. */
    private static final Pattern LAYER = Pattern.compile("\"([^\"]+)\":\\{\"dtype\":\"(\\w+)\","
            + "\"shape\":\\[([\\d,]*)\\],\"data_offsets\":\\[(\\d+),(\\d+)\\]\\}");

    /** The largest value of a weight in int8. */
    private static final int LARGEST = 127;

    private ModelConverter() {
    }

    /** The type of the numbers in the output file. */
    private enum Type {
        FLOAT32, FLOAT16, INT8
    }

    /** A layer of a model, as it is in its file. */
    private record Layer(String type, int[] shape, ByteBuffer content) {

    }

    /**
     * Converts a model.
     *
     * @param args the arguments
     * @throws IOException on a problem with a file
     */
    public static void main(String[] args) throws IOException {
        if (args.length != 3 && args.length != 5) {
            System.out.println("<model.safetensors> <float32|float16|int8> <output file> "
                    + "[<other model.safetensors> <prefix>]");
            return;
        }
        SortedMap<String, Layer> layers = read(Path.of(args[0]));
        if (args.length == 5) {
            layers.keySet().removeIf(name -> name.startsWith(args[4]));
            for (Map.Entry<String, Layer> other : read(Path.of(args[3])).entrySet()) {
                if (other.getKey().startsWith(args[4])) {
                    layers.put(other.getKey(), other.getValue());
                }
            }
        }
        write(layers, Type.valueOf(args[1].toUpperCase(Locale.ROOT)), Path.of(args[2]));
    }

    private static SortedMap<String, Layer> read(Path file) throws IOException {
        ByteBuffer model = ByteBuffer.wrap(Files.readAllBytes(file)).order(ByteOrder.LITTLE_ENDIAN);
        byte[] header = new byte[Math.toIntExact(model.getLong())];
        model.get(header);
        SortedMap<String, Layer> layers = new TreeMap<>();
        Matcher matcher = LAYER.matcher(new String(header, StandardCharsets.UTF_8));
        while (matcher.find()) {
            int[] shape = matcher.group(3).isEmpty() ? new int[0]
                    : Arrays.stream(matcher.group(3).split(",")).mapToInt(Integer::parseInt).toArray();
            int from = Integer.parseInt(matcher.group(4));
            int to = Integer.parseInt(matcher.group(5));
            layers.put(matcher.group(1), new Layer(matcher.group(2), shape,
                    model.slice(model.position() + from, to - from).order(ByteOrder.LITTLE_ENDIAN)));
        }
        return layers;
    }

    private static void write(SortedMap<String, Layer> layers, Type type, Path file) throws IOException {
        try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(file))) {
            for (Map.Entry<String, Layer> entry : layers.entrySet()) {
                Layer layer = entry.getValue();
                out.write((entry.getKey() + " " + Arrays.toString(layer.shape()) + "\n")
                        .getBytes(StandardCharsets.UTF_8));
                if (!layer.type().startsWith("F")) { // Not weights, but for example a counter
                    byte[] content = new byte[layer.content().remaining()];
                    layer.content().get(content);
                    out.write(content);
                } else if (type == Type.INT8 && layer.shape().length >= 2) {
                    writeInt8(readWeights(layer), layer.shape()[0], out);
                } else {
                    writeFloats(readWeights(layer), type == Type.FLOAT16, out);
                }
            }
        }
    }

    private static float[] readWeights(Layer layer) {
        boolean isFloat16 = layer.type().equals("F16");
        float[] weights = new float[layer.content().remaining() / (isFloat16 ? Short.BYTES : Float.BYTES)];
        for (int n = 0; n < weights.length; n++) {
            weights[n] = isFloat16 ? Float.float16ToFloat(layer.content().getShort()) : layer.content().getFloat();
        }
        return weights;
    }

    private static void writeFloats(float[] weights, boolean isFloat16, OutputStream out) throws IOException {
        ByteBuffer content = ByteBuffer.allocate(weights.length * (isFloat16 ? Short.BYTES : Float.BYTES))
                .order(ByteOrder.LITTLE_ENDIAN);
        for (float weight : weights) {
            if (isFloat16) {
                content.putShort(Float.floatToFloat16(weight));
            } else {
                content.putFloat(weight);
            }
        }
        out.write(content.array());
    }

    /** Writes the weights of all channels, followed by the scale of each one. */
    private static void writeInt8(float[] weights, int channels, OutputStream out) throws IOException {
        int size = weights.length / channels;
        float[] scales = new float[channels];
        byte[] content = new byte[weights.length];
        for (int channel = 0; channel < channels; channel++) {
            float largest = 0;
            for (int n = channel * size; n < (channel + 1) * size; n++) {
                largest = Math.max(largest, Math.abs(weights[n]));
            }
            scales[channel] = (largest == 0) ? 1 : largest / LARGEST;
            for (int n = channel * size; n < (channel + 1) * size; n++) {
                content[n] = (byte) Math.round(weights[n] / scales[channel]);
            }
        }
        out.write(content);
        writeFloats(scales, false, out);
    }
}
