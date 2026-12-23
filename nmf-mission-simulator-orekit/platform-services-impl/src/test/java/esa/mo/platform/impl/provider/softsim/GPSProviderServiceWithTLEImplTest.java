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

import esa.mo.nmf.sdk.OrekitResources;
import org.ccsds.moims.mo.platform.structures.VectorD3D;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;
import org.orekit.data.DataContext;
import org.orekit.propagation.analytical.tle.TLE;
import org.orekit.time.AbsoluteDate;
import org.orekit.time.TimeScalesFactory;
import org.orekit.utils.Constants;

/**
 * Holds that the GPS service of the simulator propagates the TLE of the
 * spacecraft, as it does when the GNSS is off or has no fix. The adapter of
 * the service is only set after the service is constructed, so the TLE has to
 * be asked from the adapter that is set, not from one taken at construction.
 */
public class GPSProviderServiceWithTLEImplTest {

    /** The radius of the orbit of the TLE: 500 km above the equator, in metres. */
    private static final double RADIUS = Constants.WGS84_EARTH_EQUATORIAL_RADIUS + 500e3;

    @BeforeClass
    public static void loadOrekitData() {
        DataContext.getDefault().getDataProvidersManager().addProvider(OrekitResources.getOrekitData());
    }

    @Test
    public void thePositionIsPropagatedFromTheTLEOfTheAdapter() throws Exception {
        GPSProviderServiceWithTLEImpl service = new ServiceWithAdapter(new AdapterWithTLE(circularOrbitNow()));

        service.updateCurrentPositionAndVelocity(true);

        VectorD3D position = service.getLastKnownPositionAndVelocity(null).getPosition();
        double radius = Math.sqrt(position.getX() * position.getX()
                + position.getY() * position.getY() + position.getZ() * position.getZ());
        Assert.assertEquals("The distance from the centre of the Earth of a circular orbit at 500 km",
                RADIUS, radius, 30e3);
    }

    /** A circular orbit at 500 km, inclined at 97.4 degrees, with its epoch now. */
    private static TLE circularOrbitNow() {
        double meanMotion = Math.sqrt(Constants.WGS84_EARTH_MU / (RADIUS * RADIUS * RADIUS));
        return new TLE(99999, 'U', 26, 1, "A", 0, 1,
                new AbsoluteDate(new java.util.Date(), TimeScalesFactory.getUTC()),
                meanMotion, 0, 0, 0.0001, Math.toRadians(97.4), 0, 0, 0, 1, 0);
    }

    /** The service with its adapter set after it is constructed, as init sets it. */
    private static class ServiceWithAdapter extends GPSProviderServiceWithTLEImpl {
        ServiceWithAdapter(final GPSSoftSimAdapter gnss) {
            adapter = gnss;
        }
    }

    /** A simulated GNSS that only gives a TLE. */
    private static class AdapterWithTLE extends GPSSoftSimAdapter {
        private final TLE tle;

        AdapterWithTLE(final TLE tle) {
            super(null, null);
            this.tle = tle;
        }

        @Override
        public TLE getTLE() {
            return tle;
        }
    }
}
