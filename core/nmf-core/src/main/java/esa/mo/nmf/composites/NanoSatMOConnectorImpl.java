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
package esa.mo.nmf.composites;

import org.ccsds.moims.mo.mal.MOErrorException;
import esa.mo.nmf.accesscontrol.NMFAccessControl;
import esa.mo.com.impl.consumer.DirectoryConsumerServiceImpl;
import esa.mo.com.impl.util.COMServicesConsumer;
import esa.mo.com.impl.util.HelperCommon;
import esa.mo.sm.impl.consumer.AppsLauncherConsumerServiceImpl;
import esa.mo.nmf.EndWithSupervisor;
import esa.mo.nmf.MCRegistration;
import esa.mo.nmf.MonitorAndControlNMFAdapter;
import esa.mo.nmf.NMFException;
import esa.mo.nmf.NMFProvider;
import esa.mo.nmf.environment.MissionConfiguration;
import esa.mo.nmf.OneInstanceLock;
import esa.mo.platform.impl.util.PlatformServicesConsumer;
import esa.mo.reconfigurable.provider.PersistProviderConfiguration;
import esa.mo.sm.impl.provider.AppsLauncherManager;
import java.io.File;
import java.io.IOException;
import java.net.MalformedURLException;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.ccsds.moims.mo.com.directory.DirectoryServiceInfo;
import org.ccsds.moims.mo.com.structures.*;
import org.ccsds.moims.mo.mal.AuthorisationFailException;
import org.ccsds.moims.mo.mal.MALException;
import org.ccsds.moims.mo.mal.MALInteractionException;
import org.ccsds.moims.mo.mal.helpertools.connections.*;
import org.ccsds.moims.mo.mal.helpertools.helpers.HelperMisc;
import org.ccsds.moims.mo.mal.helpertools.misc.Const;
import org.ccsds.moims.mo.mal.structures.*;
import org.ccsds.moims.mo.mal.transport.MALMessageHeader;
import org.ccsds.moims.mo.platform.PlatformHelper;
import org.ccsds.moims.mo.sm.appslauncher.AppsLauncherHelper;
import org.ccsds.moims.mo.sm.appslauncher.consumer.AppsLauncherAdapter;
import org.ccsds.moims.mo.sm.appslauncher.consumer.MonitorEventsSubscriptionKeys;
import org.ccsds.moims.mo.sm.structures.AppEventType;

/**
 * The implementation of the NanoSat MO Connector.
 *
 * @author Cesar Coelho
 */
public class NanoSatMOConnectorImpl extends NMFProvider {

    private static final Logger LOGGER = Logger.getLogger(NanoSatMOConnectorImpl.class.getName());
    private static final boolean FAST = false; // To be enabled in a future NMF version

    private Long appDirectoryServiceId;
    private AppsLauncherConsumerServiceImpl supervisorAppsLauncher;
    private Subscription shutdownSubscription;

    /**
     * Default constructor.
     */
    public NanoSatMOConnectorImpl() {
    }

    /**
     * Initializes the NanoSat MO Connector. The MonitorAndControlAdapter
     * adapter class can be extended for remote monitoring and control with the
     * CCSDS Monitor and Control services. One can also extend the
     * SimpleMonitorAndControlAdapter class which contains a simpler interface.
     *
     * @param mcAdapter The adapter to connect the actions and parameters to the
     * corresponding methods and variables of a specific entity.
     */
    @Override
    public void init(final MonitorAndControlNMFAdapter mcAdapter) {
        super.startTime = System.currentTimeMillis();
        DailyLogLimit.ofThisApp().install();
        LOGGER.log(Level.INFO, this.generateStartBanner());

        // Every MAL context of the App uses NMF's access control, which presents
        // the App's credential on its requests to the Supervisor
        NMFAccessControl.install();
        this.presentCredential();

        // Loads: provider.properties; transport.properties
        NMFProvider.loadMOElements();
        HelperMisc.loadPropertiesFile();
        ConnectionProvider.resetURILinksFile();

        // Create provider name to be registerd on the Directory service...
        String appName = "Unknown";
        try { // Use the folder name
            appName = (new File((new File("")).getCanonicalPath())).getName();
            System.setProperty(HelperMisc.PROP_MO_APP_NAME, appName);
        } catch (IOException ex) {
            LOGGER.log(Level.SEVERE, "The NMF App name could not be established.");
        }

        // Ensure the domain identity (organization + mission) is set before the
        // domain is first constructed, so it is always valid even without a
        // provider.properties (e.g. when running the App directly from an IDE).
        MissionConfiguration.ensureDomainIdentity();

        this.providerName = appName;
        new OneInstanceLock();

        // Configure the property to select the database file in the right directory
        this.configureCOMArchiveDatabaseLocation();

        if (FAST) {
            Thread t1 = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        if (mcAdapter != null) {
                            startMCServices(mcAdapter);
                        }
                    } catch (MALException ex) {
                        LOGGER.log(Level.SEVERE,
                                "The services could not be initialized. "
                                + "Perhaps there's something wrong with the Transport Layer.", ex);
                        return;
                    }
                }
            });
            t1.start();
        }

        try {
            comServices.init();
            comServices.initArchiveSync();
        } catch (MALException ex) {
            LOGGER.log(Level.SEVERE, "The services could not be initialized. "
                    + "Perhaps there's something wrong with the Transport Layer.", ex);
            return;
        }

        URI centralDirectoryURI = this.readCentralDirectoryServiceURI();

        if (centralDirectoryURI != null && centralDirectoryURI.getValue().startsWith("malspp")) {
            LOGGER.log(Level.INFO,
                    "The Central Directory service URI read is selecting 'malspp' as transport. The URI will be discarded."
                    + " To enable a better IPC communication, please enable the secondary transport protocol flag: "
                    + HelperMisc.SECONDARY_PROTOCOL);

            centralDirectoryURI = null;
        }

        DirectoryConsumerServiceImpl centralDirectory = null;

        // Connect to the Central Directory service
        if (centralDirectoryURI != null) {
            try {
                LOGGER.log(Level.INFO,
                        "Attempting to connect to Central Directory service at: {0}",
                        centralDirectoryURI.toString());

                // Connect to the Central Directory service...
                centralDirectory = new DirectoryConsumerServiceImpl(centralDirectoryURI);

                IdentifierList domain = new IdentifierList();
                domain.add(new Identifier("*"));

                LOGGER.log(Level.INFO, "The Central Directory service is operational!");

                // Subscribe to monitorEvents on the Supervisor's AppsLauncher service to receive shutdown signals
                final org.ccsds.moims.mo.com.COMService alService = AppsLauncherHelper.APPSLAUNCHER_SERVICE;
                final ServiceId alServiceId = new ServiceId(alService.getAreaNumber(),
                        alService.getServiceNumber(), alService.getServiceVersion());
                final ServiceFilter sfAppsLauncher = new ServiceFilter(
                        new Identifier(Const.NANOSAT_MO_SUPERVISOR_NAME),
                        domain, alServiceId, null);
                final ProviderList appsLauncherProviderList =
                        centralDirectory.getDirectoryStub().lookup(sfAppsLauncher);
                try {
                    final SingleConnectionDetails alConnection =
                            AppsLauncherManager.getSingleConnectionDetailsFromProviderList(appsLauncherProviderList);
                    supervisorAppsLauncher = new AppsLauncherConsumerServiceImpl(alConnection, null);
                    shutdownSubscription = ConnectionConsumer.subscriptionWildcardRandom();
                    // The monitorEvents notification carries the app name (e.g. "all-mc-services").
                    final String bareAppName = appName;
                    final NanoSatMOConnectorImpl connector = this;
                    supervisorAppsLauncher.getAppsLauncherStub().monitorEventsRegister(
                            shutdownSubscription,
                            new AppsLauncherAdapter() {
                                @Override
                                public void monitorEventsNotifyReceived(MALMessageHeader msgHeader,
                                        Identifier subscriptionId, UpdateHeader updateHeader,
                                        MonitorEventsSubscriptionKeys keys,
                                        AppEventType eventType, Integer exitCode, String extraInfo,
                                        Map qosProperties) {
                                    Identifier receivedAppName = keys.getAppName();
                                    if (receivedAppName == null) {
                                        return;
                                    }
                                    LOGGER.log(Level.FINE,
                                            "monitorEvents NOTIFY received: eventType={0}, app={1} (listening for ''{2}'')",
                                            new Object[]{eventType, receivedAppName.getValue(), bareAppName});
                                    if (AppEventType.STOP_REQUESTED == eventType
                                            && bareAppName.equals(receivedAppName.getValue())) {
                                        LOGGER.log(Level.INFO,
                                                "STOP_REQUESTED received for this app (''{0}''). Initiating graceful shutdown.",
                                                bareAppName);
                                        connector.closeGracefully();
                                    }
                                }
                            });
                    LOGGER.log(Level.INFO,
                            "Subscribed to monitorEvents on Supervisor AppsLauncher for shutdown notifications (listening for app=''{0}'').",
                            bareAppName);
                } catch (IOException | MALException | MOErrorException ex) {
                    LOGGER.log(Level.SEVERE,
                            "Could not subscribe to monitorEvents on Supervisor AppsLauncher service.", ex);
                }

                // Lookup for the Platform services on the NanoSat MO Supervisor
                final ServiceId sk = new ServiceId(PlatformHelper.PLATFORM_AREA_NUMBER,
                        new UShort(0), new UOctet((short) 0));
                final ServiceFilter sf2 = new ServiceFilter(new Identifier(Const.NANOSAT_MO_SUPERVISOR_NAME),
                        domain, sk, null);
                final ProviderList supervisorConnections = centralDirectory.getDirectoryStub().lookup(sf2);

                if (supervisorConnections.size() == 1) { // Platform services found!
                    // Select the best transport for IPC and convert to a ConnectionConsumer object
                    final Provider filteredConnections = HelperCommon.selectBestIPCTransport(
                            supervisorConnections.get(0));
                    final ConnectionConsumer supervisorCCPlat = HelperCommon.providerToConnectionConsumer(
                            filteredConnections);

                    // Connect to them...
                    platformServices = new PlatformServicesConsumer();
                    COMServicesConsumer comServicesConsumer = new COMServicesConsumer();
                    comServicesConsumer.init(supervisorCCPlat);
                    platformServices.init(supervisorCCPlat, comServicesConsumer);
                    LOGGER.log(Level.INFO,
                            "Successfully connected to Platform services on: {0}",
                            supervisorConnections.get(0).getProviderName());
                } else {
                    LOGGER.log(Level.SEVERE,
                            "The NanoSat MO Connector was expecting a single NMF Platform services provider!"
                            + " Instead it found {0}.", supervisorConnections.size());
                }
            } catch (MALException | MalformedURLException ex) {
                LOGGER.log(Level.SEVERE, null, ex);
            } catch (MOErrorException ex) {
                LOGGER.log(Level.SEVERE, "Could not connect to the Central Directory service! Maybe it is down...");
            }
        }

        // Initialize the rest of the services
        try {
            if (!FAST) {
                if (mcAdapter != null) {
                    startMCServices(mcAdapter);
                }
            }
            directoryService.init(comServices);
            heartbeatService.init();
        } catch (MALException ex) {
            LOGGER.log(Level.SEVERE, "The services could not be initialized. "
                    + "Perhaps there's something wrong with the Transport Layer.", ex);
            return;
        }

        this.initAdditionalServices();

        // Populate the local Directory service with the entries from the URIs File
        LOGGER.log(Level.INFO, "Populating local Directory service...");
        Provider publishDetails = directoryService.loadURIs(this.providerName, NMFProviderType.APP);

        // Populate the provider list of services in the Central Directory service
        if (centralDirectoryURI != null) {
            try {
                if (centralDirectory != null) {
                    LOGGER.log(Level.INFO,
                            "Populating Central Directory service on URI: {0}",
                            centralDirectoryURI.getValue());

                    this.appDirectoryServiceId = centralDirectory.getDirectoryStub().add(publishDetails);
                    centralDirectory.closeConnection(); // Close the connection to the Directory service
                    LOGGER.log(Level.INFO,
                            "Populated! And the connection to the Directory service has been successfully closed!");
                }
            } catch (MALException ex) {
                LOGGER.log(Level.SEVERE, null, ex);
            } catch (AuthorisationFailException ex) {
                LOGGER.log(Level.SEVERE, "The Central Directory service refused to list the App under the name "
                        + "''{0}'': {1}", new Object[]{this.providerName, ex.getExtraInformation()});
            } catch (MOErrorException ex) {
                LOGGER.log(Level.SEVERE, "Could not connect to the Central Directory service! Maybe it is down...");
            }
        }

        // Are the dynamic changes enabled? Default it to true
        String dynamic = System.getProperty(Const.DYNAMIC_CHANGES_PROPERTY, "true");

        if ("true".equals(dynamic)) {
            LOGGER.log(Level.INFO, "Loading previous configurations...");

            // Activate the previous configuration
            final ObjectKey confId = new ObjectKey(DirectoryServiceInfo.CONFIGURATIONPROVIDER_OBJECT_TYPE,
                    ConfigurationProviderSingleton.getDomain(), DEFAULT_PROVIDER_CONFIGURATION_OBJID);

            super.providerConfiguration = new PersistProviderConfiguration(this, confId, comServices.getArchiveService());

            try {
                super.providerConfiguration.loadPreviousConfigurations();
            } catch (IOException ex) {
                LOGGER.log(Level.SEVERE, null, ex);
            }
        }

        if (mcAdapter != null) {
            MCRegistration registration = new MCRegistration(mcServices);
            mcAdapter.initialRegistrations(registration);
            mcAdapter.restoreParameterValuesFromArchive();
            mcServices.releasePeriodicReporting();
        }

        LOGGER.log(Level.INFO, "NanoSat MO Connector initialized in {0} seconds!",
                ((float) (System.currentTimeMillis() - super.startTime)) / 1000);

        final String uri = directoryService.getConnection().getPrimaryConnectionDetails().getProviderURI().toString();
        LOGGER.log(Level.INFO, "URI: {0}\n", uri);

        // An App started by the Supervisor ends when the Supervisor ends, even
        // when the Supervisor is killed and cannot stop it
        if (EndWithSupervisor.isRequested()) {
            EndWithSupervisor.watch(System.in, this::closeAfterTheSupervisorEnded);
        }

        // We just loaded everything, it is a good time to 
        // hint the garbage collector and clean up some memory
        // NMFProvider.hintGC();
    }

    /**
     * Retrieves the object instance identifier of the application that uniquely
     * identifies the App in the Central Directory service.
     *
     * @return The object Instance Identifier of the App in the Central
     * Directory service.
     */
    public final Long getAppDirectoryId() {
        return this.appDirectoryServiceId;
    }

    /**
     * It closes the application gracefully.
     *
     */
    @Override
    public final void closeGracefully() {
        LOGGER.log(Level.INFO, "closeGracefully() called. Initiating shutdown sequence...");
        close(true);
    }

    /**
     * Closes the App once the Supervisor that started it has ended. Nothing is
     * asked of the Supervisor: a request to it would wait for an answer that
     * never comes, and the App would never end.
     */
    private void closeAfterTheSupervisorEnded() {
        LOGGER.log(Level.INFO, "The Supervisor has ended: the App closes.");
        close(false);
    }

    /**
     * Closes the App and ends its JVM.
     *
     * @param supervisorRunning true if the Supervisor still runs, so that the
     * App unsubscribes from it and removes its entry from its Directory
     */
    private void close(final boolean supervisorRunning) {
        try {
            long time = System.currentTimeMillis();

            this.endPeriodicReports();

            // Close the monitorEvents subscription to the Supervisor
            if (supervisorRunning && supervisorAppsLauncher != null) {
                supervisorAppsLauncher.closeConnection();
                LOGGER.log(Level.FINE, "Closed monitorEvents subscription to Supervisor.");
            }

            // Close the app...
            // Make a call on the app layer to close nicely...
            if (this.closeAppAdapter != null) {
                LOGGER.log(Level.INFO, "Triggering the closeAppAdapter of the app business logic...");
                this.closeAppAdapter.onClose(); // Time to sleep, boy!
            }

            // Unregister the provider from the Central Directory service...
            final URI centralDirectoryURI = supervisorRunning ? this.readCentralDirectoryServiceURI() : null;

            if (centralDirectoryURI != null) {
                try {
                    DirectoryConsumerServiceImpl directory = new DirectoryConsumerServiceImpl(centralDirectoryURI);
                    directory.getDirectoryStub().remove(this.getAppDirectoryId());
                    directory.closeConnection();
                } catch (MALException | MalformedURLException ex) {
                    LOGGER.log(Level.SEVERE, null, ex);
                } catch (MOErrorException ex) {
                    LOGGER.log(Level.SEVERE,
                            "There was a problem while connecting to the Central Directory service on URI: {0}"
                            + "\nException: {1}", new Object[]{centralDirectoryURI.getValue(), ex});
                }
            }

            // Should close them safely as well...
            //        provider.getMCServices().closeServices();
            //        provider.getCOMServices().closeServices();
            this.getCOMServices().closeAll();

            // Exit the Java application
            LOGGER.log(Level.INFO, "Success! The currently running Java Virtual Machine will now terminate. "
                    + "(App closed in: {0} ms)\n", System.currentTimeMillis() - time);
        } catch (NMFException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
        }

        System.exit(0);
    }

    /**
     * This class can be overridden in order to initialize additional services
     * by the NanoSat MO Connector.
     */
    public void initAdditionalServices() {
        // To be overridden
    }


    /**
     * Presents the credential that the Supervisor gave this App for this run,
     * on its requests to the Supervisor. An App started outside the Supervisor,
     * such as from an IDE, has none.
     */
    private void presentCredential() {
        String file = System.getProperty(NMFAccessControl.CREDENTIAL_FILE_PROPERTY);
        if (file == null) {
            return;
        }
        try {
            URI supervisor = this.readCentralDirectoryServiceURI();
            if (supervisor != null) {
                NMFAccessControl.INSTANCE.presentCredential(
                        NMFAccessControl.readCredential(file), supervisor.getValue());
            }
            String granted = System.getProperty(NMFAccessControl.GRANTED_PROPERTY, "");
            NMFAccessControl.INSTANCE.setGranted(granted.isEmpty()
                    ? java.util.Collections.emptyList() : java.util.Arrays.asList(granted.split(";")));
        } catch (IOException ex) {
            LOGGER.log(Level.WARNING, "The credential of the App could not be read from " + file
                    + ": its calls to the Supervisor will carry none", ex);
        }
    }
}
