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
package esa.mo.platform.impl.provider.softsim;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import esa.mo.nmf.mission.orekit.simulator.util.ImageLoader;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Random;
import javax.imageio.ImageIO;
import org.ccsds.moims.mo.platform.structures.PictureFormat;
import org.junit.Test;

/**
 * Tests the grayscale picture formats of the simulated camera.
 */
public class CameraSoftSimAdapterTest {

    private static final int WIDTH = ImageLoader.RESOLUTION_WIDTH;
    private static final int HEIGHT = 4;

    /** A raw frame of the simulated camera: two bytes per pixel, full width. */
    private static byte[] rawFrame() {
        byte[] frame = new byte[WIDTH * HEIGHT * 2];
        new Random(1205).nextBytes(frame);
        return frame;
    }

    /** The luminance of each pixel, from the RGB24 picture of the same frame. */
    private static byte[] expectedLuminance(byte[] frame) throws IOException {
        byte[] rgb = CameraSoftSimAdapter.convertImage(frame, PictureFormat.RGB24);
        byte[] luminance = new byte[rgb.length / 3];
        for (int i = 0; i < luminance.length; i++) {
            int r = rgb[i * 3] & 0xFF;
            int g = rgb[i * 3 + 1] & 0xFF;
            int b = rgb[i * 3 + 2] & 0xFF;
            luminance[i] = (byte) ((299 * r + 587 * g + 114 * b + 500) / 1000);
        }
        return luminance;
    }

    /**
     * The gray level of each pixel of a decoded picture, read from its raster:
     * getRGB would convert the levels from a linear gray space.
     */
    private static byte[] grayLevels(BufferedImage image) {
        int[] samples = image.getRaster().getSamples(0, 0, image.getWidth(), image.getHeight(), 0, (int[]) null);
        byte[] levels = new byte[samples.length];
        for (int i = 0; i < samples.length; i++) {
            levels[i] = (byte) samples[i];
        }
        return levels;
    }

    private static BufferedImage decode(byte[] file) throws IOException {
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(file));
        assertNotNull("The picture could not be decoded", image);
        assertEquals(WIDTH, image.getWidth());
        assertEquals(HEIGHT, image.getHeight());
        return image;
    }

    @Test
    public void testToGrayscaleUsesBt601Weights() {
        BufferedImage image = new BufferedImage(5, 1, BufferedImage.TYPE_INT_RGB);
        image.setRGB(0, 0, 0xFF0000);
        image.setRGB(1, 0, 0x00FF00);
        image.setRGB(2, 0, 0x0000FF);
        image.setRGB(3, 0, 0xFFFFFF);
        image.setRGB(4, 0, 0x808080);

        BufferedImage gray = CameraSoftSimAdapter.toGrayscale(image);

        assertEquals(BufferedImage.TYPE_BYTE_GRAY, gray.getType());
        int[] levels = gray.getRaster().getPixels(0, 0, 5, 1, (int[]) null);
        assertArrayEquals(new int[]{76, 150, 29, 255, 128}, levels);
    }

    @Test
    public void testGray8HasOneByteOfLuminancePerPixel() throws IOException {
        byte[] frame = rawFrame();

        byte[] gray = CameraSoftSimAdapter.convertImage(frame, PictureFormat.GRAY8);

        assertEquals(WIDTH * HEIGHT, gray.length);
        assertArrayEquals(expectedLuminance(frame), gray);
    }

    @Test
    public void testPngGrayIsLosslessGrayscale() throws IOException {
        byte[] frame = rawFrame();

        BufferedImage image = decode(CameraSoftSimAdapter.convertImage(frame, PictureFormat.PNGGRAY));

        assertEquals(1, image.getRaster().getNumBands());
        assertArrayEquals(expectedLuminance(frame), grayLevels(image));
    }

    @Test
    public void testBmpGrayIsLosslessGrayscale() throws IOException {
        byte[] frame = rawFrame();

        BufferedImage image = decode(CameraSoftSimAdapter.convertImage(frame, PictureFormat.BMPGRAY));

        assertEquals(1, image.getRaster().getNumBands());
        assertArrayEquals(expectedLuminance(frame), grayLevels(image));
    }

    @Test
    public void testJpgGrayHasOneChannel() throws IOException {
        byte[] frame = rawFrame();

        BufferedImage image = decode(CameraSoftSimAdapter.convertImage(frame, PictureFormat.JPGGRAY));

        assertEquals(1, image.getRaster().getNumBands());
    }
}
