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
package esa.mo.nmf.sdk;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.fail;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Date;
import org.hipparchus.geometry.euclidean.threed.Vector3D;
import org.junit.Test;
import org.orekit.bodies.CelestialBody;
import org.orekit.data.LazyLoadedDataContext;
import org.orekit.errors.OrekitException;
import org.orekit.errors.OrekitIllegalStateException;
import org.orekit.models.earth.GeoMagneticField;
import org.orekit.time.AbsoluteDate;

/**
 * Guards the date range of the Orekit data that NMF ships. The simulators
 * start at the current date, point the spacecraft at the Sun and compute the
 * Earth's magnetic field, so they cannot start once the data no longer covers
 * the date: in 2025 the simulated Supervisor failed with "no cached entries"
 * because the JPL ephemeris shipped then ended on 2024-12-12 (old NMF issue
 * #1211).
 */
public class OrekitDataCoverageTest {

    /**
     * How long the shipped ephemeris must still cover, from today. It leaves
     * years to replace the data before any simulator stops starting.
     */
    private static final int YEARS_AHEAD = 10;

    private static final double SECONDS_PER_YEAR = 365.25 * 86400;

    @Test
    public void theEphemerisCoversTheComingYears() {
        final LazyLoadedDataContext context = new LazyLoadedDataContext();
        context.getDataProvidersManager().addProvider(OrekitResources.getOrekitData());

        final AbsoluteDate today = new AbsoluteDate(new Date(), context.getTimeScales().getUTC());
        assertSunIsKnown(context, today);
        assertSunIsKnown(context, today.shiftedBy(YEARS_AHEAD * SECONDS_PER_YEAR));
    }

    /**
     * The Sun's position in GCRF, in metres, at dates across the range of the
     * shipped ephemeris, as the full DE-440 file (1990 to 2150) gives it. The
     * file shipped is a cut of it, so it must give the same positions.
     */
    private static final Object[][] SUN_POSITIONS = {
        {"2015-01-01T00:00:00", 2.560794699428685E10, -1.3290378493257834E11, -5.7615989790362976E10},
        {"2022-06-21T12:00:00", 5.163399228072958E8, 1.3948465108489362E11, 6.046533548171377E10},
        {"2036-03-20T06:00:00", 1.4897971231460645E11, -6.97272021490482E8, -3.02950277786562E8},
        {"2049-12-31T23:00:00", 2.5567546422505978E10, -1.3292053377805835E11, -5.761016716750207E10}};

    @Test
    public void theSunIsWhereTheFullEphemerisPutsIt() {
        final LazyLoadedDataContext context = new LazyLoadedDataContext();
        context.getDataProvidersManager().addProvider(OrekitResources.getOrekitData());

        for (Object[] expected : SUN_POSITIONS) {
            final AbsoluteDate date = new AbsoluteDate((String) expected[0], context.getTimeScales().getUTC());
            final Vector3D position = context.getCelestialBodies().getSun()
                    .getPVCoordinates(date, context.getFrames().getGCRF()).getPosition();
            assertEquals("Sun x on " + expected[0], (double) expected[1], position.getX(), 1.0);
            assertEquals("Sun y on " + expected[0], (double) expected[2], position.getY(), 1.0);
            assertEquals("Sun z on " + expected[0], (double) expected[3], position.getZ(), 1.0);
        }
    }

    /**
     * Each IGRF model of the magnetic field is valid for 5 years, and Orekit
     * refuses the years after it. The next model is only published shortly
     * before the current one ends, so the check cannot look years ahead: it
     * fails from the day the simulators would stop starting, when a newer
     * model must be in orekit-data.zip.
     */
    @Test
    public void theMagneticFieldModelCoversToday() {
        final LazyLoadedDataContext context = new LazyLoadedDataContext();
        context.getDataProvidersManager().addProvider(OrekitResources.getOrekitData());

        final LocalDate today = LocalDate.now(ZoneOffset.UTC);
        final double year = GeoMagneticField.getDecimalYear(today.getDayOfMonth(),
                today.getMonthValue(), today.getYear());
        try {
            assertNotNull(context.getGeoMagneticFields().getIGRF(year));
        } catch (OrekitException ex) {
            fail("The Orekit data has no IGRF magnetic field model for " + year
                    + ": put the newest IGRF.COF in orekit-data.zip (" + ex.getMessage() + ")");
        }
    }

    /**
     * Asserts that the Sun's position can be computed at a date, as the
     * simulators compute it when they start.
     */
    private static void assertSunIsKnown(final LazyLoadedDataContext context, final AbsoluteDate date) {
        final CelestialBody sun = context.getCelestialBodies().getSun();
        try {
            assertNotNull(sun.getPVCoordinates(date, context.getFrames().getGCRF()));
        } catch (OrekitIllegalStateException ex) {
            fail("The Orekit data has no ephemeris for " + date + ": replace orekit-data.zip ("
                    + ex.getMessage() + ")");
        } catch (OrekitException ex) {
            fail("The Orekit data has no ephemeris for " + date + ": replace orekit-data.zip ("
                    + ex.getMessage() + ")");
        }
    }
}
