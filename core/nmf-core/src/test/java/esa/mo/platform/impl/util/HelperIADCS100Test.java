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
package esa.mo.platform.impl.util;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.ccsds.moims.mo.mal.structures.FloatList;
import org.ccsds.moims.mo.platform.structures.VectorF3D;
import org.junit.Assert;
import org.junit.Test;

/**
 * The iADCS-100 gives the speeds of its reaction wheels in rpm, the dipole
 * moments of its magnetorquers in mA*m^2 and the magnetic field in µT, and the
 * Autonomous ADCS service in rad/s (WheelsSpeed.rotationalSpeed), A*m^2
 * (mtqDipoleMoment) and T (magneticField), as the real iADCS of OPS-SAT did
 * through its own API. Holds that the values read from the actuator and the
 * sensor telemetry are converted. The frame is built from the byte
 * numbers that the device documents for GetActuatorTelemetry, not from the
 * offsets of the helper, so that a wrong offset fails as well.
 */
public class HelperIADCS100Test {

    /** The size of the actuator telemetry, in bytes. */
    private static final int ACTUATOR_TM_SIZE = 21;
    /** Where the device puts the I16 current speeds of the wheels X, Y and Z [rpm]. */
    private static final int[] CURRENT_SPEED = {0, 5, 10};
    /** Where the device puts the I16 last target values of the wheels X, Y and Z. */
    private static final int[] LAST_TARGET = {2, 7, 12};
    /** Where the device puts the I16 magnetorquer targets X, Y and Z [mA m^2]. */
    private static final int[] MTQ_TARGET = {15, 17, 19};
    private static final float TOLERANCE = 1e-3f;
    /** The size of the sensor telemetry, in bytes. */
    private static final int SENSOR_TM_SIZE = 74;
    /** Where the device puts the F32 magnetic field X, Y and Z [uT]. */
    private static final int[] MAGNETIC_FIELD = {0, 4, 8};

    @Test
    public void theCurrentWheelSpeedsAreInRadiansPerSecond() {
        byte[] tm = actuatorTelemetry(CURRENT_SPEED, (short) 3000, (short) -10000, (short) 0);

        FloatList speeds = HelperIADCS100.getCurrentWheelSpeedFromActuatorTM(tm).getRotationalSpeed();

        Assert.assertEquals("The iADCS-100 has three reaction wheels", 3, speeds.size());
        Assert.assertEquals("3000 rpm is 100 pi rad/s", 314.159f, speeds.get(0), TOLERANCE);
        Assert.assertEquals("-10000 rpm is -1047.198 rad/s", -1047.198f, speeds.get(1), TOLERANCE);
        Assert.assertEquals(0f, speeds.get(2), 0f);
    }

    @Test
    public void theTargetWheelSpeedsAreInRadiansPerSecond() {
        byte[] tm = actuatorTelemetry(LAST_TARGET, (short) 60, (short) -60, (short) 600);

        FloatList speeds = HelperIADCS100.getTargetWheelSpeedFromActuatorTM(tm).getRotationalSpeed();

        Assert.assertEquals("60 rpm is 2 pi rad/s", 6.283f, speeds.get(0), TOLERANCE);
        Assert.assertEquals(-6.283f, speeds.get(1), TOLERANCE);
        Assert.assertEquals(62.832f, speeds.get(2), TOLERANCE);
    }

    @Test
    public void theMaximumSpeedOfTheServiceIsTenThousandRpm() {
        // The Autonomous ADCS service refuses a maximum speed above 1047.197551 rad/s (10 000 rpm)
        byte[] tm = actuatorTelemetry(CURRENT_SPEED, (short) 10000, (short) 0, (short) 0);
        Assert.assertEquals(1047.197551f,
                HelperIADCS100.getCurrentWheelSpeedFromActuatorTM(tm).getRotationalSpeed().get(0), TOLERANCE);
    }

    @Test
    public void theMagnetorquerDipoleMomentsAreInAmpereSquareMetres() {
        byte[] tm = actuatorTelemetry(MTQ_TARGET, (short) 200, (short) -150, (short) 1);

        VectorF3D dipole = HelperIADCS100.getMTQFromActuatorTM(tm);

        Assert.assertEquals("200 mA m^2 is 0.2 A m^2", 0.2f, dipole.getX(), 1e-6f);
        Assert.assertEquals(-0.15f, dipole.getY(), 1e-6f);
        Assert.assertEquals(0.001f, dipole.getZ(), 1e-6f);
    }

    @Test
    public void theMagneticFieldIsInTesla() {
        ByteBuffer tm = ByteBuffer.allocate(SENSOR_TM_SIZE).order(ByteOrder.BIG_ENDIAN);
        tm.putFloat(MAGNETIC_FIELD[0], 24.15f);
        tm.putFloat(MAGNETIC_FIELD[1], -3.5f);
        tm.putFloat(MAGNETIC_FIELD[2], 40f);

        VectorF3D field = HelperIADCS100.getMagneticFieldFromSensorTM(tm.array());

        Assert.assertEquals("24.15 uT is 2.415e-5 T", 24.15e-6f, field.getX(), 1e-10f);
        Assert.assertEquals(-3.5e-6f, field.getY(), 1e-10f);
        Assert.assertEquals(40e-6f, field.getZ(), 1e-10f);
    }

    /** An actuator telemetry with the given I16 values, big endian, at the given byte numbers. */
    private static byte[] actuatorTelemetry(final int[] offsets, final short x, final short y, final short z) {
        ByteBuffer tm = ByteBuffer.allocate(ACTUATOR_TM_SIZE).order(ByteOrder.BIG_ENDIAN);
        tm.putShort(offsets[0], x);
        tm.putShort(offsets[1], y);
        tm.putShort(offsets[2], z);
        return tm.array();
    }
}
