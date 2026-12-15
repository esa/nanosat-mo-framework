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

import esa.mo.com.impl.util.COMServicesProvider;
import esa.mo.nmf.CloseAppListener;
import esa.mo.nmf.MCRegistration;
import esa.mo.nmf.MCServicesProviderNMF;
import esa.mo.nmf.NMFInterface;
import esa.mo.platform.impl.util.PlatformServicesConsumer;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.ccsds.moims.mo.mal.MALException;
import org.ccsds.moims.mo.mal.UnknownException;
import org.ccsds.moims.mo.mal.structures.Duration;
import org.ccsds.moims.mo.mal.structures.LongList;
import org.ccsds.moims.mo.mal.structures.Subscription;
import org.ccsds.moims.mo.mc.structures.ActionDefinition;
import org.ccsds.moims.mo.mc.structures.ActionDefinitionList;
import org.ccsds.moims.mo.mc.structures.AttributeValueList;
import org.ccsds.moims.mo.mc.structures.ParameterDefinition;
import org.ccsds.moims.mo.mc.structures.ParameterDefinitionList;
import org.ccsds.moims.mo.platform.DeviceInUseException;
import org.ccsds.moims.mo.platform.DeviceNotAvailableException;
import org.ccsds.moims.mo.platform.autonomousadcs.body.GetStatusResponse;
import org.ccsds.moims.mo.platform.autonomousadcs.consumer.AutonomousADCSAdapter;
import org.ccsds.moims.mo.platform.autonomousadcs.consumer.AutonomousADCSStub;
import org.ccsds.moims.mo.platform.gps.body.GetLastKnownPositionResponse;
import org.ccsds.moims.mo.platform.gps.consumer.GPSAdapter;
import org.ccsds.moims.mo.platform.gps.consumer.GPSStub;
import org.ccsds.moims.mo.platform.structures.AttitudeMode;

/**
 * Test doubles for the MC adapters of the Platform services: a provider whose
 * Platform services are a fake GPS and a fake ADCS, and a registration that
 * keeps the definitions instead of registering them.
 */
final class FakePlatform {

    private FakePlatform() {
    }

    /** A provider that gives the fake Platform services and records the pushed values. */
    static final class Provider implements NMFInterface {

        final FakeGPS gps = new FakeGPS();
        final FakeADCS adcs = new FakeADCS();
        final Map<String, Serializable> pushed = new LinkedHashMap<>();

        private final PlatformServicesConsumer platformServices = new PlatformServicesConsumer() {
            @Override
            public GPSStub getGPSService() {
                return gps;
            }

            @Override
            public AutonomousADCSStub getAutonomousADCSService() {
                return adcs;
            }
        };

        @Override
        public PlatformServicesConsumer getPlatformServices() {
            return platformServices;
        }

        @Override
        public Boolean pushParameterValue(String name, Serializable content) {
            pushed.put(name, content);
            return true;
        }

        @Override
        public Boolean pushParameterValue(String name, Serializable content, boolean storeIt) {
            return pushParameterValue(name, content);
        }

        @Override
        public void reportExecutionProgress(boolean success, int errorNumber, int progressStage,
                int totalNumberOfProgressStages, long actionInstanceObjId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Long publishAlertEvent(String alertDefinitionName, AttributeValueList attributeValues) {
            throw new UnsupportedOperationException();
        }

        @Override
        public COMServicesProvider getCOMServices() {
            throw new UnsupportedOperationException();
        }

        @Override
        public MCServicesProviderNMF getMCServices() {
            throw new UnsupportedOperationException();
        }

        @Override
        public void setCloseAppListener(CloseAppListener closeAppAdapter) {
        }

        @Override
        public void closeGracefully() {
        }
    }

    /** A GPS that answers with what the test sets, or fails when the test says so. */
    static final class FakeGPS extends GPSStub {

        GetLastKnownPositionResponse lastKnownPosition;
        boolean failing;
        /** Called with the adapter of each getSatellitesInfo request, to answer it. */
        java.util.function.Consumer<GPSAdapter> satellitesInfoReply = adapter -> {
        };

        FakeGPS() {
            super(null);
        }

        @Override
        public GetLastKnownPositionResponse getLastKnownPosition() throws UnknownException {
            if (failing) {
                throw new UnknownException(null);
            }
            return lastKnownPosition;
        }

        @Override
        public void getSatellitesInfo(GPSAdapter adapter) throws DeviceNotAvailableException {
            if (failing) {
                throw new DeviceNotAvailableException(null);
            }
            satellitesInfoReply.accept(adapter);
        }
    }

    /** An ADCS that records the calls it gets, and fails when the test says so. */
    static final class FakeADCS extends AutonomousADCSStub {

        GetStatusResponse status;
        /** Every call fails, as when the ADCS is not available. */
        boolean unavailable;
        /** setDesiredAttitude fails because an attitude mode is already set. */
        boolean inUse;
        AutonomousADCSAdapter attitudeSubscriber;
        final List<Object[]> enableMonitoringCalls = new ArrayList<>();
        final List<Object[]> setDesiredAttitudeCalls = new ArrayList<>();

        FakeADCS() {
            super(null);
        }

        @Override
        public void monitorAttitudeRegister(Subscription subscription, AutonomousADCSAdapter adapter)
                throws MALException {
            if (unavailable) {
                throw new MALException("The ADCS is not available.");
            }
            attitudeSubscriber = adapter;
        }

        @Override
        public void enableMonitoring(Boolean enable, Duration interval) throws DeviceNotAvailableException {
            if (unavailable) {
                throw new DeviceNotAvailableException(null);
            }
            enableMonitoringCalls.add(new Object[]{enable, interval});
        }

        @Override
        public GetStatusResponse getStatus() throws DeviceNotAvailableException {
            if (unavailable) {
                throw new DeviceNotAvailableException(null);
            }
            return status;
        }

        @Override
        public void setDesiredAttitude(Duration duration, AttitudeMode mode)
                throws DeviceNotAvailableException, DeviceInUseException {
            if (unavailable) {
                throw new DeviceNotAvailableException(null);
            }
            if (inUse) {
                throw new DeviceInUseException(null);
            }
            setDesiredAttitudeCalls.add(new Object[]{duration, mode});
        }
    }

    /** A registration that keeps the definitions it is given. */
    static final class Registration extends MCRegistration {

        final Map<String, ParameterDefinition> parameters = new LinkedHashMap<>();
        final Map<String, ActionDefinition> actions = new LinkedHashMap<>();

        Registration() {
            super(new MCServicesProviderNMF());
        }

        @Override
        public LongList registerParameters(ParameterDefinitionList definitions) {
            for (ParameterDefinition def : definitions) {
                parameters.put(def.getName().getValue(), def);
            }
            return new LongList();
        }

        @Override
        public LongList registerActions(ActionDefinitionList definitions) {
            for (ActionDefinition def : definitions) {
                actions.put(def.getName().getValue(), def);
            }
            return new LongList();
        }
    }
}
