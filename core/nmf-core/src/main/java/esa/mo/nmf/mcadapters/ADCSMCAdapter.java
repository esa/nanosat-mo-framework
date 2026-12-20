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
import esa.mo.nmf.MCRegistration;
import esa.mo.nmf.MonitorAndControlNMFAdapter;
import esa.mo.nmf.NMFException;
import esa.mo.nmf.NMFInterface;
import java.io.IOException;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.ccsds.moims.mo.mal.MALException;
import org.ccsds.moims.mo.mal.MOErrorException;
import org.ccsds.moims.mo.mal.helpertools.connections.ConnectionConsumer;
import org.ccsds.moims.mo.mal.provider.MALInteraction;
import org.ccsds.moims.mo.mal.structures.*;
import org.ccsds.moims.mo.mal.transport.MALMessageHeader;
import org.ccsds.moims.mo.platform.PlatformHelper;
import org.ccsds.moims.mo.mc.ExecutionFailedException;
import org.ccsds.moims.mo.mc.structures.*;
import org.ccsds.moims.mo.platform.autonomousadcs.body.GetStatusResponse;
import org.ccsds.moims.mo.platform.autonomousadcs.consumer.AutonomousADCSAdapter;
import org.ccsds.moims.mo.platform.autonomousadcs.consumer.MonitorAttitudeSubscriptionKeys;
import org.ccsds.moims.mo.platform.structures.*;

/**
 * MC adapter exposing the autonomous ADCS of a spacecraft: the attitude, the
 * magnetometer and the attitude modes. A mission whose Supervisor provides the
 * AutonomousADCS service composes it with its other adapters, so that every
 * spacecraft with an ADCS offers the same parameters and actions to ground.
 *
 * <p>
 * The attitude is pushed by the ADCS once {@link #startAdcsAttitudeMonitoring()}
 * is called; the magnetometer is read on request.
 *
 * @author Cesar Coelho
 */
public class ADCSMCAdapter extends MonitorAndControlNMFAdapter {

    private static final Logger LOGGER = Logger.getLogger(ADCSMCAdapter.class.getName());

    /** Name of the parameter holding the scalar component a of the attitude quaternion. */
    public static final String PARAM_ATTITUDE_QUAT_A = "adcs.attitude-quat.a";
    /** Name of the parameter holding the component b of the attitude quaternion. */
    public static final String PARAM_ATTITUDE_QUAT_B = "adcs.attitude-quat.b";
    /** Name of the parameter holding the component c of the attitude quaternion. */
    public static final String PARAM_ATTITUDE_QUAT_C = "adcs.attitude-quat.c";
    /** Name of the parameter holding the component d of the attitude quaternion. */
    public static final String PARAM_ATTITUDE_QUAT_D = "adcs.attitude-quat.d";
    /** Name of the parameter holding the interval at which the ADCS pushes the attitude. */
    public static final String PARAM_ATTITUDE_MONITORING_INTERVAL = "adcs.attitude-monitoring-interval";
    /** Name of the parameter holding the X component of the magnetic field. */
    public static final String PARAM_MAG_X = "magnetometer.field.x";
    /** Name of the parameter holding the Y component of the magnetic field. */
    public static final String PARAM_MAG_Y = "magnetometer.field.y";
    /** Name of the parameter holding the Z component of the magnetic field. */
    public static final String PARAM_MAG_Z = "magnetometer.field.z";

    /** Name of the action setting the sun-pointing attitude mode. */
    public static final String ACTION_ADCS_SUN_POINTING = "adcs.mode.sun-pointing";
    /** Name of the action setting the nadir-pointing attitude mode. */
    public static final String ACTION_ADCS_NADIR_POINTING = "adcs.mode.nadir-pointing";
    /** Name of the action unsetting the attitude mode. */
    public static final String ACTION_ADCS_UNSET_ATTITUDE = "adcs.mode.unset-attitude";

    private static final Duration DEFAULT_MONITORING_INTERVAL = new Duration(1.0);
    private static final double MIN_MONITORING_INTERVAL_SECONDS = 0.1;

    private final NMFInterface provider;

    // null until the first attitude value is received from the ADCS monitoring
    // subscription; a getValue before that returns null, reported by the MC
    // framework as an INVALID_RAW validity state rather than a misleading zero.
    // volatile because they are written on the MAL notify thread and read on the
    // MC request thread.
    private volatile Float attitudeQuatA = null;
    private volatile Float attitudeQuatB = null;
    private volatile Float attitudeQuatC = null;
    private volatile Float attitudeQuatD = null;
    private volatile Duration attitudeMonitoringInterval = DEFAULT_MONITORING_INTERVAL;

    /**
     * Creates the adapter for the ADCS of the given provider.
     *
     * @param provider the provider whose Platform services give the ADCS, and
     * through which the attitude values are pushed
     */
    public ADCSMCAdapter(NMFInterface provider) {
        this.provider = provider;
    }

    @Override
    public void initialRegistrations(MCRegistration registration) {
        registration.setMode(MCRegistration.RegistrationMode.DONT_UPDATE_IF_EXISTS);

        ParameterDefinitionList paramDefs = new ParameterDefinitionList();
        paramDefs.add(new ParameterDefinition(new Identifier(PARAM_ATTITUDE_QUAT_A),
                "Attitude quaternion component A.",
                AttributeType.FLOAT, null, false, new Duration(5), null, true));
        paramDefs.add(new ParameterDefinition(new Identifier(PARAM_ATTITUDE_QUAT_B),
                "Attitude quaternion component B.",
                AttributeType.FLOAT, null, false, new Duration(5), null, true));
        paramDefs.add(new ParameterDefinition(new Identifier(PARAM_ATTITUDE_QUAT_C),
                "Attitude quaternion component C.",
                AttributeType.FLOAT, null, false, new Duration(5), null, true));
        paramDefs.add(new ParameterDefinition(new Identifier(PARAM_ATTITUDE_QUAT_D),
                "Attitude quaternion component D.",
                AttributeType.FLOAT, null, false, new Duration(5), null, true));
        paramDefs.add(new ParameterDefinition(new Identifier(PARAM_ATTITUDE_MONITORING_INTERVAL),
                "The ADCS attitude monitoring interval. Setting it applies it at once; 0 turns the monitoring off, any other value must be at least 0.1 seconds.",
                AttributeType.DURATION, "seconds", false, new Duration(0), null, false));
        paramDefs.add(new ParameterDefinition(new Identifier(PARAM_MAG_X),
                "The magnetometer X component.",
                AttributeType.FLOAT, "tesla", false, new Duration(2), null, true));
        paramDefs.add(new ParameterDefinition(new Identifier(PARAM_MAG_Y),
                "The magnetometer Y component.",
                AttributeType.FLOAT, "tesla", false, new Duration(2), null, true));
        paramDefs.add(new ParameterDefinition(new Identifier(PARAM_MAG_Z),
                "The magnetometer Z component.",
                AttributeType.FLOAT, "tesla", false, new Duration(2), null, true));
        registration.registerParameters(paramDefs);

        ActionDefinitionList actionDefs = new ActionDefinitionList();

        actionDefs.add(new ActionDefinition(new Identifier(ACTION_ADCS_SUN_POINTING),
                "Sets the ADCS to sun pointing mode.",
                new UShort(0), new ArgumentDefinitionList()));

        ArgumentDefinitionList nadirArgs = new ArgumentDefinitionList();
        nadirArgs.add(new ArgumentDefinition(new Identifier("duration"), null, AttributeType.DURATION, "seconds"));
        actionDefs.add(new ActionDefinition(new Identifier(ACTION_ADCS_NADIR_POINTING),
                "Sets the ADCS to nadir pointing mode for the given duration.",
                new UShort(0), nadirArgs));

        actionDefs.add(new ActionDefinition(new Identifier(ACTION_ADCS_UNSET_ATTITUDE),
                "Unsets the ADCS desired attitude.",
                new UShort(0), new ArgumentDefinitionList()));

        registration.registerActions(actionDefs);
    }

    @Override
    public Attribute onGetValue(Identifier identifier) throws IOException {
        if (identifier == null) {
            return null;
        }
        switch (identifier.getValue()) {
            case PARAM_ATTITUDE_QUAT_A:
                // null (not yet received) becomes an INVALID_RAW validity state
                // instead of a misleading zero.
                return attitudeQuatA == null ? null
                        : (Attribute) Attribute.javaType2Attribute(attitudeQuatA);
            case PARAM_ATTITUDE_QUAT_B:
                return attitudeQuatB == null ? null
                        : (Attribute) Attribute.javaType2Attribute(attitudeQuatB);
            case PARAM_ATTITUDE_QUAT_C:
                return attitudeQuatC == null ? null
                        : (Attribute) Attribute.javaType2Attribute(attitudeQuatC);
            case PARAM_ATTITUDE_QUAT_D:
                return attitudeQuatD == null ? null
                        : (Attribute) Attribute.javaType2Attribute(attitudeQuatD);
            case PARAM_ATTITUDE_MONITORING_INTERVAL:
                return attitudeMonitoringInterval;
            case PARAM_MAG_X:
            case PARAM_MAG_Y:
            case PARAM_MAG_Z: {
                try {
                    GetStatusResponse adcsStatus = provider.getPlatformServices()
                            .getAutonomousADCSService().getStatus();
                    VectorF3D magField = adcsStatus.getAttitudeTelemetry().getMagneticField();
                    if (PARAM_MAG_X.equals(identifier.getValue())) {
                        return (Attribute) Attribute.javaType2Attribute(magField.getX());
                    }
                    if (PARAM_MAG_Y.equals(identifier.getValue())) {
                        return (Attribute) Attribute.javaType2Attribute(magField.getY());
                    }
                    return (Attribute) Attribute.javaType2Attribute(magField.getZ());
                } catch (MOErrorException ex) {
                    LOGGER.log(Level.WARNING, "The magnetometer could not be read: {0}",
                            AdapterErrors.reasonOf(ex));
                    return null;
                } catch (MALException ex) {
                    LOGGER.log(Level.SEVERE, "The magnetometer could not be read.", ex);
                    return null;
                } catch (NMFException ex) {
                    LOGGER.log(Level.SEVERE, "The magnetometer could not be read.", ex);
                    return null;
                }
            }
            default:
                return null;
        }
    }

    @Override
    public Boolean onSetValue(IdentifierList identifiers, ParameterRawValueList values) {
        for (int i = 0; i < identifiers.size(); i++) {
            if (PARAM_ATTITUDE_MONITORING_INTERVAL.equals(identifiers.get(i).getValue())) {
                Object val = Attribute.attribute2JavaType(values.get(i).getRawValue());
                if (!(val instanceof Duration)) {
                    return false;
                }
                Duration interval = (Duration) val;
                double seconds = interval.getInSeconds();
                if (seconds != 0 && seconds < MIN_MONITORING_INTERVAL_SECONDS) {
                    LOGGER.log(Level.WARNING, "Rejected the attitude monitoring interval of {0} seconds: "
                            + "it must be 0 to turn the monitoring off, or at least {1} seconds.",
                            new Object[]{seconds, MIN_MONITORING_INTERVAL_SECONDS});
                    return false;
                }
                try {
                    configureMonitoring(interval);
                } catch (MOErrorException ex) {
                    LOGGER.log(Level.WARNING, "The attitude monitoring interval could not be applied: {0}",
                            AdapterErrors.reasonOf(ex));
                    return false;
                } catch (IOException ex) {
                    LOGGER.log(Level.SEVERE, "The attitude monitoring interval could not be applied.", ex);
                    return false;
                } catch (MALException ex) {
                    LOGGER.log(Level.SEVERE, "The attitude monitoring interval could not be applied.", ex);
                    return false;
                } catch (NMFException ex) {
                    LOGGER.log(Level.SEVERE, "The attitude monitoring interval could not be applied.", ex);
                    return false;
                }
                attitudeMonitoringInterval = interval;
            } else {
                // Not this adapter's parameter: another adapter of the composite may own it
                return false;
            }
        }
        return true;
    }

    @Override
    public void actionArrived(Identifier name, AttributeValueList attributeValues,
            Long executionId, MALInteraction interaction)
            throws ExecutionFailedException, ActionNotFoundException {
        if (name == null || name.getValue() == null) {
            throw new ExecutionFailedException("Action name is null");
        }
        switch (name.getValue()) {
            case ACTION_ADCS_SUN_POINTING:
                adcsSunPointing();
                break;
            case ACTION_ADCS_NADIR_POINTING:
                adcsNadirPointing((Duration) Attribute.attribute2JavaType(attributeValues.get(0).getValue()));
                break;
            case ACTION_ADCS_UNSET_ATTITUDE:
                adcsUnsetAttitude();
                break;
            default:
                throw new ActionNotFoundException(name.getValue());
        }
    }

    /**
     * Registers the ADCS attitude subscription and enables the attitude monitoring so that
     * attitude telemetry starts flowing into the parameter cache.
     */
    public void startAdcsAttitudeMonitoring() {
        // Register the subscription and enable the generation as two independent
        // steps: the cache is only filled once the provider is generating
        // updates, so a failure of the subscription registration must not skip
        // the enableMonitoring call (and vice versa), and each is logged on its
        // own so the failing one is visible.
        try {
            provider.getPlatformServices().getAutonomousADCSService().monitorAttitudeRegister(
                    ConnectionConsumer.subscriptionWildcardRandom(), new ADCSDataHandler());
        } catch (MOErrorException ex) {
            LOGGER.log(Level.WARNING, "The ADCS attitude subscription could not be registered: {0}",
                    AdapterErrors.reasonOf(ex));
        } catch (IOException ex) {
            LOGGER.log(Level.SEVERE, "The ADCS attitude subscription could not be registered.", ex);
        } catch (MALException ex) {
            LOGGER.log(Level.SEVERE, "The ADCS attitude subscription could not be registered.", ex);
        } catch (NMFException ex) {
            LOGGER.log(Level.SEVERE, "The ADCS attitude subscription could not be registered.", ex);
        }

        try {
            configureMonitoring(attitudeMonitoringInterval);
        } catch (MOErrorException ex) {
            LOGGER.log(Level.WARNING, "The ADCS attitude monitoring could not be enabled: {0}",
                    AdapterErrors.reasonOf(ex));
        } catch (IOException ex) {
            LOGGER.log(Level.SEVERE, "The ADCS attitude monitoring could not be enabled.", ex);
        } catch (MALException ex) {
            LOGGER.log(Level.SEVERE, "The ADCS attitude monitoring could not be enabled.", ex);
        } catch (NMFException ex) {
            LOGGER.log(Level.SEVERE, "The ADCS attitude monitoring could not be enabled.", ex);
        }
    }

    /**
     * Consumer adapter that caches the latest ADCS attitude telemetry received from the
     * AutonomousADCS service so it can be exposed as parameters.
     */
    public class ADCSDataHandler extends AutonomousADCSAdapter {

        /**
         * Default constructor.
         */
        public ADCSDataHandler() {
        }

        @Override
        public void monitorAttitudeNotifyReceived(final MALMessageHeader msgHeader,
                final Identifier lIdentifier, final UpdateHeader lUpdateHeader,
                MonitorAttitudeSubscriptionKeys keys,
                AttitudeTelemetry attitudeTm, ActuatorsTelemetry actuatorsTelemetry,
                Duration controlDuration, AttitudeMode attitudeMode, final Map qosp) {
            Quaternion attitude = attitudeTm.getAttitude();
            attitudeQuatA = attitude.getA();
            attitudeQuatB = attitude.getB();
            attitudeQuatC = attitude.getC();
            attitudeQuatD = attitude.getD();
            try {
                provider.pushParameterValue(PARAM_ATTITUDE_QUAT_A, attitudeQuatA);
                provider.pushParameterValue(PARAM_ATTITUDE_QUAT_B, attitudeQuatB);
                provider.pushParameterValue(PARAM_ATTITUDE_QUAT_C, attitudeQuatC);
                provider.pushParameterValue(PARAM_ATTITUDE_QUAT_D, attitudeQuatD);
            } catch (NMFException ex) {
                LOGGER.log(Level.SEVERE, "Error pushing ADCS attitude values.", ex);
            }
        }
    }

    private void configureMonitoring(Duration interval)
            throws MOErrorException, IOException, MALException, NMFException {
        boolean enable = interval.getInSeconds() >= MIN_MONITORING_INTERVAL_SECONDS;
        provider.getPlatformServices().getAutonomousADCSService().enableMonitoring(enable, interval);
    }

    private void adcsSunPointing() throws ExecutionFailedException {
        setAttitudeMode(null, new AttitudeModeSunPointing(), "Sun-pointing");
    }

    private void adcsNadirPointing(Duration duration) throws ExecutionFailedException {
        setAttitudeMode(duration, new AttitudeModeNadirPointing(), "Nadir-pointing");
    }

    /**
     * Sets an attitude mode and, on failure, says what went wrong in terms an
     * operator can act on.
     *
     * @param duration How long to hold the mode, or NULL to hold it until it is
     * unset by hand.
     * @param mode The attitude mode to set.
     * @param modeName The mode's name, for the log.
     * @throws ExecutionFailedException if the mode could not be set.
     */
    private void setAttitudeMode(Duration duration, AttitudeMode mode, String modeName)
            throws ExecutionFailedException {
        try {
            provider.getPlatformServices().getAutonomousADCSService().setDesiredAttitude(duration, mode);
        } catch (MOErrorException ex) {
            // Thrown on to the Action service, which reports it to ground: not logged here
            if (PlatformHelper.DEVICE_IN_USE_ERROR_NUMBER.equals(ex.getErrorNumber())) {
                throw new ExecutionFailedException("Could not set the " + modeName + " attitude mode: "
                        + "an attitude mode is already set. Unset it first with the "
                        + "'adcs.mode.unset-attitude' action, or set a mode with a duration so that "
                        + "it unsets on its own.");
            }
            throw new ExecutionFailedException("Could not set the " + modeName + " attitude mode: "
                    + AdapterErrors.reasonOf(ex));
        } catch (MALException ex) {
            // Unexpected: logged with its stack trace, which the reason sent to ground does not carry
            LOGGER.log(Level.SEVERE, "Could not set the " + modeName + " attitude mode.", ex);
            throw new ExecutionFailedException("Could not set the " + modeName + " attitude mode: "
                    + AdapterErrors.reasonOf(ex));
        } catch (IOException ex) {
            LOGGER.log(Level.SEVERE, "Could not set the " + modeName + " attitude mode.", ex);
            throw new ExecutionFailedException("Could not set the " + modeName + " attitude mode: "
                    + AdapterErrors.reasonOf(ex));
        } catch (NMFException ex) {
            LOGGER.log(Level.SEVERE, "Could not set the " + modeName + " attitude mode.", ex);
            throw new ExecutionFailedException("Could not set the " + modeName + " attitude mode: "
                    + AdapterErrors.reasonOf(ex));
        }
    }

    private void adcsUnsetAttitude() throws ExecutionFailedException {
        try {
            provider.getPlatformServices().getAutonomousADCSService().setDesiredAttitude(
                    new Duration(0), null);
        } catch (MOErrorException ex) {
            // Thrown on to the Action service, which reports it to ground: not logged here
            throw new ExecutionFailedException("Could not unset the attitude mode: "
                    + AdapterErrors.reasonOf(ex));
        } catch (MALException ex) {
            // Unexpected: logged with its stack trace, which the reason sent to ground does not carry
            LOGGER.log(Level.SEVERE, "Could not unset the attitude mode.", ex);
            throw new ExecutionFailedException("Could not unset the attitude mode: "
                    + AdapterErrors.reasonOf(ex));
        } catch (IOException ex) {
            LOGGER.log(Level.SEVERE, "Could not unset the attitude mode.", ex);
            throw new ExecutionFailedException("Could not unset the attitude mode: "
                    + AdapterErrors.reasonOf(ex));
        } catch (NMFException ex) {
            LOGGER.log(Level.SEVERE, "Could not unset the attitude mode.", ex);
            throw new ExecutionFailedException("Could not unset the attitude mode: "
                    + AdapterErrors.reasonOf(ex));
        }
    }
}
