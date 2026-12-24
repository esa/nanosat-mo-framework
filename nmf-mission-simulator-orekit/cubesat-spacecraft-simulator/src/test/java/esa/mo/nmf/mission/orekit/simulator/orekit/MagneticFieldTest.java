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
package esa.mo.nmf.mission.orekit.simulator.orekit;

import esa.mo.nmf.sdk.OrekitResources;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;
import org.orekit.bodies.GeodeticPoint;
import org.orekit.data.DataContext;
import org.orekit.models.earth.GeoMagneticField;
import org.orekit.models.earth.GeoMagneticFieldFactory;

/**
 * Holds the units of the simulated magnetic field: the IGRF model of Orekit
 * takes the altitude in metres and gives the field in nT, and the simulated
 * magnetometer gives it in µT, as the iADCS-100 does in its sensor telemetry.
 * The field at 0 degrees latitude and longitude is about 32 000 nT on the
 * ground and, like a dipole, about a fifth weaker 500 km up.
 */
public class MagneticFieldTest {

    private static GeoMagneticField igrf;

    @BeforeClass
    public static void loadTheModel() {
        DataContext.getDefault().getDataProvidersManager().addProvider(OrekitResources.getOrekitData());
        igrf = GeoMagneticFieldFactory.getIGRF(2026.0);
    }

    @Test
    public void theFieldIsInNanoTesla() {
        double onTheGround = norm(OrekitCore.fieldInNanoTesla(igrf, new GeodeticPoint(0, 0, 0)));

        Assert.assertTrue("The field on the ground, in nT: " + onTheGround,
                onTheGround > 25_000 && onTheGround < 40_000);
    }

    @Test
    public void theAltitudeIsInMetres() {
        double onTheGround = norm(OrekitCore.fieldInNanoTesla(igrf, new GeodeticPoint(0, 0, 0)));
        double inOrbit = norm(OrekitCore.fieldInNanoTesla(igrf, new GeodeticPoint(0, 0, 500e3)));

        double ratio = inOrbit / onTheGround;
        Assert.assertTrue("The field 500 km up is about a fifth weaker: ratio " + ratio,
                ratio > 0.7 && ratio < 0.85);
    }

    @Test
    public void theMagnetometerGivesMicroTesla() {
        Assert.assertArrayEquals(new double[]{24.15, -3.0, 0.001},
                OrekitCore.toMicroTesla(new double[]{24_150, -3_000, 1}), 1e-9);
    }

    private static double norm(final double[] v) {
        return Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
    }
}
