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

import esa.mo.nmf.accesscontrol.AccessControlAuthority;
import esa.mo.nmf.accesscontrol.AccessControlMode;
import esa.mo.nmf.accesscontrol.CredentialsMode;
import esa.mo.nmf.accesscontrol.NMFAccessControl;
import esa.mo.nmf.accesscontrol.SecurityPosture;
import esa.mo.com.impl.util.COMServicesProvider;
import esa.mo.com.impl.util.Quota;
import esa.mo.helpertools.misc.Const;
import esa.mo.helpertools.misc.ShutdownGuard;
import esa.mo.nmf.CloseAppListener;
import esa.mo.nmf.mcadapters.CompositeMCAdapter;
import esa.mo.nmf.mcadapters.DefaultSupervisorAdapters;
import esa.mo.nmf.*;
import esa.mo.nmf.environment.Deployment;
import esa.mo.nmf.environment.MissionConfiguration;
import esa.mo.nmf.nmfpackage.NMFPackageManager;
import esa.mo.nmf.nmfpackage.NMFPackagePMBackend;
import esa.mo.platform.impl.util.PlatformServicesConsumer;
import esa.mo.reconfigurable.provider.PersistProviderConfiguration;
import esa.mo.sm.impl.provider.AppsLauncherProviderServiceImpl;
import esa.mo.sm.impl.provider.CommandExecutorProviderServiceImpl;
import esa.mo.sm.impl.provider.PackageManagementProviderServiceImpl;
import esa.mo.sm.impl.util.PMBackend;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Properties;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.ccsds.moims.mo.com.directory.DirectoryHelper;
import org.ccsds.moims.mo.com.directory.DirectoryServiceInfo;
import org.ccsds.moims.mo.com.structures.NMFProviderType;
import org.ccsds.moims.mo.com.structures.ObjectKey;
import org.ccsds.moims.mo.mal.*;
import org.ccsds.moims.mo.mal.helpertools.connections.ConfigurationProviderSingleton;
import org.ccsds.moims.mo.mal.helpertools.connections.ConnectionProvider;
import org.ccsds.moims.mo.mal.helpertools.connections.SingleConnectionDetails;
import org.ccsds.moims.mo.mal.helpertools.helpers.HelperMisc;
import org.ccsds.moims.mo.mal.structures.*;
import org.ccsds.moims.mo.sm.appslauncher.body.ListAppResponse;

/**
 * The implementation of the NanoSat MO Supervisor that can be extended by
 * particular implementations.
 *
 * @author Cesar Coelho
 */
public abstract class NanoSatMOSupervisor extends NMFProvider {

    private static final Logger LOGGER = Logger.getLogger(NanoSatMOSupervisor.class.getName());
    private static final String DIR_PACKAGES = "packages";

    private final PackageManagementProviderServiceImpl packageManagementService
            = new PackageManagementProviderServiceImpl();
    private final AppsLauncherProviderServiceImpl appsLauncherService
            = new AppsLauncherProviderServiceImpl();
    /**
     * The access control of the Supervisor, set up before its first service
     * starts. It refuses every call that is not the Supervisor's own until the
     * Supervisor is ready.
     */
    private final AccessControlAuthority authority = new AccessControlAuthority();
    private final CommandExecutorProviderServiceImpl commandExecutorService
            = new CommandExecutorProviderServiceImpl();

    /**
     * Default constructor.
     */
    public NanoSatMOSupervisor() {
    }

    /**
     * Initializes the NanoSat MO Supervisor with the default Package Management
     * services backend, which installs the Apps of the packages directory.
     *
     * @param mcAdapter The adapter to connect the actions and parameters to the
     * corresponding methods and variables of a specific entity, or NULL when
     * the mission adds nothing to the default MC set.
     * @param platformServices The Platform services consumer stubs
     */
    public void init(MonitorAndControlNMFAdapter mcAdapter,
            PlatformServicesConsumer platformServices) {
        this.init(mcAdapter, platformServices, null);
    }

    /**
     * Initializes the NanoSat MO Supervisor. The MonitorAndControlAdapter
     * adapter class can be extended for remote monitoring and control with the
     * CCSDS Monitor and Control services. One can also extend the
     * SimpleMonitorAndControlAdapter class which contains a simpler interface.
     *
     * @param mcAdapter The adapter to connect the actions and parameters to the
     * corresponding methods and variables of a specific entity, or NULL when
     * the mission adds nothing to the default MC set.
     * @param platformServices The Platform services consumer stubs
     * @param packageManagementBackend The Package Management services backend.
     */
    public void init(MonitorAndControlNMFAdapter mcAdapter,
            PlatformServicesConsumer platformServices,
            PMBackend packageManagementBackend) {
        super.startTime = System.currentTimeMillis();
        DailyLogLimit.ofTheSupervisor().install();
        LOGGER.log(Level.INFO, this.generateStartBanner());

        // Always expose the default Supervisor MC set, with the mission
        // adapter (if any) composed on top of it.
        List<MonitorAndControlNMFAdapter> mcAdapters = DefaultSupervisorAdapters.create(this);
        if (mcAdapter != null) {
            mcAdapters.add(mcAdapter);
        }
        mcAdapter = new CompositeMCAdapter(mcAdapters);

        // Every MAL context of the Supervisor uses NMF's access control, which
        // refuses every call that is not the Supervisor's own until the
        // Supervisor is ready: its services can receive calls as soon as each
        // of them starts, well before its access control is set up (NMF-2026-017)
        NMFAccessControl.install();
        NMFAccessControl.INSTANCE.enforce(authority);

        // The Supervisor has no provider.properties of its own, so it sets the
        // transport in-process rather than via HelperMisc (which only warned).
        useDefaultTransport();
        NMFProvider.loadMOElements();
        ConnectionProvider.resetURILinksFile();

        String user = System.getProperties().getProperty("user.name", "?");

        if ("root".equals(user)) {
            throw new RuntimeException("Do not run the NanoSat MO Supervisor as root!");
        }

        // Enforce the App Name property to be Const.NANOSAT_MO_SUPERVISOR_NAME
        System.setProperty(HelperMisc.PROP_MO_APP_NAME, Const.NANOSAT_MO_SUPERVISOR_NAME);

        // Ensure the domain identity (organization + mission) is set before any
        // service constructs the domain. The Supervisor has no provider.properties,
        // so this reads etc/mission.properties, falling back to built-in defaults.
        MissionConfiguration.ensureDomainIdentity();

        // Provider name to be used on the Directory service...
        this.providerName = System.getProperty(HelperMisc.PROP_MO_APP_NAME);
        new OneInstanceLock();

        // Directory for COM Archive:
        super.configureCOMArchiveDatabaseLocation();

        this.platformServices = platformServices;

        try {
            Quota stdQuota = new Quota();
            this.comServices.init();
            // The transport is open from the first service on: from now on the
            // Supervisor's own messages to its services must be marked as its own
            SingleConnectionDetails archive = comServices.getArchiveService().getConnection()
                    .getPrimaryConnectionDetails();
            authority.addSupervisorURI(archive.getProviderURI().toString());
            SingleConnectionDetails archive2 = comServices.getArchiveService().getConnection()
                    .getSecondaryConnectionDetails();
            authority.addSupervisorURI((archive2 != null) ? archive2.getProviderURI().toString() : null);
            this.heartbeatService.init();
            this.directoryService.init(comServices);
            // Before any App can be started, so that each starts with the Java
            // and the NMF jars of the baseline that runs now
            NMFPackageManager.refreshStartScripts();
            this.appsLauncherService.init(comServices, directoryService);
            this.commandExecutorService.init(comServices);
            if (packageManagementBackend == null) {
                packageManagementBackend = new NMFPackagePMBackend(DIR_PACKAGES, appsLauncherService);
            }
            this.packageManagementService.init(comServices, packageManagementBackend);
            this.comServices.initArchiveSync();
            super.reconfigurableServices.add(this.appsLauncherService);
            this.appsLauncherService.setStdQuotaPerApp(stdQuota);
            this.appsLauncherService.addFolderWithApps(Deployment.getAppsDir());
            this.startMCServices(mcAdapter);
            this.initPlatformServices(comServices);
        } catch (MALException ex) {
            LOGGER.log(Level.SEVERE,
                    "The services could not be initialized. "
                    + "Perhaps there's something wrong with the Transport Layer.", ex);
            return;
        }

        Runtime.getRuntime().addShutdownHook(new Thread() {
            @Override
            public void run() {
                //Your 'pos' shutdown code goes here...
                Logger.getLogger(NanoSatMOSupervisor.class.getName()).log(
                        Level.INFO, "Shutting down Supervisor...");

                // Retrieve all apps and then filter for the ones that are running...
                try {
                    IdentifierList allApps = new IdentifierList();
                    allApps.add(new Identifier("*"));
                    ListAppResponse response = appsLauncherService.listApp(allApps, new Identifier("*"), null);
                    LongList runningApps = new LongList();

                    for (int i = 0; i < response.getAppIds().size(); i++) {
                        Long appId = response.getAppIds().get(i);
                        if (response.getRunning().get(i)) {
                            runningApps.add(appId);
                        }
                    }

                    Logger.getLogger(NanoSatMOSupervisor.class.getName()).log(
                            Level.SEVERE, "Stopping {0} App(s)!", runningApps.size());

                    appsLauncherService.stopApp(runningApps, null, null);
                } catch (UnknownException | org.ccsds.moims.mo.sm.AppNotRunningException
                        | org.ccsds.moims.mo.com.InvalidArgumentException ex) {
                    Logger.getLogger(NanoSatMOSupervisor.class.getName()).log(
                            Level.SEVERE, "(0) Something went wrong...", ex);
                } catch (MALException ex) {
                    Logger.getLogger(NanoSatMOSupervisor.class.getName()).log(
                            Level.SEVERE, "(2) Something went wrong...", ex);
                }

                Logger.getLogger(NanoSatMOSupervisor.class.getName()).log(
                        Level.INFO, "Done!");
            }
        });

        // Are the dynamic changes enabled? (defaults to true)
        if ("true".equals(System.getProperty(Const.DYNAMIC_CHANGES_PROPERTY, "true"))) {
            LOGGER.log(Level.INFO, "Loading previous configurations...");
            MALContextFactory.getElementsRegistry().loadServiceAndAreaElements(DirectoryHelper.DIRECTORY_SERVICE);

            // Activate the previous configuration
            final ObjectKey confId = new ObjectKey(DirectoryServiceInfo.CONFIGURATIONPROVIDER_OBJECT_TYPE,
                    ConfigurationProviderSingleton.getDomain(),
                    DEFAULT_PROVIDER_CONFIGURATION_OBJID);

            super.providerConfiguration = new PersistProviderConfiguration(this, confId,
                    comServices.getArchiveService());

            try {
                super.providerConfiguration.loadPreviousConfigurations();
            } catch (IOException ex) {
                LOGGER.log(Level.SEVERE, null, ex);
            }
        }

        MCRegistration registration = new MCRegistration(mcServices);
        mcAdapter.initialRegistrations(registration);
        mcServices.releasePeriodicReporting();

        // Populate the Directory service with the entries from the URIs File
        LOGGER.log(Level.INFO, "Populating Directory service...");
        directoryService.loadURIs(Const.NANOSAT_MO_SUPERVISOR_NAME, NMFProviderType.SUPERVISOR);

        String primaryURI
                = directoryService.getConnection().getPrimaryConnectionDetails().getProviderURI().toString();

        SingleConnectionDetails det
                = directoryService.getConnection().getSecondaryConnectionDetails();
        String secondaryURI = (det != null) ? det.getProviderURI().toString() : null;
        boolean supervisorSecret = startAccessControl(primaryURI, secondaryURI);
        checkSecurityPostureDrift();
        authority.setReady();
        writeCentralDirectoryServiceURI(primaryURI, secondaryURI);

        // A Supervisor that ground cannot command does not confirm its boot, so
        // that the bootloader falls back to the previous baseline instead of
        // keeping, and promoting, one that no command can reach
        String notCommandable = whyGroundCannotCommand(System.getProperty(AccessControlMode.PROPERTY),
                supervisorSecret);
        if (notCommandable != null && Deployment.getBootloaderDir().isDirectory()) {
            LOGGER.log(Level.SEVERE, "The boot is not confirmed: {0}", notCommandable);
            System.exit(Deployment.EXIT_NOT_COMMANDABLE);
        }
        this.writeBootConfirmation();

        LOGGER.log(Level.INFO, "NanoSat MO Supervisor initialized in "
                + (((float) (System.currentTimeMillis() - super.startTime)) / 1000)
                + " seconds!");
        LOGGER.log(Level.INFO, "URI: {0}\n", primaryURI);
    }

    /**
     * Sets up the access control of the Supervisor, so that it checks every
     * request it receives as the access control mode says, with the supervisor
     * secret that the filesystem was generated with, once it is ready. The
     * credential of each App is added when it starts.
     *
     * @return true if the supervisor secret was read
     */
    private boolean startAccessControl(String primaryURI, String secondaryURI) {
        boolean supervisorSecretRead = false;
        authority.addSupervisorURI(primaryURI);
        authority.addSupervisorURI(secondaryURI);
        authority.setRecorder(appsLauncherService::storeUnauthorisedCall);
        File supervisorSecret = new File(Deployment.getBootloaderDir(), Deployment.FILE_SUPERVISOR_SECRET);
        if (supervisorSecret.isFile()) {
            try {
                authority.setSupervisorSecret(NMFAccessControl.readCredential(supervisorSecret.getPath()));
                supervisorSecretRead = true;
            } catch (IOException ex) {
                LOGGER.log(Level.SEVERE, "The supervisor secret could not be read: " + supervisorSecret, ex);
            }
        } else if (AccessControlMode.current() != AccessControlMode.OFF) {
            LOGGER.log(Level.WARNING, "There is no supervisor secret at {0}: in enforce mode, "
                    + "no call from ground will be accepted", supervisorSecret);
        }
        // Only an App may add or remove its own entry in the Directory, and no caller the Supervisor's
        directoryService.setEntryCheck(authority::checkDirectoryEntry);
        AccessControlMode mode = AccessControlMode.current();
        if (mode == AccessControlMode.ENFORCE) {
            LOGGER.log(Level.INFO, "Access control: enforce");
        } else {
            // A reduced posture is never silent: it is logged as a warning on every boot, so that
            // turning access control off or down shows up plainly in the logs.
            LOGGER.log(Level.WARNING, "Access control is NOT enforced (mode: {0}). The Supervisor is "
                    + "accepting calls that enforce mode would refuse. If this mission was configured to "
                    + "enforce access control, this reduced posture may indicate tampering with the on-board "
                    + "configuration.", mode.configName());
        }
        return supervisorSecretRead;
    }

    /**
     * Logs a warning when the security posture in force differs from the one the
     * filesystem was generated with. A weakening is a warning, because it reduces
     * on-board protection and may indicate tampering; a strengthening is only
     * information. The reference is the {@code security-baseline.properties} file
     * in the bootloader directory; a filesystem generated without it is not
     * checked. The bootloader makes the same check against its own Boot Report,
     * so a reduced posture is reported from two independent places.
     */
    private void checkSecurityPostureDrift() {
        File reference = new File(Deployment.getBootloaderDir(), Deployment.FILE_SECURITY_BASELINE);
        if (!reference.isFile()) {
            return;
        }
        try {
            Properties properties = new Properties();
            try (InputStream in = new FileInputStream(reference)) {
                properties.load(in);
            }
            SecurityPosture deployed = SecurityPosture.fromProperties(properties);
            boolean requireChecksum = !"false".equalsIgnoreCase(System.getProperty(
                    PackageManagementProviderServiceImpl.PROPERTY_REQUIRE_CHECKSUM, "true"));
            SecurityPosture current = new SecurityPosture(AccessControlMode.current(),
                    CredentialsMode.current(), requireChecksum);
            switch (current.driftFrom(deployed)) {
                case WEAKENED:
                    LOGGER.log(Level.WARNING, "Security posture DOWNGRADED from what was deployed ({0}). "
                            + "This reduces on-board protection and may indicate tampering with the configuration.",
                            current.describeChangeFrom(deployed));
                    break;
                case STRENGTHENED:
                    LOGGER.log(Level.INFO, "Security posture strengthened from what was deployed ({0}).",
                            current.describeChangeFrom(deployed));
                    break;
                default:
                    break;
            }
        } catch (IOException ex) {
            LOGGER.log(Level.WARNING, "The security baseline could not be read: " + reference, ex);
        }
    }

    /**
     * Returns why ground could not command a Supervisor, or NULL if it could.
     * Ground cannot command it when the bootloader passed no access control
     * mode, as a bootloader older than 6.0 does, which passes none of the 6.0
     * settings; or when access control is enforced and there is no credential
     * of ground to check its calls with.
     *
     * @param modeProperty The access control mode that the bootloader passed,
     * or NULL if it passed none.
     * @param supervisorSecret true if the supervisor secret was read.
     * @return The reason, or NULL if ground can command the Supervisor.
     */
    static String whyGroundCannotCommand(String modeProperty, boolean supervisorSecret) {
        if (modeProperty == null) {
            return "the bootloader passed no access control mode: it is older than 6.0, and passes none "
                    + "of the settings of 6.0, so access control is enforced without a supervisor secret";
        }
        if (AccessControlMode.parse(modeProperty) == AccessControlMode.ENFORCE && !supervisorSecret) {
            return "access control is enforced and there is no supervisor secret at "
                    + new File(Deployment.getBootloaderDir(), Deployment.FILE_SUPERVISOR_SECRET)
                    + ", so no call from ground would be accepted";
        }
        return null;
    }

    /**
     * Confirms a successful start-up to the NMF Bootloader by writing the
     * boot confirmation marker (NMF Bootloader Specification, REC.01). Only
     * meaningful when started through the bootloader script; best-effort and
     * harmless otherwise (e.g. IDE runs outside an NMF filesystem).
     */
    private void writeBootConfirmation() {
        File bootloaderDir = Deployment.getBootloaderDir();
        if (!bootloaderDir.isDirectory()) {
            return; // Not started through the bootloader
        }

        File marker = new File(bootloaderDir, Deployment.FILE_BOOT_CONFIRMED);
        try {
            java.nio.file.Files.write(marker.toPath(),
                    ("confirmed-at=" + System.currentTimeMillis() + "\n")
                            .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            LOGGER.log(Level.INFO, "Boot confirmation marker written: {0}",
                    marker.getAbsolutePath());
        } catch (IOException ex) {
            LOGGER.log(Level.WARNING,
                    "The boot confirmation marker could not be written!", ex);
        }
    }

    /**
     * Returns the AppsLauncher service provider that manages the app lifecycle.
     *
     * @return the AppsLauncher service
     */
    public AppsLauncherProviderServiceImpl getAppsLauncherService() {
        return appsLauncherService;
    }

    @Override
    public void setCloseAppListener(final CloseAppListener closeAppAdapter) {
        this.closeAppAdapter = closeAppAdapter;
    }

    /**
     * It closes the App gracefully.
     *
     */
    @Override
    public final void closeGracefully() {
        try {
            // The Supervisor is a top-level process with no parent to force-kill
            // it, so it guards its own shutdown against a deadlocked teardown.
            ShutdownGuard.start();
            long timestamp = System.currentTimeMillis();

            this.endPeriodicReports();

            // Close the app...
            // Make a call on the app layer to close nicely...
            if (this.closeAppAdapter != null) {
                LOGGER.log(Level.INFO,
                        "Triggering the closeAppAdapter of the app business logic...");
                this.closeAppAdapter.onClose(); // Time to sleep, boy!
            }

            // Should close them safely as well...
//        provider.getMCServices().closeServices();
//        provider.getCOMServices().closeServices();
            this.getCOMServices().closeAll();

            // Exit the Java application
            long duration = System.currentTimeMillis() - timestamp;
            LOGGER.log(Level.INFO,
                    "Success! The currently running Java Virtual Machine will now terminate. "
                    + "(NanoSat MO Supervisor closed in: " + duration + " ms)\n");
        } catch (NMFException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
        }

        System.exit(0);
    }

    /**
     * Initializes the mission-specific Platform services and registers them in the given
     * COM services stack.
     *
     * @param comServices the COM services stack the Platform services register with
     */
    public abstract void initPlatformServices(COMServicesProvider comServices);
}
