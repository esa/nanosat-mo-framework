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
package esa.mo.platform.impl.provider.gen;

import esa.mo.com.impl.util.COMServicesProvider;
import esa.mo.com.impl.util.HelperArchive;
import esa.mo.platform.impl.util.HelperGPS;
import esa.mo.platform.impl.util.PositionsCalculator;
import esa.mo.reconfigurable.service.ConfigurationChangeListener;
import esa.mo.reconfigurable.service.ReconfigurableService;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.ccsds.moims.mo.com.COMService;
import org.ccsds.moims.mo.com.DuplicateException;
import org.ccsds.moims.mo.com.InvalidArgumentException;
import org.ccsds.moims.mo.com.structures.*;
import org.ccsds.moims.mo.mal.MALException;
import org.ccsds.moims.mo.mal.MALInteractionException;
import org.ccsds.moims.mo.mal.UnknownException;
import org.ccsds.moims.mo.mal.UnsupportedOperationException;
import org.ccsds.moims.mo.mal.helpertools.connections.ConfigurationProviderSingleton;
import org.ccsds.moims.mo.mal.helpertools.connections.ConnectionProvider;
import org.ccsds.moims.mo.mal.helpertools.helpers.HelperMisc;
import org.ccsds.moims.mo.mal.helpertools.misc.TaskScheduler;
import org.ccsds.moims.mo.mal.provider.MALInteraction;
import org.ccsds.moims.mo.mal.provider.MALProvider;
import org.ccsds.moims.mo.mal.provider.MALPublishInteractionListener;
import org.ccsds.moims.mo.mal.structures.*;
import org.ccsds.moims.mo.mal.transport.MALErrorBody;
import org.ccsds.moims.mo.mal.transport.MALMessageHeader;
import org.ccsds.moims.mo.platform.DeviceNotAvailableException;
import org.ccsds.moims.mo.platform.gps.GPSHelper;
import org.ccsds.moims.mo.platform.gps.GPSServiceInfo;
import org.ccsds.moims.mo.platform.gps.body.GetLastKnownPositionAndVelocityResponse;
import org.ccsds.moims.mo.platform.gps.body.GetLastKnownPositionResponse;
import org.ccsds.moims.mo.platform.gps.provider.*;
import org.ccsds.moims.mo.platform.structures.*;

/**
 * GPS service Provider.
 */
public class GPSProviderServiceImpl extends GPSInheritanceSkeleton implements ReconfigurableService {

    /** Logger for this service provider. */
    protected static final Logger LOGGER = Logger.getLogger(GPSProviderServiceImpl.class.getName());
    private MALProvider gpsServiceProvider;
    private boolean initialiased = false;
    private boolean running = false;
    private NearbyPositionPublisher publisher;
    private boolean isRegistered = false;
    private final Object lock = new Object();
    private GPSManager manager;
    private PeriodicCurrentPosition periodicCurrentPosition;
    private final ConnectionProvider connection = new ConnectionProvider();
    /** Mission-specific adapter that reads the GPS hardware. */
    protected GPSAdapterInterface adapter;
    private ConfigurationChangeListener configurationAdapter;

    /** Guards the last known position and velocity fields below. */
    private final Object positionLock = new Object();
    /** Last known geodetic position. */
    private Position currentPosition = null;
    /** Last known cartesian position. */
    private VectorD3D currentCartesianPosition = null;
    /** Estimated deviation of the last known cartesian position. */
    private VectorF3D currentCartesianPositionDeviation = null;
    /** Last known cartesian velocity. */
    private VectorD3D currentCartesianVelocity = null;
    /** Estimated deviation of the last known cartesian velocity. */
    private VectorF3D currentCartesianVelocityDeviation = null;

    /** Timestamp, in milliseconds, of the last known position. */
    private long timeOfCurrentPosition;
    /** Timestamp, in milliseconds, of the last known position and velocity. */
    private long timeOfCurrentPositionAndVelocity;

    /**
     * Default constructor.
     */
    public GPSProviderServiceImpl() {
    }

    /**
     * Creates the MAL objects, the publisher used to create updates and starts
     * the publishing thread.
     *
     * @param comServices The COM services.
     * @param adapter The GPS adapter object to retrieve the information from.
     * @throws MALException On initialisation error.
     */
    public synchronized void init(final COMServicesProvider comServices,
            final GPSAdapterInterface adapter) throws MALException {
        long timestamp = System.currentTimeMillis();

        publisher = createNearbyPositionPublisher(ConfigurationProviderSingleton.getDomain(),
                null, SessionType.LIVE,
                ConfigurationProviderSingleton.getSourceSessionName(), QoSLevel.BESTEFFORT, null,
                new UInteger(0));

        // Shut down old service transport
        if (null != gpsServiceProvider) {
            connection.closeAll();
        }

        manager = new GPSManager(comServices);
        this.adapter = adapter;
        gpsServiceProvider = connection.startService(GPSServiceInfo.GPS_SERVICE_NAME.toString(),
                GPSHelper.GPS_SERVICE, this);

        if (Boolean.parseBoolean(System.getProperty(HelperMisc.PROP_GPS_POLLING_ACTIVE, "true"))) {
            periodicCurrentPosition = new PeriodicCurrentPosition();
            periodicCurrentPosition.init();
            running = true;
            initialiased = true;
            periodicCurrentPosition.start();
        }

        timestamp = System.currentTimeMillis() - timestamp;
        LOGGER.info("GPS service: READY! (" + timestamp + " ms)");
    }

    /**
     * Closes all running threads and releases the MAL resources.
     */
    public void close() {
        try {
            if (null != gpsServiceProvider) {
                gpsServiceProvider.close();
            }

            connection.closeAll();
            running = false;
        } catch (MALException ex) {
            LOGGER.log(Level.WARNING,
                    "Exception during close down of the provider {0}", ex);
        }
    }

    private void publishNearbyPositionUpdate(final Long objId, final Boolean isInside) {
        try {
            synchronized (lock) {
                if (!isRegistered) {
                    publisher.registerWithDefaultKeys(new PublishInteractionListener());
                    isRegistered = true;
                }
            }

            Logger.getLogger(GPSProviderServiceImpl.class.getName()).log(Level.FINER,
                    "Generating GPS Nearby Position update for: {0} (Identifier: {1})",
                    new Object[]{objId, new Identifier(manager.get(objId).getName().toString())});

            final URI uri = connection.getConnectionDetails().getProviderURI();
            final Long pValObjId = manager.storeAndGenerateNearbyPositionAlertId(isInside, objId, uri);

            AttributeList keys = new AttributeList();
            keys.add(new Identifier(manager.get(objId).getName().toString()));
            keys.addAsJavaType(objId);
            keys.addAsJavaType(pValObjId);

            final Time timestamp = Time.now();

            URI source = connection.getConnectionDetails().getProviderURI();
            UpdateHeader updateHeader = new UpdateHeader(new Identifier(source.getValue()),
                    connection.getConnectionDetails().getDomain(), keys.getAsNullableAttributeList());

            publisher.publish(updateHeader, isInside);
        } catch (IllegalArgumentException | MALException | MALInteractionException ex) {
            LOGGER.log(Level.WARNING,
                    "Exception during publishing process on the provider {0}", ex);
        }
    }

    /**
     * Ensures the NMEA request ends with a single endline
     *
     * @param in input NMEA request
     * @return sanitized NMEA request
     */
    private String sanitizeNMEARequest(String in) {
        if (in.charAt(in.length() - 1) == '\n') {
            return in;
        }
        return in + "\n";
    }

    @Override
    public void getNMEASentence(String sentenceIdentifier, GetNMEASentenceInteraction interaction)
            throws InvalidArgumentException, DeviceNotAvailableException, MALException {
        if (!adapter.isUnitAvailable()) { // Is the unit available?
            throw new DeviceNotAvailableException(null);
        }

        interaction.sendAcknowledgement();

        try {
            String nmeaSentence = adapter.getNMEASentence(sanitizeNMEARequest(sentenceIdentifier));
            interaction.sendResponse(nmeaSentence);
        } catch (IOException ex) {
            LOGGER.log(Level.FINE, "getNMEASentence error", ex);
            throw new InvalidArgumentException("The GPS unit refused the sentence identifier: " + ex.getMessage());
        }
    }

    @Override
    public GetLastKnownPositionResponse getLastKnownPosition(MALInteraction interaction)
            throws UnknownException, MALException {
        final Position pos;
        final long startTime;

        synchronized (positionLock) {
            pos = currentPosition;
            startTime = timeOfCurrentPosition;
        }

        if (pos == null) { // We never got a position! So we don't know the position!
            throw new UnknownException(null);
        }

        double elapsedTime = (System.currentTimeMillis() - startTime) / 1000; // convert from milli to
        return new GetLastKnownPositionResponse(pos, new Duration(elapsedTime));
    }

    @Override
    public void getPosition(GetPositionInteraction interaction)
            throws DeviceNotAvailableException, UnknownException, MALException {
        boolean useTLEpropagation = false;
        try {
            useTLEpropagation = useTLEPropagation();
        } catch (MALException e) {
            throw new DeviceNotAvailableException(null);
        }

        interaction.sendAcknowledgement();

        Position position = updateCurrentPosition(useTLEpropagation);
        if (position == null) {
            throw new DeviceNotAvailableException(null);
        }
        interaction.sendResponse(position);
    }

    @Override
    public void getSatellitesInfo(GetSatellitesInfoInteraction interaction) throws DeviceNotAvailableException,
            MALException {
        SatelliteInfoList infoList;
        // The useTLE check can throw a DEVICE_NOT_AVAILABLE
        if (useTLEPropagation()) {
            interaction.sendAcknowledgement();
            // Return an empty list if TLE propagation fallback is active
            infoList = new SatelliteInfoList();
        } else {
            interaction.sendAcknowledgement();
            infoList = adapter.getSatelliteInfoList();
            if (infoList == null) {
                throw new DeviceNotAvailableException(null);
            }
        }
        interaction.sendResponse(infoList);
    }

    @Override
    public LongList listNearbyPosition(IdentifierList names, MALInteraction interaction)
            throws InvalidArgumentException, MALException {
        LongList outLongLst = new LongList();

        if (names == null) { // Is the input null?
            throw new InvalidArgumentException("The names field must not be NULL");
        }

        for (Identifier attitudeName : names) {
            // Check for the wildcard
            if (attitudeName.toString().equals("*")) {
                outLongLst.clear(); // if the wildcard is in the middle of the input list, we clear the
                // output list and...
                outLongLst.addAll(manager.listAll()); // ... add all in a row
                break;
            }

            outLongLst.add(manager.list(attitudeName));
        }

        // Errors
        // The operation does not return any errors.
        return outLongLst;
    }

    @Override
    public LongList addNearbyPosition(final NearbyPositionList nearbyPositionDefinitions,
            final MALInteraction interaction) throws InvalidArgumentException, DuplicateException, MALException {
        LongList outLongLst = new LongList();
        UIntegerList invIndexList = new UIntegerList();
        UIntegerList dupIndexList = new UIntegerList();
        NearbyPosition def;

        if (nearbyPositionDefinitions == null) { // Is the input null?
            throw new InvalidArgumentException("The nearbyPositionDefinitions field must not be NULL");
        }

        for (int index = 0; index < nearbyPositionDefinitions.size(); index++) {
            def = nearbyPositionDefinitions.get(index);
            Identifier name = def.getName();

            // Check if the name field of the AttitudeDefinition is invalid.
            if (name == null || name.equals(new Identifier("*")) || name.equals(new Identifier(""))) {
                invIndexList.add(new UInteger(index));
            }

            if (manager.list(name) == null) { // Is the supplied name unique?
                outLongLst.add(manager.add(def, connection.getConnectionDetails().getProviderURI()));
            } else {
                dupIndexList.add(new UInteger(index));
            }
        }

        // Errors
        if (!dupIndexList.isEmpty()) {
            throw new DuplicateException(dupIndexList);
        }

        if (!invIndexList.isEmpty()) {
            throw new InvalidArgumentException(invIndexList);
        }

        if (configurationAdapter != null) {
            configurationAdapter.onConfigurationChanged(this);
        }

        return outLongLst;
    }

    @Override
    public void removeNearbyPosition(LongList objInstIds, MALInteraction interaction)
            throws UnknownException, InvalidArgumentException, MALException {
        UIntegerList unkIndexList = new UIntegerList();
        Long tempLong;
        LongList tempLongLst = new LongList();

        if (objInstIds == null) { // Is the input null?
            throw new InvalidArgumentException("The ids field must not be NULL");
        }

        for (int index = 0; index < objInstIds.size(); index++) {
            tempLong = objInstIds.get(index);

            if (tempLong == 0) { // Is it the wildcard '0'?
                tempLongLst.clear(); // if the wildcard is in the middle of the input list, we clear the
                // output list and...
                tempLongLst.addAll(manager.listAll()); // ... add all in a row
                break;
            }

            if (manager.exists(tempLong)) { // Does it match an existing definition?
                tempLongLst.add(tempLong);
            } else {
                unkIndexList.add(new UInteger(index));
            }
        }

        // Errors
        if (!unkIndexList.isEmpty()) {
            throw new UnknownException(unkIndexList);
        }

        for (Long tempLong2 : tempLongLst) {
            manager.delete(tempLong2); // COM archive is left untouched.
        }

        if (configurationAdapter != null) {
            configurationAdapter.onConfigurationChanged(this);
        }
    }

    @Override
    public GetLastKnownPositionAndVelocityResponse getLastKnownPositionAndVelocity(
            MALInteraction interaction) throws UnknownException, MALException {
        final VectorD3D position;
        final VectorF3D positionDeviation;
        final VectorD3D velocity;
        final VectorF3D velocityDeviation;
        final long startTime;

        synchronized (positionLock) {
            position = currentCartesianPosition;
            positionDeviation = currentCartesianPositionDeviation;
            velocity = currentCartesianVelocity;
            velocityDeviation = currentCartesianVelocityDeviation;
            startTime = timeOfCurrentPositionAndVelocity;
        }

        if (position == null && positionDeviation == null && velocity == null && velocityDeviation == null) { // We never got the data! So we don't know the data!
            throw new UnknownException(null);
        }

        double elapsedTime = (System.currentTimeMillis() - startTime) / 1000; // convert from milli to sec

        return new GetLastKnownPositionAndVelocityResponse(position, positionDeviation, velocity,
                velocityDeviation, new Duration(elapsedTime));
    }

    @Override
    public void getPositionAndVelocity(GetPositionAndVelocityInteraction interaction) throws
            DeviceNotAvailableException, UnknownException, MALException {
        boolean useTLEpropagation = false;
        try {
            useTLEpropagation = useTLEPropagation();
        } catch (MALException e) {
            throw new DeviceNotAvailableException(null);
        }
        interaction.sendAcknowledgement();
        try {
            updateCurrentPositionAndVelocity(useTLEpropagation);
        } catch (IOException | NumberFormatException e) {
            interaction.sendError(new DeviceNotAvailableException(null));
        }
        final VectorD3D position;
        final VectorF3D positionDeviation;
        final VectorD3D velocity;
        final VectorF3D velocityDeviation;

        synchronized (positionLock) {
            position = currentCartesianPosition;
            positionDeviation = currentCartesianPositionDeviation;
            velocity = currentCartesianVelocity;
            velocityDeviation = currentCartesianVelocityDeviation;
        }
        interaction.sendResponse(position, positionDeviation, velocity, velocityDeviation);
    }

    @Override
    public void getTLE(GetTLEInteraction interaction) throws DeviceNotAvailableException, UnknownException,
            UnsupportedOperationException, MALException {
        throw new UnsupportedOperationException(null);
    }

    /**
     * Listener that logs the acknowledgements and errors of the GPS service PUB/SUB
     * publish operations.
     */
    public static final class PublishInteractionListener implements MALPublishInteractionListener {

        /**
         * Default constructor.
         */
        public PublishInteractionListener() {
        }


        @Override
        public void publishDeregisterAckReceived(final MALMessageHeader header,
                final Map qosProperties) throws MALException {
            LOGGER.fine("PublishInteractionListener::publishDeregisterAckReceived");
        }

        @Override
        public void publishErrorReceived(final MALMessageHeader header,
                final MALErrorBody body, final Map qosProperties) throws MALException {
            LOGGER.warning("PublishInteractionListener::publishErrorReceived");
        }

        @Override
        public void publishRegisterAckReceived(final MALMessageHeader header,
                final Map qosProperties) throws MALException {
            LOGGER.log(Level.INFO, "Registration Ack: {0}", header.toString());
        }

        @Override
        public void publishRegisterErrorReceived(final MALMessageHeader header,
                final MALErrorBody body, final Map qosProperties) throws MALException {
            LOGGER.warning("PublishInteractionListener::publishRegisterErrorReceived");
        }
    }

    @Override
    public void setOnConfigurationChangeListener(ConfigurationChangeListener configurationAdapter) {
        this.configurationAdapter = configurationAdapter;
    }

    @Override
    public Boolean reloadConfiguration(ObjectKeysList configurationObjectDetails) {
        // Validate the returned configuration...
        if (configurationObjectDetails == null) {
            return false;
        }

        // 1 because we just have NearbyPosition as configuration objects in this
        // service
        if (configurationObjectDetails.size() != 1) {
            return false;
        }

        ObjectKeys confSet = configurationObjectDetails.get(0);

        // Confirm the objType
        if (!confSet.getObjType().equals(GPSServiceInfo.NEARBYPOSITION_OBJECT_TYPE)) {
            return false;
        }

        // Confirm the domain
        if (!confSet.getDomain().equals(ConfigurationProviderSingleton.getDomain())) {
            return false;
        }

        // If the list is empty, reconfigure the service with nothing...
        if (confSet.getIds().isEmpty()) {
            manager.reconfigureDefinitions(new LongList(), new HeterogeneousList()); // Reconfigures the
            // Manager
            return true;
        }

        // ok, we're good to go...
        // Load the Parameter Definitions from this configuration...
        HeterogeneousList pDefs = (HeterogeneousList) HelperArchive.getObjectBodyListFromArchive(
                manager.getArchiveService(), GPSServiceInfo.NEARBYPOSITION_OBJECT_TYPE,
                ConfigurationProviderSingleton.getDomain(), confSet.getIds());

        manager.reconfigureDefinitions(confSet.getIds(), pDefs); // Reconfigures the Manager

        return true;
    }

    @Override
    public ObjectKeysList getCurrentConfiguration() {
        // Get all the current objIds in the serviceImpl
        // Create a Configuration Object with all the objs of the provider
        HashMap<Long, Element> defObjs = manager.getCurrentDefinitionsConfiguration();
        LongList currentObjIds = new LongList();
        currentObjIds.addAll(defObjs.keySet());

        ObjectKeys objsSet = new ObjectKeys(
                GPSServiceInfo.NEARBYPOSITION_OBJECT_TYPE,
                ConfigurationProviderSingleton.getDomain(),
                currentObjIds
        );

        ObjectKeysList list = new ObjectKeysList();
        list.add(objsSet);

        // Needs the Common API here!
        return new ObjectKeysList(list);
    }

    @Override
    public COMService getCOMService() {
        return GPSHelper.GPS_SERVICE;
    }

    private class PeriodicCurrentPosition {

        private final TaskScheduler timer;
        boolean active = false; // Flag that determines if publishes or not
        private final int PERIOD;

        public PeriodicCurrentPosition() {
            int period;
            try {
                period = Integer.parseInt(System.getProperty(HelperMisc.PROP_GPS_POLL_RATE_MS));
            } catch (NumberFormatException e) {
                period = 1000;
            }
            PERIOD = period;

            timer = new TaskScheduler(1);
        }

        public void start() {
            active = true;
        }

        public void pause() {
            active = false;
        }

        public void init() {
            timer.scheduleTask(new Thread(() -> {
                if (active) {
                    boolean useTLEpropagation = false;
                    try {
                        useTLEpropagation = useTLEPropagation();
                    } catch (MALException | DeviceNotAvailableException e) {
                    }
                    // Without the unit and without a TLE to fall back on, there
                    // is nothing to update: asking the unit would only fail
                    if (!useTLEpropagation && !adapter.isUnitAvailable()) {
                        return;
                    }
                    final Position pos = updateCurrentPosition(useTLEpropagation);
                    try {
                        updateCurrentPositionAndVelocity(useTLEpropagation);
                    } catch (IOException | NumberFormatException e) {
                    }

                    // Compare with all the available definitions and raise
                    // NearbyPositionAlerts in case something has changed
                    LongList ids = manager.listAll();

                    for (int i = 0; i < ids.size(); i++) {
                        Long objId = ids.get(i);
                        NearbyPosition def = manager.get(objId);
                        Boolean previousState = manager.getPreviousStatus(objId);

                        try {
                            double distance = PositionsCalculator.deltaDistanceFrom2Points(def.getPosition(),
                                    pos);
                            boolean isInside = (distance < def.getDistanceBoundary());

                            if (previousState == null) { // Maybe it's the first run...
                                manager.setPreviousStatus(objId, isInside);
                                continue;
                            }

                            // If the status changed, then publish a Nearby Event
                            if (previousState != isInside) {
                                publishNearbyPositionUpdate(objId, isInside);
                                manager.setPreviousStatus(objId, isInside);
                            }
                        } catch (IOException ex) {
                            LOGGER.log(Level.SEVERE, ex.getMessage());
                        }
                    }
                }
            }), 0, PERIOD, TimeUnit.MILLISECONDS, true);
        }
    }

    @Override
    public void getBestXYZSentence(GetBestXYZSentenceInteraction interaction)
            throws DeviceNotAvailableException, MALException {
        if (!adapter.isUnitAvailable()) { // Is the unit available?
            throw new DeviceNotAvailableException(null);
        }
        interaction.sendAcknowledgement();
        try {
            interaction.sendResponse(adapter.getBestXYZSentence());
        } catch (IOException e) {
            interaction.sendError(new DeviceNotAvailableException(null));
            LOGGER.log(Level.SEVERE, e.getMessage());
        }
    }

    @Override
    public void getTIMEASentence(GetTIMEASentenceInteraction interaction)
            throws DeviceNotAvailableException, MALException {
        if (!adapter.isUnitAvailable()) { // Is the unit available?
            throw new DeviceNotAvailableException(null);
        }
        interaction.sendAcknowledgement();
        try {
            interaction.sendResponse(adapter.getTIMEASentence());
        } catch (IOException e) {
            interaction.sendError(new DeviceNotAvailableException(null));
            LOGGER.log(Level.SEVERE, e.getMessage());
        }
    }

    /**
     * Whether this provider uses TLE propagation to estimate the position.
     *
     * @return {@code true} if TLE propagation is used
     * @throws DeviceNotAvailableException if the GPS unit is not available and
     * there is no TLE to fall back on
     * @throws MALException if a communication error occurs
     */
    public boolean useTLEPropagation() throws DeviceNotAvailableException, MALException {
        return false;
    }

    /**
     * Updates the current position/velocity.
     *
     * @param useTLEpropagation A boolean that defines if the TLE propagation is
     * to be used.
     * @throws IOException If the current position or velocity could not be
     * updated.
     */
    public void updateCurrentPositionAndVelocity(boolean useTLEpropagation)
            throws IOException, NumberFormatException {
        try {
            final VectorD3D position;
            final VectorF3D positionDeviation;
            final VectorD3D velocity;
            final VectorF3D velocityDeviation;

            String bestxyz = adapter.getBestXYZSentence();

            String[] fields = HelperGPS.getDataFieldsFromBestXYZ(bestxyz);

            position = new VectorD3D(
                    Double.parseDouble(fields[HelperGPS.BESTXYZ_FIELD.PX]),
                    Double.parseDouble(fields[HelperGPS.BESTXYZ_FIELD.PY]),
                    Double.parseDouble(fields[HelperGPS.BESTXYZ_FIELD.PZ])
            );

            positionDeviation = new VectorF3D(
                    Float.parseFloat(fields[HelperGPS.BESTXYZ_FIELD.PX_DEVIATION]),
                    Float.parseFloat(fields[HelperGPS.BESTXYZ_FIELD.PY_DEVIATION]),
                    Float.parseFloat(fields[HelperGPS.BESTXYZ_FIELD.PZ_DEVIATION])
            );

            velocity = new VectorD3D(
                    Double.parseDouble(fields[HelperGPS.BESTXYZ_FIELD.VX]),
                    Double.parseDouble(fields[HelperGPS.BESTXYZ_FIELD.VY]),
                    Double.parseDouble(fields[HelperGPS.BESTXYZ_FIELD.VZ])
            );

            velocityDeviation = new VectorF3D(
                    Float.parseFloat(fields[HelperGPS.BESTXYZ_FIELD.VX_DEVIATION]),
                    Float.parseFloat(fields[HelperGPS.BESTXYZ_FIELD.VY_DEVIATION]),
                    Float.parseFloat(fields[HelperGPS.BESTXYZ_FIELD.VZ_DEVIATION])
            );

            storeCurrentPositionAndVelocity(position, positionDeviation, velocity, velocityDeviation);
        } catch (IOException | NumberFormatException e) {
            LOGGER.log(Level.SEVERE, e.getMessage());
            throw e;
        }
    }

    /**
     * Updates the current position using TLE if useTLEpropagation is true, or
     * the GPS adapter if useTLEpropagation is false
     *
     * @param useTLEpropagation A boolean that defines if the TLE propagation is
     * to be used.
     * @return the updated position, or null if the methods that get latest
     * position fail
     */
    public Position updateCurrentPosition(boolean useTLEpropagation) {
        Position position = adapter.getCurrentPosition();
        if (position == null) {
            return null;
        }

        storeCurrentPosition(position);
        return position;
    }

    /**
     * Stores the last known geodetic position, timestamped now.
     *
     * @param position the position
     */
    protected void storeCurrentPosition(final Position position) {
        synchronized (positionLock) {
            currentPosition = position;
            timeOfCurrentPosition = System.currentTimeMillis();
        }
    }

    /**
     * Stores the last known cartesian position and velocity, timestamped now.
     *
     * @param position the position
     * @param positionDeviation the estimated deviation of the position
     * @param velocity the velocity
     * @param velocityDeviation the estimated deviation of the velocity
     */
    protected void storeCurrentPositionAndVelocity(final VectorD3D position,
            final VectorF3D positionDeviation, final VectorD3D velocity,
            final VectorF3D velocityDeviation) {
        synchronized (positionLock) {
            currentCartesianPosition = position;
            currentCartesianPositionDeviation = positionDeviation;
            currentCartesianVelocity = velocity;
            currentCartesianVelocityDeviation = velocityDeviation;
            timeOfCurrentPositionAndVelocity = System.currentTimeMillis();
        }
    }

}
