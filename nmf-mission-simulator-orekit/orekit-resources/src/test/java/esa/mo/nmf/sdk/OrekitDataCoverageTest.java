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

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.fail;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Date;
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
