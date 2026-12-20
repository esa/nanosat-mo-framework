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
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.ccsds.moims.mo.mal.MALException;
import org.ccsds.moims.mo.mal.MOErrorException;
import org.ccsds.moims.mo.mal.provider.MALInteraction;
import org.ccsds.moims.mo.mal.structures.Attribute;
import org.ccsds.moims.mo.mal.structures.AttributeType;
import org.ccsds.moims.mo.mal.structures.Duration;
import org.ccsds.moims.mo.mal.structures.Identifier;
import org.ccsds.moims.mo.mal.transport.MALMessageHeader;
import org.ccsds.moims.mo.mc.structures.AttributeValueList;
import org.ccsds.moims.mo.mc.structures.ParameterDefinition;
import org.ccsds.moims.mo.mc.structures.ParameterDefinitionList;
import org.ccsds.moims.mo.platform.gps.consumer.GPSAdapter;
import org.ccsds.moims.mo.platform.structures.SatelliteInfoList;

/**
 * MC adapter exposing the GPS of a spacecraft as parameters. A mission whose
 * Supervisor provides the GPS service composes it with its other adapters, so
 * that every spacecraft with a GPS offers the same parameters to ground.
 *
 * <p>
 * The adapter registers only parameters and owns no action and no settable
 * parameter, so it can sit anywhere in a {@link CompositeMCAdapter}.
 *
 * @author Cesar Coelho
 */
public class GPSMCAdapter extends MonitorAndControlNMFAdapter {

    private static final Logger LOGGER = Logger.getLogger(GPSMCAdapter.class.getName());

    /** Name of the parameter holding the latitude of the last known position. */
    public static final String PARAM_GPS_LATITUDE = "gps.latitude";
    /** Name of the parameter holding the longitude of the last known position. */
    public static final String PARAM_GPS_LONGITUDE = "gps.longitude";
    /** Name of the parameter holding the number of satellites the GPS reports. */
    public static final String PARAM_GPS_N_SATS = "gps.number-of-satellites-in-view";

    private static final long GPS_REPLY_TIMEOUT_SECONDS = 10;

    private final NMFInterface provider;

    /**
     * Creates the adapter for the GPS of the given provider.
     *
     * @param provider the provider whose Platform services give the GPS
     */
    public GPSMCAdapter(NMFInterface provider) {
        this.provider = provider;
    }

    @Override
    public void initialRegistrations(MCRegistration registration) {
        registration.setMode(MCRegistration.RegistrationMode.DONT_UPDATE_IF_EXISTS);

        ParameterDefinitionList paramDefs = new ParameterDefinitionList();
        paramDefs.add(new ParameterDefinition(new Identifier(PARAM_GPS_LATITUDE),
                "The GPS latitude.",
                AttributeType.FLOAT, "degrees", false, new Duration(2), null, true));
        paramDefs.add(new ParameterDefinition(new Identifier(PARAM_GPS_LONGITUDE),
                "The GPS longitude.",
                AttributeType.FLOAT, "degrees", false, new Duration(2), null, true));
        paramDefs.add(new ParameterDefinition(new Identifier(PARAM_GPS_N_SATS),
                "The number of GPS satellites in view.",
                AttributeType.INTEGER, null, false, new Duration(4), null, true));
        registration.registerParameters(paramDefs);
    }

    @Override
    public Attribute onGetValue(Identifier identifier) throws IOException {
        if (identifier == null) {
            return null;
        }
        switch (identifier.getValue()) {
            case PARAM_GPS_LATITUDE:
            case PARAM_GPS_LONGITUDE: {
                try {
                    var pos = provider.getPlatformServices().getGPSService().getLastKnownPosition();
                    if (PARAM_GPS_LATITUDE.equals(identifier.getValue())) {
                        return (Attribute) Attribute.javaType2Attribute(pos.getPosition().getLatitude());
                    }
                    return (Attribute) Attribute.javaType2Attribute(pos.getPosition().getLongitude());
                } catch (MOErrorException ex) {
                    LOGGER.log(Level.WARNING, "The GPS position could not be read: {0}",
                            AdapterErrors.reasonOf(ex));
                    return null;
                } catch (MALException ex) {
                    LOGGER.log(Level.SEVERE, "The GPS position could not be read.", ex);
                    return null;
                } catch (NMFException ex) {
                    LOGGER.log(Level.SEVERE, "The GPS position could not be read.", ex);
                    return null;
                }
            }
            case PARAM_GPS_N_SATS:
                return getNumberOfSatellites();
            default:
                return null;
        }
    }

    /**
     * Asks the GPS for its satellites and counts them. The reply is awaited with
     * a timeout, and an error reply ends the wait, so that a GPS that never
     * answers cannot block the parameter read.
     *
     * @return the number of satellites, or NULL if the GPS gave none
     */
    private Attribute getNumberOfSatellites() throws IOException {
        final Semaphore sem = new Semaphore(0);
        final AtomicReference<Integer> nOfSats = new AtomicReference<>();
        try {
            provider.getPlatformServices().getGPSService().getSatellitesInfo(new GPSAdapter() {
                @Override
                public void getSatellitesInfoResponseReceived(final MALMessageHeader msgHeader,
                        final SatelliteInfoList gpsSatellitesInfo, final Map qosProperties) {
                    nOfSats.set(gpsSatellitesInfo == null ? 0 : gpsSatellitesInfo.size());
                    sem.release();
                }

                @Override
                public void getSatellitesInfoAckErrorReceived(final MALMessageHeader msgHeader,
                        final MOErrorException error, final Map qosProperties) {
                    LOGGER.log(Level.WARNING, "The GPS rejected the satellites info request: {0}",
                            AdapterErrors.reasonOf(error));
                    sem.release();
                }

                @Override
                public void getSatellitesInfoResponseErrorReceived(final MALMessageHeader msgHeader,
                        final MOErrorException error, final Map qosProperties) {
                    LOGGER.log(Level.WARNING, "The GPS could not give the satellites info: {0}",
                            AdapterErrors.reasonOf(error));
                    sem.release();
                }
            });
        } catch (MOErrorException ex) {
            LOGGER.log(Level.WARNING, "The GPS satellites info could not be requested: {0}",
                    AdapterErrors.reasonOf(ex));
            return null;
        } catch (MALException ex) {
            LOGGER.log(Level.SEVERE, "The GPS satellites info could not be requested.", ex);
            return null;
        } catch (NMFException ex) {
            LOGGER.log(Level.SEVERE, "The GPS satellites info could not be requested.", ex);
            return null;
        }
        try {
            if (!sem.tryAcquire(GPS_REPLY_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                LOGGER.log(Level.WARNING, "The GPS did not give the satellites info within {0} seconds.",
                        GPS_REPLY_TIMEOUT_SECONDS);
                return null;
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return null;
        }
        Integer count = nOfSats.get();
        return count == null ? null : (Attribute) Attribute.javaType2Attribute(count);
    }

    @Override
    public void actionArrived(Identifier name, AttributeValueList attributeValues,
            Long executionId, MALInteraction interaction) throws ActionNotFoundException {
        throw new ActionNotFoundException(name == null ? null : name.getValue());
    }
}
