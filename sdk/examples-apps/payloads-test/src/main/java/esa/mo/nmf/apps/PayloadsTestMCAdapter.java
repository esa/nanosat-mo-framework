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
package esa.mo.nmf.apps;

import esa.mo.com.impl.consumer.DirectoryConsumerServiceImpl;
import esa.mo.helpertools.misc.Const;
import esa.mo.mc.impl.consumer.ParameterConsumerServiceImpl;
import esa.mo.nmf.MCRegistration;
import esa.mo.nmf.MonitorAndControlNMFAdapter;
import esa.mo.nmf.NMFException;
import esa.mo.nmf.NMFInterface;
import esa.mo.nmf.annotations.*;
import esa.mo.nmf.composites.SimpleCommandingInterface;
import esa.mo.sm.impl.provider.AppsLauncherManager;
import java.io.IOException;
import java.net.MalformedURLException;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.ccsds.moims.mo.com.structures.*;
import org.ccsds.moims.mo.mal.*;
import org.ccsds.moims.mo.mal.helpertools.connections.ConnectionConsumer;
import org.ccsds.moims.mo.mal.helpertools.connections.SingleConnectionDetails;
import org.ccsds.moims.mo.mal.helpertools.helpers.HelperMisc;
import org.ccsds.moims.mo.mal.provider.MALInteraction;
import org.ccsds.moims.mo.mal.structures.*;
import org.ccsds.moims.mo.mal.transport.MALMessageHeader;
import org.ccsds.moims.mo.mc.ExecutionFailedException;
import org.ccsds.moims.mo.mc.parameter.ParameterHelper;
import org.ccsds.moims.mo.mc.parameter.consumer.MonitorValueSubscriptionKeys;
import org.ccsds.moims.mo.mc.parameter.consumer.ParameterAdapter;
import org.ccsds.moims.mo.mc.structures.*;
import org.ccsds.moims.mo.platform.autonomousadcs.consumer.AutonomousADCSAdapter;
import org.ccsds.moims.mo.platform.autonomousadcs.consumer.AutonomousADCSStub;
import org.ccsds.moims.mo.platform.autonomousadcs.consumer.MonitorAttitudeSubscriptionKeys;
import org.ccsds.moims.mo.platform.gps.consumer.GPSAdapter;
import org.ccsds.moims.mo.platform.gps.consumer.GPSStub;
import org.ccsds.moims.mo.platform.structures.*;

/**
 * The adapter for the NMF App
 */
//add aggregations:
@Aggregation(
        id = PayloadsTestMCAdapter.AGGREGATION_MAG,
        description = "Aggregates Magnetometer components: X, Y, Z.",
        reportInterval = 10, sendUnchanged = true, sampleInterval = 3)
@Aggregation(
        id = PayloadsTestMCAdapter.AGGREGATION_GPS,
        description = "Aggregates: GPS Latitude, GPS Longitude, GPS Altitude.",
        reportInterval = 10, sendUnchanged = true, sampleInterval = 3)
@Aggregation(
        id = PayloadsTestMCAdapter.AGGREGATION_ECLIPSED,
        description = "Aggregates: CADC0884, CADC0886, CADC0888, CADC0890, CADC0892, CADC0894",
        reportInterval = 10, sendUnchanged = true, sampleInterval = 3,
        reportingEnabled = true)
@Aggregation(
        id = PayloadsTestMCAdapter.AGGREGATION_IADCS_TELEMETRY,
        description = "iADCS telemetry data",
        reportInterval = 5, sendUnchanged = true, sampleInterval = 3,
        reportingEnabled = true)
public class PayloadsTestMCAdapter extends MonitorAndControlNMFAdapter {

    // comma separated list of supervisor parameters to proxy
    /** The supervisor parameter proxy prop. */
    public static final String SUPERVISOR_PARAMETER_PROXY_PROP = "esa.mo.nanosatmoframework.proxy.supervisor.parameters";
    /** The aggregation mag. */
    public static final String AGGREGATION_MAG = "Magnetometer_Aggregation";
    /** The aggregation gps. */
    public static final String AGGREGATION_GPS = "GPS_Aggregation";
    /** The aggregation eclipsed. */
    public static final String AGGREGATION_ECLIPSED = "Eclipsed_Aggregation";
    /** The aggregation iadcs telemetry. */
    public static final String AGGREGATION_IADCS_TELEMETRY = "iADCS_Telemetry_Aggregation";
    private static final String PARAMETER_ADCS_MODE = "adcs.mode-operation";
    private static final String PARAMETER_ADCS_DURATION = "adcs.remaining-control-duration";
    private static final String PARAMETER_ANGULAR_VELOCITY_X = "adcs.angular-velocity.x";
    private static final String PARAMETER_ANGULAR_VELOCITY_Y = "adcs.angular-velocity.y";
    private static final String PARAMETER_ANGULAR_VELOCITY_Z = "adcs.angular-velocity.z";
    private static final String PARAMETER_ATTITUDE_Q_A = "adcs.attitude-quaternion.a";
    private static final String PARAMETER_ATTITUDE_Q_B = "adcs.attitude-quaternion.b";
    private static final String PARAMETER_ATTITUDE_Q_C = "adcs.attitude-quaternion.c";
    private static final String PARAMETER_ATTITUDE_Q_D = "adcs.attitude-quaternion.d";
    private static final String PARAMETER_MAG_X = "magnetometer.field.x";
    private static final String PARAMETER_MAG_Y = "magnetometer.field.y";
    private static final String PARAMETER_MAG_Z = "magnetometer.field.z";
    private static final String PARAMETER_MTQ_X = "adcs.magnetorquer-moment.x";
    private static final String PARAMETER_MTQ_Y = "adcs.magnetorquer-moment.y";
    private static final String PARAMETER_MTQ_Z = "adcs.magnetorquer-moment.z";
    private static final String PARAMETER_SUN_VECTOR_X = "adcs.sun-vector.x";
    private static final String PARAMETER_SUN_VECTOR_Y = "adcs.sun-vector.y";
    private static final String PARAMETER_SUN_VECTOR_Z = "adcs.sun-vector.z";

    private static final Duration ATTITUDE_MONITORING_INTERVAL = new Duration(1.0);
    private static final Logger LOGGER = Logger.getLogger(PayloadsTestMCAdapter.class.getName());

    private static final float DEFAULT_CAMERA_GAIN = 1.0f;
    private static final float DEFAULT_CAMERA_EXPOSURE_TIME = 0.1f;
    /** The nmf. */
    public final NMFInterface nmf;

    /** The pictures taken. */
    public final AtomicInteger picturesTaken = new AtomicInteger(0);

    private final int defaultPictureWidth = 2048;
    private final int defaultPictureHeight = 1944;
    /** The default camera resolution. */
    public final PixelResolution defaultCameraResolution;

    private final PayloadsTestActionsHandler actionsHandler;
    /** The simple commanding interface. */
    public SimpleCommandingInterface simpleCommandingInterface;

    //------------ Camera Parameters ------------
    @Parameter(name = "camera.number-of-pictures-taken", 
            description = "The number of pictures taken",
            reportingEnabled = false,
            onGetFunction = "onGetPicturesTaken",
            readOnly = true,
            reportIntervalSeconds = 10)
    Integer NumberOfPicturesTaken = 0;

    /** The camera gain r. */
    @Parameter(name = "camera.gain.r", 
            description = "Camera red channel gain",
            reportingEnabled = false,
            reportIntervalSeconds = 10)
    public float cameraGainR = DEFAULT_CAMERA_GAIN;

    /** The camera gain g. */
    @Parameter(name = "camera.gain.g", 
            description = "Camera green channel gain",
            reportingEnabled = false,
            reportIntervalSeconds = 10)
    public float cameraGainG = DEFAULT_CAMERA_GAIN;

    /** The camera gain b. */
    @Parameter(name = "camera.gain.b", 
            description = "Camera blue channel gain",
            reportingEnabled = false,
            reportIntervalSeconds = 10)
    public float cameraGainB = DEFAULT_CAMERA_GAIN;

    /** The camera exposure time. */
    @Parameter(name = "camera.exposure-time", 
            description = "Camera exposure time",
            reportingEnabled = false,
            reportIntervalSeconds = 10)
    public float cameraExposureTime = DEFAULT_CAMERA_EXPOSURE_TIME;

    //------------ GPS Parameters ------------
    @Parameter(
            description = "The number of satellites in view of GPS receiver.",
            rawUnit = "sats",
            reportingEnabled = false,
            onGetFunction = "onGPSSatsInView",
            readOnly = true)
    Integer GPS_NumberOfSatellitesInView = 0;

    @Parameter(
            description = "The GPS Latitude",
            rawUnit = "degrees",
            reportingEnabled = false,
            onGetFunction = "onGetLatitude",
            readOnly = true,
            reportIntervalSeconds = 2,
            aggregations = {AGGREGATION_GPS})
    Float GPS_Latitude = 0.0f;

    @Parameter(
            description = "The GPS Longitude",
            rawUnit = "degrees",
            reportingEnabled = false,
            onGetFunction = "onGetLongitude",
            readOnly = true,
            reportIntervalSeconds = 2,
            aggregations = {AGGREGATION_GPS})
    Float GPS_Longitude = 0.0f;

    @Parameter(
            description = "The GPS Altitude",
            rawUnit = "meters",
            reportingEnabled = false,
            onGetFunction = "onGetAltitude",
            readOnly = true,
            reportIntervalSeconds = 2,
            aggregations = {AGGREGATION_GPS})
    Float GPS_Altitude = 0.0f;

    @Parameter(
            description = "The GPS elapsed Time",
            rawUnit = "seconds",
            reportingEnabled = false,
            onGetFunction = "onGetGPSElapsedTime",
            readOnly = true)
    Duration GPS_ElapsedTime = new Duration();

    //------------ Magnetic Field Parameters ------------
    @Parameter(
            name = PARAMETER_MAG_X,
            description = "The Magnetometer X component",
            rawUnit = "microTesla",
            reportingEnabled = false,
            onGetFunction = "onGetMagneticField_X",
            readOnly = true,
            reportIntervalSeconds = 2,
            aggregations = {AGGREGATION_MAG, AGGREGATION_IADCS_TELEMETRY})
    Float MagneticField_X = 0.0f;

    @Parameter(
            name = PARAMETER_MAG_Y,
            description = "The Magnetometer Y component",
            rawUnit = "microTesla",
            reportingEnabled = false,
            onGetFunction = "onGetMagneticField_Y",
            readOnly = true,
            reportIntervalSeconds = 2,
            aggregations = {AGGREGATION_MAG, AGGREGATION_IADCS_TELEMETRY})
    Float MagneticField_Y = 0.0f;

    @Parameter(
            name = PARAMETER_MAG_Z,
            description = "The Magnetometer Z component",
            rawUnit = "microTesla",
            reportingEnabled = false,
            onGetFunction = "onGetMagneticField_Z",
            readOnly = true,
            reportIntervalSeconds = 2,
            aggregations = {AGGREGATION_MAG, AGGREGATION_IADCS_TELEMETRY})
    Float MagneticField_Z = 0.0f;

    //------------ Supervisor Parameters ------------
    @Parameter(
            name = "CADC0884", description = "I_PD1_THETA",
            reportingEnabled = false,
            reportIntervalSeconds = 5,
            aggregations = {AGGREGATION_ECLIPSED})
    Float IPD1Theta = 0.0f;

    @Parameter(
            name = "CADC0886", description = "I_PD2_THETA",
            reportingEnabled = false,
            reportIntervalSeconds = 5,
            aggregations = {AGGREGATION_ECLIPSED})
    Float IPD2Theta = 0.0f;

    @Parameter(
            name = "CADC0888", description = "I_PD3_THETA",
            reportingEnabled = false,
            reportIntervalSeconds = 5,
            aggregations = {AGGREGATION_ECLIPSED})
    Float IPD3Theta = 0.0f;

    @Parameter(
            name = "CADC0890", description = "I_PD4_THETA",
            reportingEnabled = false,
            reportIntervalSeconds = 5,
            aggregations = {AGGREGATION_ECLIPSED})
    Float IPD4Theta = 0.0f;

    @Parameter(
            name = "CADC0892", description = "I_PD5_THETA",
            reportingEnabled = false,
            reportIntervalSeconds = 5,
            aggregations = {AGGREGATION_ECLIPSED})
    Float IPD5Theta = 0.0f;

    @Parameter(
            name = "CADC0894", description = "I_PD6_THETA",
            reportingEnabled = false,
            reportIntervalSeconds = 5,
            aggregations = {AGGREGATION_ECLIPSED})
    Float IPD6Theta = 0.0f;

    @Parameter(
            reportingEnabled = false,
            readOnly = true,
            reportIntervalSeconds = 5,
            onGetFunction = "onGetEclipsed")
    Boolean eclipsed = false;
    final static Float ECLIPSED_EPSILON = 0.001f;

    @Parameter(
            name = "supervisor.tm-polling-enabled",
            description = "Enables pooling telemetry data from the supervisor",
            reportingEnabled = false)
    Boolean supervisorTMPollingEnabled = false;

    //------------ ADCS Attitude Telemetry Parameters ------------
    @Parameter(
            name = PARAMETER_ATTITUDE_Q_A,
            description = "The Attitude quaternion A component",
            reportingEnabled = false,
            onGetFunction = "onGetAttitudeQuatA",
            readOnly = true,
            reportIntervalSeconds = 5,
            aggregations = {AGGREGATION_IADCS_TELEMETRY})
    Float attitudeQuatA = 0.0f;

    @Parameter(
            name = PARAMETER_ATTITUDE_Q_B,
            description = "The Attitude quaternion B component",
            reportingEnabled = false,
            onGetFunction = "onGetAttitudeQuatB",
            readOnly = true,
            reportIntervalSeconds = 5,
            aggregations = {AGGREGATION_IADCS_TELEMETRY})
    Float attitudeQuatB = 0.0f;

    @Parameter(
            name = PARAMETER_ATTITUDE_Q_C,
            description = "The Attitude quaternion C component",
            reportingEnabled = false,
            onGetFunction = "onGetAttitudeQuatC",
            readOnly = true,
            reportIntervalSeconds = 5,
            aggregations = {AGGREGATION_IADCS_TELEMETRY})
    Float attitudeQuatC = 0.0f;

    @Parameter(
            name = PARAMETER_ATTITUDE_Q_D,
            description = "The Attitude quaternion D component",
            reportingEnabled = false,
            onGetFunction = "onGetAttitudeQuatD",
            readOnly = true,
            reportIntervalSeconds = 5,
            aggregations = {AGGREGATION_IADCS_TELEMETRY})
    Float attitudeQuatD = 0.0f;

    @Parameter(
            name = PARAMETER_ANGULAR_VELOCITY_X,
            description = "The angular velocity X component",
            reportingEnabled = false,
            onGetFunction = "onGetAngularVelocityX",
            readOnly = true,
            reportIntervalSeconds = 5,
            aggregations = {AGGREGATION_IADCS_TELEMETRY})
    Float angularVelocityX = 0.0f;

    @Parameter(
            name = PARAMETER_ANGULAR_VELOCITY_Y,
            description = "The angular velocity Y component",
            reportingEnabled = false,
            onGetFunction = "onGetAngularVelocityY",
            readOnly = true,
            reportIntervalSeconds = 5,
            aggregations = {AGGREGATION_IADCS_TELEMETRY})
    Float angularVelocityY = 0.0f;

    @Parameter(
            name = PARAMETER_ANGULAR_VELOCITY_Z,
            description = "The angular velocity Z component",
            reportingEnabled = false,
            onGetFunction = "onGetAngularVelocityZ",
            readOnly = true,
            reportIntervalSeconds = 5,
            aggregations = {AGGREGATION_IADCS_TELEMETRY})
    Float angularVelocityZ = 0.0f;

    @Parameter(
            name = PARAMETER_SUN_VECTOR_X,
            description = "The sun vector X component",
            reportingEnabled = false,
            onGetFunction = "onGetSunVectorX",
            readOnly = true,
            reportIntervalSeconds = 5,
            aggregations = {AGGREGATION_IADCS_TELEMETRY})
    Float sunVectorX = 0.0f;

    @Parameter(
            name = PARAMETER_SUN_VECTOR_Y,
            description = "The sun vector Y component",
            reportingEnabled = false,
            onGetFunction = "onGetSunVectorY",
            readOnly = true,
            reportIntervalSeconds = 5,
            aggregations = {AGGREGATION_IADCS_TELEMETRY})
    Float sunVectorY = 0.0f;

    @Parameter(
            name = PARAMETER_SUN_VECTOR_Z,
            description = "The sun vector Z component",
            reportingEnabled = false,
            onGetFunction = "onGetSunVectorZ",
            readOnly = true,
            reportIntervalSeconds = 5,
            aggregations = {AGGREGATION_IADCS_TELEMETRY})
    Float sunVectorZ = 0.0f;

    @Parameter(name = "adcs.state-target", 
            description = "True when achieved desired pointing mode, false otherwise",
            reportingEnabled = false,
            onGetFunction = "onGetStateTarget",
            readOnly = true,
            reportIntervalSeconds = 5,
            aggregations = {AGGREGATION_IADCS_TELEMETRY})
    Boolean stateTarget = false;

    //------------ ADCS Actuators Telemetry Parameters ------------
    @Parameter(
            name = PARAMETER_MTQ_X,
            description = "The magnetorquers dipole moment X component",
            reportingEnabled = false,
            onGetFunction = "onGetMtqDipoleMomentX",
            readOnly = true,
            reportIntervalSeconds = 5,
            aggregations = {AGGREGATION_IADCS_TELEMETRY})
    Float mtqDipoleMomentX = 0.0f;

    @Parameter(
            name = PARAMETER_MTQ_Y,
            description = "The magnetorquers dipole moment Y component",
            reportingEnabled = false,
            onGetFunction = "onGetMtqDipoleMomentY",
            readOnly = true,
            reportIntervalSeconds = 5,
            aggregations = {AGGREGATION_IADCS_TELEMETRY})
    Float mtqDipoleMomentY = 0.0f;

    @Parameter(
            name = PARAMETER_MTQ_Z,
            description = "The magnetorquers dipole moment Z component",
            reportingEnabled = false,
            onGetFunction = "onGetMtqDipoleMomentZ",
            readOnly = true,
            reportIntervalSeconds = 5,
            aggregations = {AGGREGATION_IADCS_TELEMETRY})
    Float mtqDipoleMomentZ = 0.0f;

    @Parameter(name = "adcs.mtq-state", 
            description = "Current state of the magnetorquers",
            reportingEnabled = false,
            onGetFunction = "onGetMtqState",
            readOnly = true,
            reportIntervalSeconds = 5,
            aggregations = {AGGREGATION_IADCS_TELEMETRY})
    UInteger mtqState = new UInteger(0);
    //------------

    /**
     * Creates a new {@code PayloadsTestMCAdapter}.
     *
     * @param nmfProvider the NMF provider connector
     */
    public PayloadsTestMCAdapter(final NMFInterface nmfProvider) {
        this.defaultCameraResolution = new PixelResolution(
                new UInteger(defaultPictureWidth),
                new UInteger(defaultPictureHeight));
        actionsHandler = new PayloadsTestActionsHandler(this);
        this.nmf = nmfProvider;
    }

    private enum AttitudeModeEnum {
        IDLE, BDOT, SUNPOINTING, SINGLESPINNING, TARGETTRACKING, NADIRPOINTING, VECTORPOINTING
    }

    private UOctet attitudeModeToParamValue(AttitudeMode attitude) {
        AttitudeModeEnum modeEnum;
        if (attitude == null) {
            modeEnum = AttitudeModeEnum.IDLE;
        } else if (attitude instanceof AttitudeModeBDot) {
            modeEnum = AttitudeModeEnum.BDOT;
        } else if (attitude instanceof AttitudeModeSunPointing) {
            modeEnum = AttitudeModeEnum.SUNPOINTING;
        } else if (attitude instanceof AttitudeModeSingleSpinning) {
            modeEnum = AttitudeModeEnum.SINGLESPINNING;
        } else if (attitude instanceof AttitudeModeTargetTracking) {
            modeEnum = AttitudeModeEnum.TARGETTRACKING;
        } else if (attitude instanceof AttitudeModeNadirPointing) {
            modeEnum = AttitudeModeEnum.NADIRPOINTING;
        } else if (attitude instanceof AttitudeModeVectorPointing) {
            modeEnum = AttitudeModeEnum.VECTORPOINTING;
        } else {
            throw new IllegalArgumentException("Unrecognized attitude mode type!");
        }
        return new UOctet((short) modeEnum.ordinal());
    }

    @Override
    public void initialRegistrations(MCRegistration registration) {
        // call super for annotations to work!
        super.initialRegistrations(registration);

        registerParameters(registration);
    }

    private void registerParameters(MCRegistration registration) throws IllegalArgumentException {
        // ------------------ Parameters ------------------
        ParameterDefinitionList defsOther = new ParameterDefinitionList();

        defsOther.add(new ParameterDefinition(
                new Identifier(PARAMETER_ADCS_MODE),
                "The ADCS mode of operation",
                AttributeType.UOCTET, "", false, new Duration(0), null, false));

        registration.registerParameters(defsOther);
    }

    /**
     * Subscribe to supervisor parameters.
     *
     * @param supervisorURI the supervisor uri
     */
    public void subscribeToSupervisorParameters(URI supervisorURI) {
        if (supervisorURI != null && supervisorURI.getValue().startsWith("malspp")) {
            LOGGER.log(Level.INFO,
                    "The Central Directory service URI read is selecting"
                    + " 'malspp' as transport. The URI will be discarded."
                    + " To enable a better IPC communication, please enable"
                    + " the secondary transport protocol flag: "
                    + HelperMisc.SECONDARY_PROTOCOL);

            supervisorURI = null;
        }

        DirectoryConsumerServiceImpl centralDirectory = null;

        // Connect to the Central Directory service
        if (supervisorURI == null) {
            return;
        }
        try {
            centralDirectory = new DirectoryConsumerServiceImpl(supervisorURI);

            IdentifierList domain = new IdentifierList();
            domain.add(new Identifier("*"));
            ServiceInfo parameterCOM = ParameterHelper.PARAMETER_SERVICE;
            ServiceKey key = parameterCOM.getserviceKey();
            final ServiceId serviceId = new ServiceId(key.getAreaNumber(),
                    key.getServiceNumber(), key.getAreaVersion());
            final ServiceFilter sf = new ServiceFilter(
                    new Identifier(Const.NANOSAT_MO_SUPERVISOR_NAME),
                    domain, serviceId, null);
            final ProviderList supConnection = centralDirectory.getDirectoryStub().lookup(sf);

            try {
                final SingleConnectionDetails connectionDetails
                        = AppsLauncherManager.getSingleConnectionDetailsFromProviderList(supConnection);
                ParameterConsumerServiceImpl supervisorParameterService = new ParameterConsumerServiceImpl(
                        connectionDetails, null);

                IdentifierList eclipsedParameters = new IdentifierList();
                eclipsedParameters.add(new Identifier("CADC0884"));
                eclipsedParameters.add(new Identifier("CADC0886"));
                eclipsedParameters.add(new Identifier("CADC0888"));
                eclipsedParameters.add(new Identifier("CADC0890"));
                eclipsedParameters.add(new Identifier("CADC0892"));
                eclipsedParameters.add(new Identifier("CADC0894"));
                LongList payloadsTestIds = this.parameterService.listDefinition(eclipsedParameters, null);

                Map<String, Long> nameToId = new HashMap<>();
                for (int i = 0; i < eclipsedParameters.size(); ++i) {
                    nameToId.put(eclipsedParameters.get(i).getValue(), payloadsTestIds.get(i));
                }

                String parametersProp = System.getProperty(SUPERVISOR_PARAMETER_PROXY_PROP, null);

                IdentifierList supervisorParameters = new IdentifierList();
                if (parametersProp == null) {
                    supervisorParameters.add(new Identifier("SBD6682p"));
                    supervisorParameters.add(new Identifier("SBD6692p"));
                    supervisorParameters.add(new Identifier("SBD6702p"));
                    supervisorParameters.add(new Identifier("SBD6712p"));
                    supervisorParameters.add(new Identifier("SBD6722p"));
                    supervisorParameters.add(new Identifier("SBD6732p"));
                    supervisorParameters.add(new Identifier("SBD6742p"));
                    supervisorParameters.add(new Identifier("SBD6752p"));
                    supervisorParameters.add(new Identifier("SBD6762p"));
                    supervisorParameters.add(new Identifier("SBD6772p"));
                    supervisorParameters.add(new Identifier("SBD6862p"));
                    supervisorParameters.add(new Identifier("SBD6872p"));
                } else {
                    parametersProp = parametersProp.replace("\"", "");
                    String[] parameters = parametersProp.split(",");
                    for (String parameter : parameters) {
                        supervisorParameters.add(new Identifier(parameter.trim()));
                    }
                }

                IdentifierList parameterNames = new IdentifierList();
                parameterNames.addAll(supervisorParameters);
                parameterNames.addAll(eclipsedParameters);
                LongList supervisorIds = new LongList();
                try {
                    supervisorIds = supervisorParameterService.getParameterStub().listDefinition(parameterNames);
                } catch (MOErrorException e) {
                    if (e.getErrorNumber().equals(MALHelper.UNKNOWN_ERROR_NUMBER)) {
                        UIntegerList unknownParams = (UIntegerList) e.getExtraInformation();
                        for (UInteger index : unknownParams) {
                            parameterNames.set((int) index.getValue(), null);
                        }
                        parameterNames.removeIf(Objects::isNull);

                        if (!parameterNames.isEmpty()) {
                            supervisorIds = supervisorParameterService
                                    .getParameterStub()
                                    .listDefinition(parameterNames);
                        }
                    }
                }

                supervisorParameterService.getParameterStub().enableReporting(true, supervisorIds);

                Identifier subscriptionId = new Identifier("PayloadsTestSupervisorSubscription");
                Subscription subscription = new Subscription(subscriptionId);

                ParameterAdapter adapter = new ParameterAdapter() {
                    @Override
                    public void monitorValueNotifyReceived(
                            MALMessageHeader msgHeader,
                            Identifier subscriptionId,
                            UpdateHeader updateHeader,
                            MonitorValueSubscriptionKeys keys,
                            ParameterValue parameterValue,
                            Map qosProperties) {

                        String parameterName = keys.getName().toString();
                        Attribute value = parameterValue.getRawValue();
                        Long id = nameToId.get(parameterName);
                        if (id != null) {
                            // The parameter of this App has the name of the one of the Supervisor
                            IdentifierList names = new IdentifierList();
                            names.add(new Identifier(parameterName));
                            ParameterRawValueList values = new ParameterRawValueList();
                            values.add(new ParameterRawValue(id, value));
                            PayloadsTestMCAdapter.this.onSetValue(names, values);
                        } else if (supervisorTMPollingEnabled) {
                            System.out.println(parameterName + " - " + value.toString());
                        }
                    }
                };
                supervisorParameterService.getParameterStub()
                        .monitorValueRegister(subscription, adapter);
            } catch (IOException | MALException | MOErrorException ex) {
                LOGGER.log(Level.SEVERE,
                        "Could not retrieve supervisor COM Parameter service"
                        + " details from the Central Directory.", ex);
            }
            centralDirectory.closeConnection();
        } catch (MALException | MalformedURLException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
        } catch (MOErrorException ex) {
            LOGGER.log(Level.SEVERE, "Could not connect to the Central Directory service! Maybe it is down...");
        }

    }

    //-------------------------------------- onGet Functions----------------------------------------
    /**
     * Supplies the eclipsed parameter value.
     */
    public void onGetEclipsed() {
        eclipsed = IPD1Theta < ECLIPSED_EPSILON
                && IPD2Theta < ECLIPSED_EPSILON
                && IPD3Theta < ECLIPSED_EPSILON
                && IPD4Theta < ECLIPSED_EPSILON
                && IPD5Theta < ECLIPSED_EPSILON
                && IPD6Theta < ECLIPSED_EPSILON;
    }

    /**
     * Logs that a device gave no value. An MO error is an answer of the
     * service, such as a GPS without a fix, so it is a warning without a stack
     * trace: a parameter that is polled would otherwise flood the log.
     *
     * @param device The device that was asked.
     * @param error The error that the service answered.
     */
    private static void logNoValue(final String device, final MOErrorException error) {
        // The name of the error says what happened: many errors carry no message
        LOGGER.log(Level.WARNING, "The {0} gave no value: {1}",
                new Object[]{device, error.toString()});
    }

    /**
     * Logs that a device could not be asked for a value.
     *
     * @param device The device that was asked.
     * @param ex Why it could not be asked.
     */
    private static void logNotAsked(final String device, final Exception ex) {
        LOGGER.log(Level.SEVERE, "The {0} could not be asked for a value: {1}",
                new Object[]{device, ex.getMessage()});
    }

    /**
     * On gps sats in view.
     */
    public void onGPSSatsInView() {
        final Semaphore sem = new Semaphore(0);
        class GPSAdapterImpl extends GPSAdapter {

            @Override
            public void getSatellitesInfoResponseReceived(MALMessageHeader msgHeader,
                    SatelliteInfoList gpsSatellitesInfo, java.util.Map qosProperties) {
                GPS_NumberOfSatellitesInView = gpsSatellitesInfo.size();
                sem.release();
            }

            @Override
            public void getSatellitesInfoAckErrorReceived(MALMessageHeader msgHeader,
                    org.ccsds.moims.mo.mal.MOErrorException error, java.util.Map qosProperties) {
                logNoValue("GPS", error);
                GPS_NumberOfSatellitesInView = null;
                sem.release();
            }

            @Override
            public void getSatellitesInfoResponseErrorReceived(
                    org.ccsds.moims.mo.mal.transport.MALMessageHeader msgHeader,
                    org.ccsds.moims.mo.mal.MOErrorException error, java.util.Map qosProperties) {
                logNoValue("GPS", error);
                GPS_NumberOfSatellitesInView = null;
                sem.release();
            }
        }

        // Nothing answers a request that was not sent, so it is not waited for
        try {
            GPSStub gps = nmf.getPlatformServices().getGPSService();
            gps.getSatellitesInfo(new GPSAdapterImpl());
        } catch (MOErrorException ex) {
            logNoValue("GPS", ex);
            GPS_NumberOfSatellitesInView = null;
            return;
        } catch (MALException ex) {
            logNotAsked("GPS", ex);
            GPS_NumberOfSatellitesInView = null;
            return;
        } catch (IOException ex) {
            logNotAsked("GPS", ex);
            GPS_NumberOfSatellitesInView = null;
            return;
        } catch (NMFException ex) {
            logNotAsked("GPS", ex);
            GPS_NumberOfSatellitesInView = null;
            return;
        }

        try {
            sem.acquire();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            GPS_NumberOfSatellitesInView = null;
        }
    }

    /**
     * Supplies the latitude parameter value.
     */
    public void onGetLatitude() {
        try {
            GPSStub gps = nmf.getPlatformServices().getGPSService();
            GPS_Latitude = gps.getLastKnownPosition().getPosition().getLatitude();
        } catch (MOErrorException ex) {
            logNoValue("GPS", ex);
            GPS_Latitude = null;
        } catch (MALException ex) {
            logNotAsked("GPS", ex);
            GPS_Latitude = null;
        } catch (IOException ex) {
            logNotAsked("GPS", ex);
            GPS_Latitude = null;
        } catch (NMFException ex) {
            logNotAsked("GPS", ex);
            GPS_Latitude = null;
        }
    }

    /**
     * Supplies the longitude parameter value.
     */
    public void onGetLongitude() {
        try {
            GPSStub gps = nmf.getPlatformServices().getGPSService();
            GPS_Longitude = gps.getLastKnownPosition().getPosition().getLongitude();
        } catch (MOErrorException ex) {
            logNoValue("GPS", ex);
            GPS_Longitude = null;
        } catch (MALException ex) {
            logNotAsked("GPS", ex);
            GPS_Longitude = null;
        } catch (IOException ex) {
            logNotAsked("GPS", ex);
            GPS_Longitude = null;
        } catch (NMFException ex) {
            logNotAsked("GPS", ex);
            GPS_Longitude = null;
        }
    }

    /**
     * Supplies the altitude parameter value.
     */
    public void onGetAltitude() {
        final Semaphore sem = new Semaphore(0);
        final PositionList pos = new PositionList();
        class AdapterImpl extends GPSAdapter {

            @Override
            public void getPositionResponseReceived(MALMessageHeader msgHeader, Position position,
                    Map qosProperties) {
                pos.add(position);
                sem.release();
            }

            @Override
            public void getPositionAckErrorReceived(MALMessageHeader msgHeader,
                    MOErrorException error, Map qosProperties) {
                logNoValue("GPS", error);
                sem.release();
            }

            @Override
            public void getPositionResponseErrorReceived(MALMessageHeader msgHeader,
                    MOErrorException error, Map qosProperties) {
                logNoValue("GPS", error);
                sem.release();
            }
        }

        // An error answer releases the wait as well, and leaves no position
        GPS_Altitude = null;
        try {
            nmf.getPlatformServices().getGPSService().getPosition(new AdapterImpl());
            sem.acquire();
            if (!pos.isEmpty()) {
                GPS_Altitude = pos.get(0).getAltitude();
            }
        } catch (MOErrorException ex) {
            logNoValue("GPS", ex);
        } catch (MALException ex) {
            logNotAsked("GPS", ex);
        } catch (IOException ex) {
            logNotAsked("GPS", ex);
        } catch (NMFException ex) {
            logNotAsked("GPS", ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Supplies the gps elapsed time parameter value.
     */
    public void onGetGPSElapsedTime() {
        try {
            GPSStub gps = nmf.getPlatformServices().getGPSService();
            GPS_ElapsedTime = gps.getLastKnownPosition().getElapsedTime();
        } catch (MOErrorException ex) {
            logNoValue("GPS", ex);
            GPS_ElapsedTime = null;
        } catch (MALException ex) {
            logNotAsked("GPS", ex);
            GPS_ElapsedTime = null;
        } catch (IOException ex) {
            logNotAsked("GPS", ex);
            GPS_ElapsedTime = null;
        } catch (NMFException ex) {
            logNotAsked("GPS", ex);
            GPS_ElapsedTime = null;
        }
    }

    /**
     * Returns the magnetic field that the ADCS measures, or null if it gave
     * none.
     */
    private VectorF3D magneticField() {
        try {
            AutonomousADCSStub adcs = nmf.getPlatformServices().getAutonomousADCSService();
            AttitudeTelemetry telemetry = adcs.getStatus().getAttitudeTelemetry();
            return telemetry.getMagneticField();
        } catch (MOErrorException ex) {
            logNoValue("ADCS", ex);
        } catch (MALException ex) {
            logNotAsked("ADCS", ex);
        } catch (IOException ex) {
            logNotAsked("ADCS", ex);
        } catch (NMFException ex) {
            logNotAsked("ADCS", ex);
        }
        return null;
    }

    /**
     * Supplies the magnetic field x parameter value.
     */
    public void onGetMagneticField_X() {
        VectorF3D field = magneticField();
        MagneticField_X = field == null ? null : field.getX();
    }

    /**
     * Supplies the magnetic field y parameter value.
     */
    public void onGetMagneticField_Y() {
        VectorF3D field = magneticField();
        MagneticField_Y = field == null ? null : field.getY();
    }

    /**
     * Supplies the magnetic field z parameter value.
     */
    public void onGetMagneticField_Z() {
        VectorF3D field = magneticField();
        MagneticField_Z = field == null ? null : field.getZ();
    }

    /**
     * Supplies the pictures taken parameter value.
     */
    public void onGetPicturesTaken() {
        NumberOfPicturesTaken = picturesTaken.get();
    }

    /**
     * Supplies the attitude quat a parameter value.
     */
    public void onGetAttitudeQuatA() {
        try {
            AutonomousADCSStub adcs = nmf.getPlatformServices().getAutonomousADCSService();
            AttitudeTelemetry telemetry = adcs.getStatus().getAttitudeTelemetry();
            attitudeQuatA = telemetry.getAttitude().getA();
        } catch (MOErrorException | MALException
                | IOException | NMFException e) {
            LOGGER.log(Level.SEVERE, null, e);
            attitudeQuatA = null;
        }
    }

    /**
     * Supplies the attitude quat b parameter value.
     */
    public void onGetAttitudeQuatB() {
        try {
            AutonomousADCSStub adcs = nmf.getPlatformServices().getAutonomousADCSService();
            AttitudeTelemetry telemetry = adcs.getStatus().getAttitudeTelemetry();
            attitudeQuatB = telemetry.getAttitude().getB();
        } catch (MOErrorException | MALException
                | IOException | NMFException e) {
            LOGGER.log(Level.SEVERE, null, e);
            attitudeQuatB = null;
        }
    }

    /**
     * Supplies the attitude quat c parameter value.
     */
    public void onGetAttitudeQuatC() {
        try {
            AutonomousADCSStub adcs = nmf.getPlatformServices().getAutonomousADCSService();
            AttitudeTelemetry telemetry = adcs.getStatus().getAttitudeTelemetry();
            attitudeQuatC = telemetry.getAttitude().getC();
        } catch (MOErrorException | MALException
                | IOException | NMFException e) {
            LOGGER.log(Level.SEVERE, null, e);
            attitudeQuatC = null;
        }
    }

    /**
     * Supplies the attitude quat d parameter value.
     */
    public void onGetAttitudeQuatD() {
        try {
            AutonomousADCSStub adcs = nmf.getPlatformServices().getAutonomousADCSService();
            AttitudeTelemetry telemetry = adcs.getStatus().getAttitudeTelemetry();
            attitudeQuatD = telemetry.getAttitude().getD();
        } catch (MOErrorException | MALException
                | IOException | NMFException e) {
            LOGGER.log(Level.SEVERE, null, e);
            attitudeQuatD = null;
        }
    }

    /**
     * Supplies the angular velocity x parameter value.
     */
    public void onGetAngularVelocityX() {
        try {
            AutonomousADCSStub adcs = nmf.getPlatformServices().getAutonomousADCSService();
            AttitudeTelemetry telemetry = adcs.getStatus().getAttitudeTelemetry();
            angularVelocityX = telemetry.getAngularVelocity().getX();
        } catch (MOErrorException | MALException
                | IOException | NMFException e) {
            LOGGER.log(Level.SEVERE, null, e);
            angularVelocityX = null;
        }
    }

    /**
     * Supplies the angular velocity y parameter value.
     */
    public void onGetAngularVelocityY() {
        try {
            AutonomousADCSStub adcs = nmf.getPlatformServices().getAutonomousADCSService();
            AttitudeTelemetry telemetry = adcs.getStatus().getAttitudeTelemetry();
            angularVelocityY = telemetry.getAngularVelocity().getY();
        } catch (MOErrorException | MALException
                | IOException | NMFException e) {
            LOGGER.log(Level.SEVERE, null, e);
            angularVelocityY = null;
        }
    }

    /**
     * Supplies the angular velocity z parameter value.
     */
    public void onGetAngularVelocityZ() {
        try {
            AutonomousADCSStub adcs = nmf.getPlatformServices().getAutonomousADCSService();
            AttitudeTelemetry telemetry = adcs.getStatus().getAttitudeTelemetry();
            angularVelocityZ = telemetry.getAngularVelocity().getZ();
        } catch (MOErrorException | MALException
                | IOException | NMFException e) {
            LOGGER.log(Level.SEVERE, null, e);
            angularVelocityZ = null;
        }
    }

    /**
     * Supplies the sun vector x parameter value.
     */
    public void onGetSunVectorX() {
        try {
            AutonomousADCSStub adcs = nmf.getPlatformServices().getAutonomousADCSService();
            AttitudeTelemetry telemetry = adcs.getStatus().getAttitudeTelemetry();
            sunVectorX = telemetry.getSunVector().getX();
        } catch (MOErrorException | MALException
                | IOException | NMFException e) {
            LOGGER.log(Level.SEVERE, null, e);
            sunVectorX = null;
        }
    }

    /**
     * Supplies the sun vector y parameter value.
     */
    public void onGetSunVectorY() {
        try {
            AutonomousADCSStub adcs = nmf.getPlatformServices().getAutonomousADCSService();
            AttitudeTelemetry telemetry = adcs.getStatus().getAttitudeTelemetry();
            sunVectorY = telemetry.getSunVector().getY();
        } catch (MOErrorException | MALException
                | IOException | NMFException e) {
            LOGGER.log(Level.SEVERE, null, e);
            sunVectorY = null;
        }
    }

    /**
     * Supplies the sun vector z parameter value.
     */
    public void onGetSunVectorZ() {
        try {
            AutonomousADCSStub adcs = nmf.getPlatformServices().getAutonomousADCSService();
            AttitudeTelemetry telemetry = adcs.getStatus().getAttitudeTelemetry();
            sunVectorZ = telemetry.getSunVector().getZ();
        } catch (MOErrorException | MALException
                | IOException | NMFException e) {
            LOGGER.log(Level.SEVERE, null, e);
            sunVectorZ = null;
        }
    }

    /**
     * Supplies the state target parameter value.
     */
    public void onGetStateTarget() {
        try {
            AutonomousADCSStub adcs = nmf.getPlatformServices().getAutonomousADCSService();
            AttitudeTelemetry telemetry = adcs.getStatus().getAttitudeTelemetry();
            stateTarget = telemetry.getStateTarget();
        } catch (MOErrorException | MALException
                | IOException | NMFException e) {
            LOGGER.log(Level.SEVERE, null, e);
            stateTarget = null;
        }
    }

    /**
     * Supplies the mtq dipole moment x parameter value.
     */
    public void onGetMtqDipoleMomentX() {
        try {
            AutonomousADCSStub adcs = nmf.getPlatformServices().getAutonomousADCSService();
            ActuatorsTelemetry telemetry = adcs.getStatus().getActuatorsTelemetry();
            mtqDipoleMomentX = telemetry.getMtqDipoleMoment().getX();
        } catch (MOErrorException | MALException
                | IOException | NMFException e) {
            LOGGER.log(Level.SEVERE, null, e);
            mtqDipoleMomentX = null;
        }
    }

    /**
     * Supplies the mtq dipole moment y parameter value.
     */
    public void onGetMtqDipoleMomentY() {
        try {
            AutonomousADCSStub adcs = nmf.getPlatformServices().getAutonomousADCSService();
            ActuatorsTelemetry telemetry = adcs.getStatus().getActuatorsTelemetry();
            mtqDipoleMomentY = telemetry.getMtqDipoleMoment().getY();
        } catch (MOErrorException | MALException
                | IOException | NMFException e) {
            LOGGER.log(Level.SEVERE, null, e);
            mtqDipoleMomentY = null;
        }
    }

    /**
     * Supplies the mtq dipole moment z parameter value.
     */
    public void onGetMtqDipoleMomentZ() {
        try {
            AutonomousADCSStub adcs = nmf.getPlatformServices().getAutonomousADCSService();
            ActuatorsTelemetry telemetry = adcs.getStatus().getActuatorsTelemetry();
            mtqDipoleMomentZ = telemetry.getMtqDipoleMoment().getZ();
        } catch (MOErrorException | MALException
                | IOException | NMFException e) {
            LOGGER.log(Level.SEVERE, null, e);
            mtqDipoleMomentZ = null;
        }
    }

    /**
     * Supplies the mtq state parameter value.
     */
    public void onGetMtqState() {
        try {
            AutonomousADCSStub adcs = nmf.getPlatformServices().getAutonomousADCSService();
            ActuatorsTelemetry telemetry = adcs.getStatus().getActuatorsTelemetry();
            mtqState = new UInteger(telemetry.getMtqState().getValue());
        } catch (MOErrorException | MALException
                | IOException | NMFException | NullPointerException e) {
            LOGGER.log(Level.SEVERE, null, e);
            mtqState = null;
        }
    }

    //----------------------------------- Actions ---------------------------------------------------
    /**
     * Executes the adcs sun pointing mode action.
     *
     * @param executionId the action instance object id
     * @param interaction the MAL interaction context
     * @param holdDuration the hold duration
      * @throws ExecutionFailedException if the action execution fails
     */
    @Action(name = "adcs.mode.sun-pointing", description = "Changes the spacecraft's attitude to sun pointing mode.")
    public void adcs_SunPointingMode(Long executionId,
            MALInteraction interaction,
            @ActionParameter(name = "Hold Duration", rawUnit = "seconds") Duration holdDuration)
            throws ExecutionFailedException {
        actionsHandler.executeAdcsModeAction(
                holdDuration, new AttitudeModeSunPointing(), this);
    }

    /**
     * Executes the adcs nadir pointing mode action.
     *
     * @param executionId the action instance object id
     * @param interaction the MAL interaction context
     * @param holdDuration the hold duration
      * @throws ExecutionFailedException if the action execution fails
     */
    @Action(name = "adcs.mode.nadir-pointing", description = "Changes the spacecraft's attitude to nadir pointing mode.")
    public void adcs_NadirPointingMode(Long executionId,
            MALInteraction interaction,
            @ActionParameter(name = "Hold Duration", rawUnit = "seconds") Duration holdDuration)
            throws ExecutionFailedException {
        actionsHandler.executeAdcsModeAction(
                holdDuration, new AttitudeModeNadirPointing(), this);
    }

    /**
     * Executes the adcs vector pointing mode action.
     *
     * @param executionId the action instance object id
     * @param interaction the MAL interaction context
     * @param holdDuration the hold duration
     * @param x the x
     * @param y the y
     * @param z the z
     * @param margin the margin
      * @throws ExecutionFailedException if the action execution fails
     */
    @Action(name = "adcs.mode.vector-pointing", description = "Changes the spacecraft's attitude to vector pointing mode.")
    public void adcs_VectorPointingMode(Long executionId,
            MALInteraction interaction,
            @ActionParameter(name = "Hold Duration", rawUnit = "seconds") Duration holdDuration,
            @ActionParameter(name = "X", rawUnit = "degree") float x,
            @ActionParameter(name = "Y", rawUnit = "degree") float y,
            @ActionParameter(name = "Z", rawUnit = "degree") float z,
            @ActionParameter(name = "margin", rawUnit = "degree") float margin)
            throws ExecutionFailedException {
        actionsHandler.executeAdcsModeAction(holdDuration,
                new AttitudeModeVectorPointing(new VectorF3D(x, y, z), margin), this);
    }

    /**
     * Executes the adcs inertial pointing mode action.
     *
     * @param executionId the action instance object id
     * @param interaction the MAL interaction context
     * @param holdDuration the hold duration
     * @param losx the losx
     * @param losy the losy
     * @param losz the losz
     * @param flightx the flightx
     * @param flighty the flighty
     * @param flightz the flightz
     * @param quatA the quat a
     * @param quatB the quat b
     * @param quatC the quat c
     * @param quatD the quat d
      * @throws ExecutionFailedException if the action execution fails
     */
    @Action(name = "adcs.mode.inertial-pointing", description = "Changes the spacecraft's attitude to inertial pointing mode")
    public void adcs_InertialPointingMode(Long executionId,
            MALInteraction interaction,
            @ActionParameter(name = "Hold Duration", rawUnit = "seconds") Duration holdDuration,
            @ActionParameter(name = "losX", rawUnit = "degree") float losx,
            @ActionParameter(name = "losY", rawUnit = "degree") float losy,
            @ActionParameter(name = "losZ", rawUnit = "degree") float losz,
            @ActionParameter(name = "flightX", rawUnit = "degree") float flightx,
            @ActionParameter(name = "flightY", rawUnit = "degree") float flighty,
            @ActionParameter(name = "flightZ", rawUnit = "degree") float flightz,
            @ActionParameter(name = "quatA", rawUnit = "") float quatA,
            @ActionParameter(name = "quatB", rawUnit = "") float quatB,
            @ActionParameter(name = "quatC", rawUnit = "") float quatC,
            @ActionParameter(name = "quatD", rawUnit = "") float quatD)
            throws ExecutionFailedException {
        actionsHandler.executeAdcsModeAction(holdDuration, new AttitudeModeInertialPointing(new VectorF3D(losx,
                losy, losz), new VectorF3D(flightx, flighty, flightz), new Quaternion(quatA, quatB, quatC, quatD)), this);
    }

    /**
     * Executes the adcs b dot mode action.
     *
     * @param executionId the action instance object id
     * @param interaction the MAL interaction context
     * @param holdDuration the hold duration
      * @throws ExecutionFailedException if the action execution fails
     */
    @Action(name = "adcs.mode.b-dot", description = "Changes the spacecraft's attitude to BDot mode")
    public void adcs_BDotMode(Long executionId, MALInteraction interaction,
            @ActionParameter(name = "Hold Duration", rawUnit = "seconds") Duration holdDuration)
            throws ExecutionFailedException {
        actionsHandler.executeAdcsModeAction(holdDuration, new AttitudeModeBDot(), this);
    }

    /**
     * Executes the adcs target tracking mode action.
     *
     * @param executionId the action instance object id
     * @param interaction the MAL interaction context
     * @param holdDuration the hold duration
     * @param latitude the latitude
     * @param longitude the longitude
      * @throws ExecutionFailedException if the action execution fails
     */
    @Action(name = "adcs.mode.target-tracking", description = "Changes the spacecraft's attitude to target tracking mode")
    public void adcs_TargetTrackingMode(Long executionId,
            MALInteraction interaction,
            @ActionParameter(name = "Hold Duration", rawUnit = "seconds") Duration holdDuration,
            @ActionParameter(name = "Latitude", rawUnit = "degree") Float latitude,
            @ActionParameter(name = "Longitude", rawUnit = "degree") Float longitude)
            throws ExecutionFailedException {
        actionsHandler.executeAdcsModeAction(holdDuration,
                new AttitudeModeTargetTracking(latitude, longitude), this);
    }

    /**
     * Executes the adcs single spinning mode action.
     *
     * @param executionId the action instance object id
     * @param interaction the MAL interaction context
     * @param holdDuration the hold duration
     * @param bodyAxisX the body axis x
     * @param bodyAxisY the body axis y
     * @param bodyAxisZ the body axis z
     * @param angularVelocity the angular velocity
      * @throws ExecutionFailedException if the action execution fails
     */
    @Action(name = "adcs.mode.single-spinning", description = "Changes the spacecraft's attitude to single spinning mode")
    public void adcs_SingleSpinningMode(Long executionId,
            MALInteraction interaction,
            @ActionParameter(name = "Hold Duration", rawUnit = "seconds") Duration holdDuration,
            @ActionParameter(name = "Body Axis X") Float bodyAxisX,
            @ActionParameter(name = "Body Axis Y") Float bodyAxisY,
            @ActionParameter(name = "Body Axis Z") Float bodyAxisZ,
            @ActionParameter(name = "Angular Velocity") Float angularVelocity)
            throws ExecutionFailedException {
        actionsHandler.executeAdcsModeAction(holdDuration,
                new AttitudeModeSingleSpinning(
                        new VectorF3D(bodyAxisX, bodyAxisY, bodyAxisZ),
                        angularVelocity), this);
    }

    /**
     * Executes the adcs unset attitude action.
     *
     * @param executionId the action instance object id
     * @param interaction the MAL interaction context
     * @throws ExecutionFailedException if the operation fails
     */
    @Action(name = "adcs.mode.unset-attitude", description = "Unsets the spacecraft's attitude.")
    public void adcs_UnsetAttitude(Long executionId,
            MALInteraction interaction) throws ExecutionFailedException {
        actionsHandler.executeAdcsModeAction(null, null, this);
    }

    /**
     * Executes the schedule take picture jpg action.
     *
     * @param executionId the action instance object id
     * @param interaction the MAL interaction context
     * @param acquisitionDelay the acquisition delay
     */
    @Action(name = "camera.schedule-take-picture.jpg", description = "Schedule JPG picture acquisition.")
    public void scheduleTakePictureJPG(Long executionId,
            MALInteraction interaction,
            @ActionParameter(name = "Execution delay") Duration acquisitionDelay) {
        actionsHandler.scheduleTakePicture(executionId,
                interaction, acquisitionDelay, PictureFormat.JPG, false);
    }

    /**
     * Executes the schedule take picture auto exposed jpg action.
     *
     * @param executionId the action instance object id
     * @param interaction the MAL interaction context
     * @param acquisitionDelay the acquisition delay
     */
    @Action(name = "camera.schedule-take-picture-auto-exposed.jpg", description = "Schedule JPG picture acquisition.")
    public void scheduleTakePictureAutoExposedJPG(Long executionId,
            MALInteraction interaction,
            @ActionParameter(name = "Execution delay") Duration acquisitionDelay) {
        actionsHandler.scheduleTakePicture(executionId,
                interaction, acquisitionDelay, PictureFormat.JPG, true);
    }

    /**
     * Executes the take picture raw action.
     *
     * @param executionId the action instance object id
     * @param interaction the MAL interaction context
      * @throws ExecutionFailedException if the action execution fails
     */
    @Action(description = "Uses the NMF Camera service to take a picture in RAW format.",
            stepCount = PayloadsTestActionsHandler.TOTAL_STAGES)
    public void takePicture_RAW(Long executionId, MALInteraction interaction)
            throws ExecutionFailedException {
        actionsHandler.takePicture(executionId, interaction, PictureFormat.RAW);
    }

    /**
     * Executes the take picture jpg action.
     *
     * @param executionId the action instance object id
     * @param interaction the MAL interaction context
      * @throws ExecutionFailedException if the action execution fails
     */
    @Action(description = "Uses the NMF Camera service to take a picture in JPG format.",
            stepCount = PayloadsTestActionsHandler.TOTAL_STAGES)
    public void takePicture_JPG(Long executionId, MALInteraction interaction)
            throws ExecutionFailedException {
        actionsHandler.takePicture(executionId, interaction, PictureFormat.JPG);
    }

    /**
     * Executes the take picture bmp action.
     *
     * @param executionId the action instance object id
     * @param interaction the MAL interaction context
      * @throws ExecutionFailedException if the action execution fails
     */
    @Action(description = "Uses the NMF Camera service to take a picture in BMP format.",
            stepCount = PayloadsTestActionsHandler.TOTAL_STAGES)
    public void takePicture_BMP(Long executionId, MALInteraction interaction)
            throws ExecutionFailedException {
        actionsHandler.takePicture(executionId, interaction, PictureFormat.BMP);
    }

    /**
     * Executes the take auto exposed picture raw action.
     *
     * @param executionId the action instance object id
     * @param interaction the MAL interaction context
     * @throws ExecutionFailedException if the operation fails
     */
    @Action(description = "Uses the NMF Camera service to take an auto exposed picture in RAW format.",
            stepCount = PayloadsTestActionsHandler.TOTAL_STAGES)
    public void takeAutoExposedPicture_RAW(Long executionId,
            MALInteraction interaction) throws ExecutionFailedException {
        actionsHandler.takeAutoExposedPicture(executionId, interaction,
                PictureFormat.RAW);
    }

    /**
     * Executes the take auto exposed picture jpg action.
     *
     * @param executionId the action instance object id
     * @param interaction the MAL interaction context
     * @throws ExecutionFailedException if the operation fails
     */
    @Action(description = "Uses the NMF Camera service to take an auto exposed picture in JPG format.",
            stepCount = PayloadsTestActionsHandler.TOTAL_STAGES)
    public void takeAutoExposedPicture_JPG(Long executionId,
            MALInteraction interaction) throws ExecutionFailedException {
        actionsHandler.takeAutoExposedPicture(executionId, interaction,
                PictureFormat.JPG);
    }

    /**
     * Executes the take auto exposed picture bmp action.
     *
     * @param executionId the action instance object id
     * @param interaction the MAL interaction context
     * @throws ExecutionFailedException if the operation fails
     */
    @Action(description = "Uses the NMF Camera service to take an auto exposed picture in BMP format.",
            stepCount = PayloadsTestActionsHandler.TOTAL_STAGES)
    public void takeAutoExposedPicture_BMP(Long executionId,
            MALInteraction interaction) throws ExecutionFailedException {
        actionsHandler.takeAutoExposedPicture(executionId, interaction,
                PictureFormat.BMP);
    }

    /**
     * Executes the power on device action.
     *
     * @param executionId the action instance object id
     * @param interaction the MAL interaction context
     * @param deviceType the device type
     * @throws ExecutionFailedException if the operation fails
     */
    @Action(name = "power.on-device", description = "Use NMF PowerControl to switch a device On.")
    public void powerOnDevice(Long executionId,
            MALInteraction interaction,
            @ActionParameter(name = "DeviceType") UInteger deviceType) throws ExecutionFailedException {
        actionsHandler.setDeviceState(executionId,
                interaction, deviceType, true);
    }

    /**
     * Executes the power off device action.
     *
     * @param executionId the action instance object id
     * @param interaction the MAL interaction context
     * @param deviceType the device type
     * @throws ExecutionFailedException if the operation fails
     */
    @Action(name = "power.off-device", description = "Use NMF PowerControl to switch a device Off.")
    public void powerOffDevice(Long executionId,
            MALInteraction interaction,
            @ActionParameter(name = "DeviceType") UInteger deviceType) throws ExecutionFailedException {
        actionsHandler.setDeviceState(executionId,
                interaction, deviceType, false);
    }

    /**
     * Executes the record opt rx data action.
     *
     * @param executionId the action instance object id
     * @param interaction the MAL interaction context
     * @throws ExecutionFailedException if the operation fails
     */
    @Action(name = "optical-rx.record-opt-rx-data", description = "Record Optical RX samples.")
    public void recordOptRXData(Long executionId,
            MALInteraction interaction) throws ExecutionFailedException {
        try {
            nmf.getPlatformServices().getOpticalDataReceiverService()
                    .recordSamples(new Duration(5),
                            new PayloadsTestOpticalDataHandler());
        } catch (MOErrorException | MALException | IOException | NMFException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
            throw new ExecutionFailedException("Failed to record optical RX data: " + ex.getMessage());
        }
    }

    /**
     * Executes the record sdr data action.
     *
     * @param executionId the action instance object id
     * @param interaction the MAL interaction context
      * @throws ExecutionFailedException if the action execution fails
     */
    @Action(name = "sdr.record-sdr-data", description = "Record SDR samples.")
    public void recordSDRData(Long executionId, MALInteraction interaction)
            throws ExecutionFailedException {
        actionsHandler.recordSDRData(executionId, interaction);
    }

    /**
     * Start adcs attitude monitoring.
     */
    public void startAdcsAttitudeMonitoring() {
        try {
            // Subscribe monitorAttitude
            nmf.getPlatformServices().getAutonomousADCSService()
                    .monitorAttitudeRegister(
                            ConnectionConsumer.subscriptionWildcardRandom(),
                            new ADCSDataHandler());
            nmf.getPlatformServices().getAutonomousADCSService()
                    .enableMonitoring(true, ATTITUDE_MONITORING_INTERVAL);
        } catch (IOException | MOErrorException
                | MALException | NMFException ex) {
            LOGGER.log(Level.SEVERE,
                    "Error when setting up attitude monitoring.", ex);
        }
    }

    /**
     * ADCS Data Handler.
     */
    public class ADCSDataHandler extends AutonomousADCSAdapter {
        /**
         * Default constructor.
         */
        public ADCSDataHandler() {
        }


        @Override
        public void monitorAttitudeNotifyReceived(
                final MALMessageHeader msgHeader,
                final Identifier lIdentifier,
                final UpdateHeader lUpdateHeader,
                MonitorAttitudeSubscriptionKeys keys,
                org.ccsds.moims.mo.platform.structures.AttitudeTelemetry attitudeTm,
                org.ccsds.moims.mo.platform.structures.ActuatorsTelemetry actuatorsTm,
                org.ccsds.moims.mo.mal.structures.Duration remainingDuration,
                org.ccsds.moims.mo.platform.structures.AttitudeMode activeAttitudeMode,
                final Map qosp) {
            LOGGER.log(Level.FINE, "Received monitorAttitude notify");
            try {
                VectorF3D sunVector = attitudeTm.getSunVector();
                VectorF3D magneticField = attitudeTm.getMagneticField();
                VectorF3D angularVelocity = attitudeTm.getAngularVelocity();
                Quaternion attitude = attitudeTm.getAttitude();
                //attMode = AttitudeMode.NADIRPOINTING;
                nmf.pushParameterValue(PARAMETER_SUN_VECTOR_X, sunVector.getX());
                nmf.pushParameterValue(PARAMETER_SUN_VECTOR_Y, sunVector.getY());
                nmf.pushParameterValue(PARAMETER_SUN_VECTOR_Z, sunVector.getZ());

                nmf.pushParameterValue(PARAMETER_MAG_X, magneticField.getX());
                nmf.pushParameterValue(PARAMETER_MAG_Y, magneticField.getY());
                nmf.pushParameterValue(PARAMETER_MAG_Z, magneticField.getZ());

                nmf.pushParameterValue(PARAMETER_ANGULAR_VELOCITY_X, angularVelocity.getX());
                nmf.pushParameterValue(PARAMETER_ANGULAR_VELOCITY_Y, angularVelocity.getY());
                nmf.pushParameterValue(PARAMETER_ANGULAR_VELOCITY_Z, angularVelocity.getZ());

                nmf.pushParameterValue(PARAMETER_ATTITUDE_Q_A, attitude.getA());
                nmf.pushParameterValue(PARAMETER_ATTITUDE_Q_B, attitude.getB());
                nmf.pushParameterValue(PARAMETER_ATTITUDE_Q_C, attitude.getC());
                nmf.pushParameterValue(PARAMETER_ATTITUDE_Q_D, attitude.getD());
            } catch (NMFException ex) {
                LOGGER.log(Level.SEVERE, "Error when propagating Sensors TM", ex);
            }
            try {
                VectorF3D mtqDipoleMoment = actuatorsTm.getMtqDipoleMoment();
                nmf.pushParameterValue(PARAMETER_MTQ_X, mtqDipoleMoment.getX());
                nmf.pushParameterValue(PARAMETER_MTQ_Y, mtqDipoleMoment.getY());
                nmf.pushParameterValue(PARAMETER_MTQ_Z, mtqDipoleMoment.getZ());
            } catch (NMFException ex) {
                LOGGER.log(Level.SEVERE, "Error when propagating Actuators TM", ex);
            }
            try {
                nmf.pushParameterValue(PARAMETER_ADCS_MODE, attitudeModeToParamValue(
                        (AttitudeMode) activeAttitudeMode));
            } catch (NMFException ex) {
                LOGGER.log(Level.SEVERE, "Error when propagating active ADCS mode", ex);
            }
            try {
                if (remainingDuration != null) {
                    nmf.pushParameterValue(PARAMETER_ADCS_DURATION, remainingDuration);
                } else {
                    nmf.pushParameterValue(PARAMETER_ADCS_DURATION, new Duration(0));
                }
            } catch (NMFException ex) {
                LOGGER.log(Level.SEVERE, "Error when propagating active ADCS mode duration", ex);
            }
        }
    }

    /**
     * Sets the simple commanding interface.
     *
     * @param arg the arg
     */
    public void setSimpleCommandingInterface(SimpleCommandingInterface arg) {
        simpleCommandingInterface = arg;
    }
}
