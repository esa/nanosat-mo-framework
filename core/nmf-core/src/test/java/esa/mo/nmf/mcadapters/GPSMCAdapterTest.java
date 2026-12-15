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
package esa.mo.nmf.mcadapters;

import esa.mo.mc.impl.interfaces.ActionNotFoundException;
import java.util.Map;
import org.ccsds.moims.mo.mal.structures.Attribute;
import org.ccsds.moims.mo.mal.structures.AttributeType;
import org.ccsds.moims.mo.mal.structures.Duration;
import org.ccsds.moims.mo.mal.structures.Identifier;
import org.ccsds.moims.mo.mal.structures.IdentifierList;
import org.ccsds.moims.mo.mal.transport.MALMessageHeader;
import org.ccsds.moims.mo.mc.structures.AttributeValueList;
import org.ccsds.moims.mo.mc.structures.ParameterDefinition;
import org.ccsds.moims.mo.mc.structures.ParameterRawValue;
import org.ccsds.moims.mo.mc.structures.ParameterRawValueList;
import org.ccsds.moims.mo.platform.DeviceNotAvailableException;
import org.ccsds.moims.mo.platform.gps.body.GetLastKnownPositionResponse;
import org.ccsds.moims.mo.platform.structures.Position;
import org.ccsds.moims.mo.platform.structures.SatelliteInfo;
import org.ccsds.moims.mo.platform.structures.SatelliteInfoList;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

/**
 * Tests the GPS MC adapter against a fake GPS.
 */
public class GPSMCAdapterTest {

    private FakePlatform.Provider provider;
    private GPSMCAdapter adapter;

    @Before
    public void setUp() {
        provider = new FakePlatform.Provider();
        adapter = new GPSMCAdapter(provider);
    }

    private Object get(String name) throws Exception {
        Attribute value = adapter.onGetValue(new Identifier(name));
        return value == null ? null : Attribute.attribute2JavaType(value);
    }

    @Test
    public void registersTheGPSParametersWithTheirTypesAndUnits() {
        FakePlatform.Registration registration = new FakePlatform.Registration();
        adapter.initialRegistrations(registration);

        Assert.assertEquals(3, registration.parameters.size());
        Assert.assertTrue("The GPS adapter has no actions", registration.actions.isEmpty());

        ParameterDefinition latitude = registration.parameters.get(GPSMCAdapter.PARAM_GPS_LATITUDE);
        Assert.assertEquals(AttributeType.FLOAT, latitude.getRawType());
        Assert.assertEquals("degrees", latitude.getRawUnit());

        ParameterDefinition longitude = registration.parameters.get(GPSMCAdapter.PARAM_GPS_LONGITUDE);
        Assert.assertEquals(AttributeType.FLOAT, longitude.getRawType());
        Assert.assertEquals("degrees", longitude.getRawUnit());

        ParameterDefinition nSats = registration.parameters.get(GPSMCAdapter.PARAM_GPS_N_SATS);
        Assert.assertEquals(AttributeType.INTEGER, nSats.getRawType());
        Assert.assertNull("A count has no unit", nSats.getRawUnit());

        for (ParameterDefinition def : registration.parameters.values()) {
            Assert.assertTrue(def.getName() + " must be read-only", def.getReadOnly());
        }
    }

    @Test
    public void readsTheLatitudeAndLongitudeOfTheLastKnownPosition() throws Exception {
        provider.gps.lastKnownPosition = new GetLastKnownPositionResponse(
                new Position(52.5f, 13.4f, 500000f), new Duration(1));

        Assert.assertEquals(52.5f, get(GPSMCAdapter.PARAM_GPS_LATITUDE));
        Assert.assertEquals(13.4f, get(GPSMCAdapter.PARAM_GPS_LONGITUDE));
    }

    @Test
    public void givesNoPositionWhenTheGPSFails() throws Exception {
        provider.gps.failing = true;

        Assert.assertNull(get(GPSMCAdapter.PARAM_GPS_LATITUDE));
        Assert.assertNull(get(GPSMCAdapter.PARAM_GPS_LONGITUDE));
    }

    @Test
    public void countsTheSatellitesTheGPSReports() throws Exception {
        provider.gps.satellitesInfoReply = gpsAdapter -> {
            SatelliteInfoList satellites = new SatelliteInfoList();
            satellites.add(new SatelliteInfo());
            satellites.add(new SatelliteInfo());
            satellites.add(new SatelliteInfo());
            gpsAdapter.getSatellitesInfoResponseReceived(null, satellites, null);
        };

        Assert.assertEquals(3, get(GPSMCAdapter.PARAM_GPS_N_SATS));
    }

    @Test
    public void givesNoSatelliteCountWhenTheGPSRepliesWithAnError() throws Exception {
        provider.gps.satellitesInfoReply = gpsAdapter -> gpsAdapter.getSatellitesInfoResponseErrorReceived(
                (MALMessageHeader) null, new DeviceNotAvailableException(null), (Map) null);

        Assert.assertNull(get(GPSMCAdapter.PARAM_GPS_N_SATS));
    }

    @Test
    public void givesNoSatelliteCountWhenTheGPSRejectsTheRequest() throws Exception {
        provider.gps.satellitesInfoReply = gpsAdapter -> gpsAdapter.getSatellitesInfoAckErrorReceived(
                (MALMessageHeader) null, new DeviceNotAvailableException(null), (Map) null);

        Assert.assertNull(get(GPSMCAdapter.PARAM_GPS_N_SATS));
    }

    @Test
    public void givesNoSatelliteCountWhenTheRequestCannotBeSent() throws Exception {
        provider.gps.failing = true;

        Assert.assertNull(get(GPSMCAdapter.PARAM_GPS_N_SATS));
    }

    @Test
    public void leavesOtherNamesToTheOtherAdaptersOfAComposite() throws Exception {
        Assert.assertNull(get("not.a.gps.parameter"));

        IdentifierList names = new IdentifierList();
        names.add(new Identifier(ADCSMCAdapter.PARAM_ATTITUDE_MONITORING_INTERVAL));
        ParameterRawValueList values = new ParameterRawValueList();
        values.add(new ParameterRawValue(0L, new Duration(2)));
        Assert.assertFalse("A set of another adapter's parameter must not be taken",
                adapter.onSetValue(names, values));

        Assert.assertThrows(ActionNotFoundException.class, () -> adapter.actionArrived(
                new Identifier(ADCSMCAdapter.ACTION_ADCS_SUN_POINTING), new AttributeValueList(), 1L, null));
    }
}
