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
import esa.mo.nmf.MonitorAndControlNMFAdapter;
import java.util.List;
import org.ccsds.moims.mo.mal.structures.Attribute;
import org.ccsds.moims.mo.mal.structures.AttributeType;
import org.ccsds.moims.mo.mal.structures.Duration;
import org.ccsds.moims.mo.mal.structures.Identifier;
import org.ccsds.moims.mo.mal.structures.IdentifierList;
import org.ccsds.moims.mo.mc.ExecutionFailedException;
import org.ccsds.moims.mo.mc.structures.AttributeValue;
import org.ccsds.moims.mo.mc.structures.AttributeValueList;
import org.ccsds.moims.mo.mc.structures.ParameterDefinition;
import org.ccsds.moims.mo.mc.structures.ParameterRawValue;
import org.ccsds.moims.mo.mc.structures.ParameterRawValueList;
import org.ccsds.moims.mo.platform.autonomousadcs.body.GetStatusResponse;
import org.ccsds.moims.mo.platform.structures.AttitudeModeNadirPointing;
import org.ccsds.moims.mo.platform.structures.AttitudeModeSunPointing;
import org.ccsds.moims.mo.platform.structures.AttitudeTelemetry;
import org.ccsds.moims.mo.platform.structures.Quaternion;
import org.ccsds.moims.mo.platform.structures.VectorF3D;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

/**
 * Tests the ADCS MC adapter against a fake ADCS.
 */
public class ADCSMCAdapterTest {

    private FakePlatform.Provider provider;
    private ADCSMCAdapter adapter;

    @Before
    public void setUp() {
        provider = new FakePlatform.Provider();
        adapter = new ADCSMCAdapter(provider);
    }

    private static Object get(MonitorAndControlNMFAdapter adapter, String name) throws Exception {
        Attribute value = adapter.onGetValue(new Identifier(name));
        return value == null ? null : Attribute.attribute2JavaType(value);
    }

    private Object get(String name) throws Exception {
        return get(adapter, name);
    }

    private static Boolean setInterval(MonitorAndControlNMFAdapter adapter, double seconds) {
        IdentifierList names = new IdentifierList();
        names.add(new Identifier(ADCSMCAdapter.PARAM_ATTITUDE_MONITORING_INTERVAL));
        ParameterRawValueList values = new ParameterRawValueList();
        values.add(new ParameterRawValue(0L, new Duration(seconds)));
        return adapter.onSetValue(names, values);
    }

    private double interval() throws Exception {
        return ((Duration) get(ADCSMCAdapter.PARAM_ATTITUDE_MONITORING_INTERVAL)).getInSeconds();
    }

    private void act(String action, Attribute... arguments) throws Exception {
        AttributeValueList values = new AttributeValueList();
        for (Attribute argument : arguments) {
            values.add(new AttributeValue(argument));
        }
        adapter.actionArrived(new Identifier(action), values, 1L, null);
    }

    @Test
    public void registersTheADCSParametersAndActions() {
        FakePlatform.Registration registration = new FakePlatform.Registration();
        adapter.initialRegistrations(registration);

        Assert.assertEquals(8, registration.parameters.size());
        for (String quat : List.of(ADCSMCAdapter.PARAM_ATTITUDE_QUAT_A, ADCSMCAdapter.PARAM_ATTITUDE_QUAT_B,
                ADCSMCAdapter.PARAM_ATTITUDE_QUAT_C, ADCSMCAdapter.PARAM_ATTITUDE_QUAT_D)) {
            ParameterDefinition def = registration.parameters.get(quat);
            Assert.assertEquals(AttributeType.FLOAT, def.getRawType());
            Assert.assertNull("A quaternion component has no unit", def.getRawUnit());
            Assert.assertTrue(def.getReadOnly());
        }
        for (String mag : List.of(ADCSMCAdapter.PARAM_MAG_X, ADCSMCAdapter.PARAM_MAG_Y, ADCSMCAdapter.PARAM_MAG_Z)) {
            ParameterDefinition def = registration.parameters.get(mag);
            Assert.assertEquals(AttributeType.FLOAT, def.getRawType());
            Assert.assertEquals("tesla", def.getRawUnit());
            Assert.assertTrue(def.getReadOnly());
        }
        ParameterDefinition interval = registration.parameters.get(ADCSMCAdapter.PARAM_ATTITUDE_MONITORING_INTERVAL);
        Assert.assertEquals(AttributeType.DURATION, interval.getRawType());
        Assert.assertFalse("The monitoring interval can be set", interval.getReadOnly());

        Assert.assertEquals(List.of(ADCSMCAdapter.ACTION_ADCS_SUN_POINTING, ADCSMCAdapter.ACTION_ADCS_NADIR_POINTING,
                ADCSMCAdapter.ACTION_ADCS_UNSET_ATTITUDE), List.copyOf(registration.actions.keySet()));
    }

    @Test
    public void givesNoAttitudeBeforeTheADCSPushesOne() throws Exception {
        Assert.assertNull(get(ADCSMCAdapter.PARAM_ATTITUDE_QUAT_A));
        Assert.assertNull(get(ADCSMCAdapter.PARAM_ATTITUDE_QUAT_D));
    }

    @Test
    public void startingTheMonitoringSubscribesAndEnablesItAtOneSecond() {
        adapter.startAdcsAttitudeMonitoring();

        Assert.assertNotNull("The adapter must subscribe to the attitude", provider.adcs.attitudeSubscriber);
        Assert.assertEquals(1, provider.adcs.enableMonitoringCalls.size());
        Assert.assertEquals(true, provider.adcs.enableMonitoringCalls.get(0)[0]);
        Assert.assertEquals(1.0, ((Duration) provider.adcs.enableMonitoringCalls.get(0)[1]).getInSeconds(), 0);
    }

    @Test
    public void keepsAndPushesTheAttitudeTheADCSPushes() throws Exception {
        adapter.startAdcsAttitudeMonitoring();
        AttitudeTelemetry telemetry = new AttitudeTelemetry(new Quaternion(0.5f, 0.1f, 0.2f, 0.3f),
                null, null, null, true);
        provider.adcs.attitudeSubscriber.monitorAttitudeNotifyReceived(
                null, null, null, null, telemetry, null, null, null, null);

        Assert.assertEquals(0.5f, get(ADCSMCAdapter.PARAM_ATTITUDE_QUAT_A));
        Assert.assertEquals(0.1f, get(ADCSMCAdapter.PARAM_ATTITUDE_QUAT_B));
        Assert.assertEquals(0.2f, get(ADCSMCAdapter.PARAM_ATTITUDE_QUAT_C));
        Assert.assertEquals(0.3f, get(ADCSMCAdapter.PARAM_ATTITUDE_QUAT_D));
        Assert.assertEquals(0.5f, provider.pushed.get(ADCSMCAdapter.PARAM_ATTITUDE_QUAT_A));
        Assert.assertEquals(0.3f, provider.pushed.get(ADCSMCAdapter.PARAM_ATTITUDE_QUAT_D));
    }

    @Test
    public void readsTheMagneticFieldFromTheADCSStatus() throws Exception {
        AttitudeTelemetry telemetry = new AttitudeTelemetry(new Quaternion(1f, 0f, 0f, 0f), null, null,
                new VectorF3D(2.0e-5f, -1.5e-5f, 3.0e-5f), true);
        provider.adcs.status = new GetStatusResponse(telemetry, null, null, null, null, null);

        Assert.assertEquals(2.0e-5f, get(ADCSMCAdapter.PARAM_MAG_X));
        Assert.assertEquals(-1.5e-5f, get(ADCSMCAdapter.PARAM_MAG_Y));
        Assert.assertEquals(3.0e-5f, get(ADCSMCAdapter.PARAM_MAG_Z));
    }

    @Test
    public void givesNoMagneticFieldWhenTheADCSFails() throws Exception {
        provider.adcs.unavailable = true;

        Assert.assertNull(get(ADCSMCAdapter.PARAM_MAG_X));
    }

    @Test
    public void settingTheIntervalAppliesItAtOnce() throws Exception {
        Assert.assertTrue(setInterval(adapter, 2));

        Assert.assertEquals(1, provider.adcs.enableMonitoringCalls.size());
        Assert.assertEquals(true, provider.adcs.enableMonitoringCalls.get(0)[0]);
        Assert.assertEquals(2.0, ((Duration) provider.adcs.enableMonitoringCalls.get(0)[1]).getInSeconds(), 0);
        Assert.assertEquals(2.0, interval(), 0);
    }

    @Test
    public void settingTheIntervalToZeroTurnsTheMonitoringOff() throws Exception {
        Assert.assertTrue(setInterval(adapter, 0));

        Assert.assertEquals(false, provider.adcs.enableMonitoringCalls.get(0)[0]);
        Assert.assertEquals(0.0, interval(), 0);
    }

    @Test
    public void rejectsAnIntervalBelowTheMinimumOrNegative() throws Exception {
        Assert.assertFalse(setInterval(adapter, 0.05));
        Assert.assertFalse(setInterval(adapter, -1));

        Assert.assertTrue("A rejected interval must not reach the ADCS", provider.adcs.enableMonitoringCalls.isEmpty());
        Assert.assertEquals(1.0, interval(), 0);
    }

    @Test
    public void keepsTheIntervalWhenTheADCSCannotApplyIt() throws Exception {
        provider.adcs.unavailable = true;

        Assert.assertFalse(setInterval(adapter, 2));
        Assert.assertEquals(1.0, interval(), 0);
    }

    @Test
    public void leavesOtherParametersToTheOtherAdaptersOfAComposite() {
        IdentifierList names = new IdentifierList();
        names.add(new Identifier("not.an.adcs.parameter"));
        ParameterRawValueList values = new ParameterRawValueList();
        values.add(new ParameterRawValue(0L, new Duration(2)));

        Assert.assertFalse(adapter.onSetValue(names, values));
        Assert.assertTrue(provider.adcs.enableMonitoringCalls.isEmpty());
    }

    @Test
    public void setsTheSunPointingModeUntilItIsUnset() throws Exception {
        act(ADCSMCAdapter.ACTION_ADCS_SUN_POINTING);

        Object[] call = provider.adcs.setDesiredAttitudeCalls.get(0);
        Assert.assertNull("Sun pointing holds until unset", call[0]);
        Assert.assertTrue(call[1] instanceof AttitudeModeSunPointing);
    }

    @Test
    public void setsTheNadirPointingModeForTheGivenDuration() throws Exception {
        act(ADCSMCAdapter.ACTION_ADCS_NADIR_POINTING, new Duration(60));

        Object[] call = provider.adcs.setDesiredAttitudeCalls.get(0);
        Assert.assertEquals(60.0, ((Duration) call[0]).getInSeconds(), 0);
        Assert.assertTrue(call[1] instanceof AttitudeModeNadirPointing);
    }

    @Test
    public void unsetsTheAttitudeMode() throws Exception {
        act(ADCSMCAdapter.ACTION_ADCS_UNSET_ATTITUDE);

        Object[] call = provider.adcs.setDesiredAttitudeCalls.get(0);
        Assert.assertEquals(0.0, ((Duration) call[0]).getInSeconds(), 0);
        Assert.assertNull(call[1]);
    }

    @Test
    public void reportsAModeAlreadySetAsAFailureThatSaysHowToUnsetIt() {
        provider.adcs.inUse = true;

        ExecutionFailedException ex = Assert.assertThrows(ExecutionFailedException.class,
                () -> act(ADCSMCAdapter.ACTION_ADCS_SUN_POINTING));
        Assert.assertTrue("The error ground receives must name the action that unsets the mode",
                String.valueOf(ex.getExtraInformation()).contains(ADCSMCAdapter.ACTION_ADCS_UNSET_ATTITUDE));
    }

    @Test
    public void reportsAnADCSFailureAsAFailedAction() {
        provider.adcs.unavailable = true;

        Assert.assertThrows(ExecutionFailedException.class, () -> act(ADCSMCAdapter.ACTION_ADCS_SUN_POINTING));
        Assert.assertThrows(ExecutionFailedException.class,
                () -> act(ADCSMCAdapter.ACTION_ADCS_NADIR_POINTING, new Duration(60)));
        Assert.assertThrows(ExecutionFailedException.class, () -> act(ADCSMCAdapter.ACTION_ADCS_UNSET_ATTITUDE));
    }

    @Test
    public void leavesOtherActionsToTheOtherAdaptersOfAComposite() {
        Assert.assertThrows(ActionNotFoundException.class, () -> act("gps.sentence"));
        Assert.assertThrows(ActionNotFoundException.class, () -> act("adcs.configure-monitoring"));
    }

    @Test
    public void worksInTheCompositeOfTheOrekitMission() throws Exception {
        // The GPS adapter comes first, as in the Orekit mission: the set and the
        // action must reach the ADCS adapter behind it.
        CompositeMCAdapter composite = new CompositeMCAdapter(List.of(new GPSMCAdapter(provider), adapter));

        Assert.assertTrue(setInterval(composite, 2));
        Assert.assertEquals(2.0, ((Duration) get(composite, ADCSMCAdapter.PARAM_ATTITUDE_MONITORING_INTERVAL))
                .getInSeconds(), 0);

        composite.actionArrived(new Identifier(ADCSMCAdapter.ACTION_ADCS_SUN_POINTING),
                new AttributeValueList(), 1L, null);
        Assert.assertEquals(1, provider.adcs.setDesiredAttitudeCalls.size());

        Assert.assertThrows(ActionNotFoundException.class, () -> composite.actionArrived(
                new Identifier("not.an.action"), new AttributeValueList(), 1L, null));
    }
}
