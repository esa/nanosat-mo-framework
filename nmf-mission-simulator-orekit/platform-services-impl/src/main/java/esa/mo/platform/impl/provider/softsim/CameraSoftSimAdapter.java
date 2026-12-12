/* ----------------------------------------------------------------------------
 * Copyright (C) 2021      European Space Agency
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

import esa.mo.platform.impl.provider.gen.CameraAdapterInterface;
import esa.mo.platform.impl.provider.gen.PowerControlAdapterInterface;
import esa.mo.nmf.mission.orekit.simulator.util.ImageLoader;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import javax.imageio.ImageIO;
import esa.mo.nmf.mission.orekit.simulator.main.ESASimulator;
import org.ccsds.moims.mo.mal.MALException;
import org.ccsds.moims.mo.mal.structures.Blob;
import org.ccsds.moims.mo.mal.structures.Duration;
import org.ccsds.moims.mo.mal.structures.Time;
import org.ccsds.moims.mo.mal.structures.UInteger;
import org.ccsds.moims.mo.platform.structures.*;

/**
 *
 * @author Cesar Coelho
 */
public class CameraSoftSimAdapter implements CameraAdapterInterface, SimulatorAdapter {

    private final static Duration MINIMUM_DURATION = new Duration(10); // 10 seconds for now...
    private final static int IMAGE_WIDTH = 2048;
    private final static int IMAGE_HEIGHT = 1944;
    private final static int PREVIEW_WIDTH = 600;
    private final static int PREVIEW_HEIGHT = 600;
    private final ESASimulator instrumentsSimulator;
    private final PictureFormatList supportedFormats = new PictureFormatList();
    private PowerControlAdapterInterface pcAdapter;

    public CameraSoftSimAdapter(ESASimulator instrumentsSimulator, PowerControlAdapterInterface pcAdapter) {
        supportedFormats.add(PictureFormat.RAW);
        supportedFormats.add(PictureFormat.RGB24);
        supportedFormats.add(PictureFormat.BMP);
        supportedFormats.add(PictureFormat.PNG);
        supportedFormats.add(PictureFormat.JPG);
        supportedFormats.add(PictureFormat.GRAY8);
        supportedFormats.add(PictureFormat.BMPGRAY);
        supportedFormats.add(PictureFormat.PNGGRAY);
        supportedFormats.add(PictureFormat.JPGGRAY);
        this.instrumentsSimulator = instrumentsSimulator;
        this.pcAdapter = pcAdapter;
    }

    @Override
    public String getExtraInfo() {
        return "NMF Satellite Simulator - Camera Adapter";
    }

    @Override
    public PixelResolutionList getAvailableResolutions() {
        PixelResolutionList availableResolutions = new PixelResolutionList();
        // Only one:
        availableResolutions.add(new PixelResolution(new UInteger(IMAGE_WIDTH), new UInteger(IMAGE_HEIGHT)));

        // Insert the Available Resolutions
        return availableResolutions;
    }

    @Override
    public synchronized Picture getPicturePreview() {
        final PixelResolution resolution = new PixelResolution(
                new UInteger(PREVIEW_WIDTH), new UInteger(PREVIEW_HEIGHT));
        final Duration exposureTime = new Duration(0.1);
        final Time timestamp = Time.now();
        final byte[] data = instrumentsSimulator.getpCamera().takePicture(
                (int) resolution.getWidth().getValue(),
                (int) resolution.getHeight().getValue());

        CameraSettings pictureSettings = new CameraSettings(resolution,
                PictureFormat.RAW, exposureTime, null, null, null);
        return new Picture(timestamp, pictureSettings, new Blob(data));
    }

    @Override
    public synchronized Picture takePicture(final CameraSettings settings) throws IOException {
        // Get a picture from the simulator...
        final Time timestamp = Time.now();
        byte[] data = instrumentsSimulator.getpCamera().takePicture(
                (int) settings.getResolution().getWidth().getValue(),
                (int) settings.getResolution().getHeight().getValue());

        if (settings.getFormat() != PictureFormat.RAW) {
            data = convertImage(data, settings.getFormat());
        }

        CameraSettings pictureSettings = new CameraSettings(
                settings.getResolution(),
                settings.getFormat(),
                settings.getExposureTime(),
                settings.getGainRed(),
                settings.getGainGreen(),
                settings.getGainBlue());
        return new Picture(timestamp, pictureSettings, new Blob(data));
    }

    @Override
    public Picture takeAutoExposedPicture(CameraSettings settings) throws IOException, MALException {
        return takePicture(settings);
    }

    @Override
    public Duration getMinimumPeriod() {
        return MINIMUM_DURATION;
    }

    /**
     * Converts a raw frame of the simulated camera into the given format.
     *
     * @param rawImage the raw frame, two bytes per pixel, full width.
     * @param targetFormat the format to convert into, other than RAW.
     * @return the picture in the given format.
     * @throws IOException if the format is not supported or the conversion fails.
     */
    static byte[] convertImage(byte[] rawImage, final PictureFormat targetFormat) throws IOException {
        // The camera hands back as much of a full width frame as the asked for
        // resolution amounts to, so the height follows from how much arrived
        // rather than from what was asked for.
        final int width = ImageLoader.RESOLUTION_WIDTH;
        final int height = rawImage.length / 2 / width;
        BufferedImage image = ImageLoader.debayer(rawImage, width, height);
        byte[] ret = null;

        ByteArrayOutputStream stream = new ByteArrayOutputStream();

        if (targetFormat.equals(PictureFormat.GRAY8)) {
            ret = ((DataBufferByte) toGrayscale(image).getRaster().getDataBuffer()).getData();
        } else if (targetFormat.equals(PictureFormat.BMPGRAY)) {
            ImageIO.write(toGrayscale(image), "BMP", stream);
            ret = stream.toByteArray();
        } else if (targetFormat.equals(PictureFormat.PNGGRAY)) {
            ImageIO.write(toGrayscale(image), "PNG", stream);
            ret = stream.toByteArray();
        } else if (targetFormat.equals(PictureFormat.JPGGRAY)) {
            ImageIO.write(toGrayscale(image), "JPEG", stream);
            ret = stream.toByteArray();
        } else if (targetFormat.equals(PictureFormat.RGB24)) {
            int w = image.getWidth();
            int h = image.getHeight();
            int[] rgba = image.getRGB(0, 0, w, h, null, 0, w);
            ret = new byte[rgba.length * 3];
            for (int i = 0; i < rgba.length; ++i) {
                final int pixelval = rgba[i];
                ret[i * 3 + 0] = (byte) ((pixelval >> 16) & 0xFF); // R
                ret[i * 3 + 1] = (byte) ((pixelval >> 8) & 0xFF);  // G
                ret[i * 3 + 2] = (byte) ((pixelval) & 0xFF);       // B
                // Ignore Alpha channel
            }
        } else if (targetFormat.equals(PictureFormat.BMP)) {
            ImageIO.write(image, "BMP", stream);
            ret = stream.toByteArray();
            stream.close();
        } else if (targetFormat.equals(PictureFormat.PNG)) {
            ImageIO.write(image, "PNG", stream);
            ret = stream.toByteArray();
            stream.close();
        } else if (targetFormat.equals(PictureFormat.JPG)) {
            ImageIO.write(image, "JPEG", stream);
            ret = stream.toByteArray();
            stream.close();
        } else {
            throw new IOException("Something went wrong! The Image could not be converted into the selected format.");
        }
        return ret;
    }

    /**
     * Converts a colour picture into an 8-bit grayscale picture. The luminance
     * of each pixel is computed from its sRGB values with the ITU-R BT.601
     * weights. The colour space conversion of Java 2D is not used: it converts
     * into a linear gray space and darkens the picture.
     *
     * @param image the colour picture.
     * @return the grayscale picture, one byte per pixel.
     */
    static BufferedImage toGrayscale(final BufferedImage image) {
        final int w = image.getWidth();
        final int h = image.getHeight();
        final int[] rgb = image.getRGB(0, 0, w, h, null, 0, w);
        final BufferedImage gray = new BufferedImage(w, h, BufferedImage.TYPE_BYTE_GRAY);
        final byte[] luminance = ((DataBufferByte) gray.getRaster().getDataBuffer()).getData();
        for (int i = 0; i < rgb.length; i++) {
            final int r = (rgb[i] >> 16) & 0xFF;
            final int g = (rgb[i] >> 8) & 0xFF;
            final int b = rgb[i] & 0xFF;
            luminance[i] = (byte) ((299 * r + 587 * g + 114 * b + 500) / 1000);
        }
        return gray;
    }

    @Override
    public PictureFormatList getAvailableFormats() {
        return supportedFormats;
    }

    @Override
    public boolean isUnitAvailable() {
        return pcAdapter.isDeviceEnabled(DeviceType.CAMERA);
    }

  @Override
  public boolean hasFixedResolutions()
  {
    return true;
  }
}
