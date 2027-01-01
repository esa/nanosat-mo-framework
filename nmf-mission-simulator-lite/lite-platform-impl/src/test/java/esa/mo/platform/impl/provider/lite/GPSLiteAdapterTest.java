/* ----------------------------------------------------------------------------
 * Copyright (C) 2027      European Space Agency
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
package esa.mo.platform.impl.provider.lite;

import esa.mo.mal.encoder.binary.base.BinaryTimeHandler;
import esa.mo.mal.encoder.binary.fixed.FixedBinaryEncoder;
import esa.mo.nmf.mission.lite.simulator.InstrumentsSimulator;
import java.io.ByteArrayOutputStream;
import org.ccsds.moims.mo.mal.MALException;
import org.ccsds.moims.mo.platform.structures.Position;
import org.ccsds.moims.mo.platform.structures.PositionSourceType;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

/**
 * Tests the GPS of the lite simulator.
 */
public class GPSLiteAdapterTest {

    private final GPSLiteAdapter gps = new GPSLiteAdapter(new InstrumentsSimulator());

    /**
     * The position must be complete: if a mandatory field is missing, the
     * response to getPosition cannot be encoded and never reaches the consumer.
     *
     * @throws MALException if the position cannot be encoded
     */
    @Test
    public void positionCanBeSentToAConsumer() throws MALException {
        Position position = gps.getCurrentPosition();
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        position.encode(new FixedBinaryEncoder(output, new BinaryTimeHandler(), false));

        assertTrue("The position was not encoded", output.size() > 0);
        assertEquals(PositionSourceType.GNSS, position.getExtraDetails().getPositionSource());
    }

    /**
     * The altitude is in metres, as the Platform services define it.
     */
    @Test
    public void altitudeIsInMetres() {
        float altitude = gps.getCurrentPosition().getAltitude();
        assertTrue("Not the altitude of a low Earth orbit in metres: " + altitude,
                altitude > 200_000 && altitude < 2_000_000);
    }
}
