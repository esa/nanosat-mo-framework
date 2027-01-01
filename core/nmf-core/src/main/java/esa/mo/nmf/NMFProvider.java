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
package esa.mo.nmf;

import esa.mo.com.impl.provider.DirectoryProviderServiceImpl;
import esa.mo.com.impl.util.COMServicesProvider;
import esa.mo.helpertools.misc.Const;
import esa.mo.mc.impl.provider.ParameterInstance;
import esa.mo.platform.impl.util.PlatformServicesConsumer;
import esa.mo.reconfigurable.provider.PersistProviderConfiguration;
import esa.mo.reconfigurable.provider.ReconfigurableProvider;
import esa.mo.reconfigurable.service.ConfigurationChangeListener;
import esa.mo.reconfigurable.service.ReconfigurableService;
import esa.mo.sm.impl.provider.HeartbeatProviderServiceImpl;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Properties;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.ccsds.moims.mo.com.COMHelper;
import org.ccsds.moims.mo.com.structures.ObjectKeysList;
import org.ccsds.moims.mo.mal.MALContextFactory;
import org.ccsds.moims.mo.mal.MALException;
import org.ccsds.moims.mo.mal.helpertools.helpers.HelperMisc;
import org.ccsds.moims.mo.mal.structures.Attribute;
import org.ccsds.moims.mo.mal.structures.Identifier;
import org.ccsds.moims.mo.mal.structures.UInteger;
import org.ccsds.moims.mo.mal.structures.URI;
import org.ccsds.moims.mo.mc.MCHelper;
import org.ccsds.moims.mo.mc.structures.AttributeValueList;
import org.ccsds.moims.mo.platform.PlatformHelper;
import org.ccsds.moims.mo.sm.SMHelper;

/**
 * The generic NMF Provider. Includes a Heartbeat service and a Directory
 * service. Selects the transport layer based on the values of the
 * transport.properties file. Provides a mechanism to set a listener for change
 * of configuration.
 *
 * @author Cesar Coelho
 */
public abstract class NMFProvider implements ReconfigurableProvider, NMFInterface {

    /** Error message used when the Monitor and Control services have not been initialized. */
    protected final static String MC_SERVICES_NOT_INITIALIZED = "The M&C services were not initialized!";
    /** The objId of the configuration to be used by the provider. */
    protected final static Long DEFAULT_PROVIDER_CONFIGURATION_OBJID = (long) 1;
    /** The COM services stack (Archive, Directory, ...) provided by this provider. */
    protected final COMServicesProvider comServices = new COMServicesProvider();
    /** The Heartbeat service exposing the provider's liveness. */
    protected final HeartbeatProviderServiceImpl heartbeatService = new HeartbeatProviderServiceImpl();
    /** The Directory service advertising this provider's services. */
    protected final DirectoryProviderServiceImpl directoryService = new DirectoryProviderServiceImpl();
    /** The Monitor and Control services stack; {@code null} until {@link #startMCServices} is called. */
    protected MCServicesProviderNMF mcServices;
    /** Consumer of the Platform services offered by the Supervisor. */
    protected PlatformServicesConsumer platformServices;
    /** Listener notified when the app is requested to close; {@code null} if none is set. */
    protected CloseAppListener closeAppAdapter = null;
    /** Listener notified when the provider configuration changes; {@code null} if none is set. */
    protected ConfigurationChangeListener providerConfigurationAdapter = null;
    /** The name this provider registers under in the Directory service. */
    protected String providerName;
    /** Provider start time, in milliseconds since the epoch. */
    protected long startTime;

    /** Handles persistence of the provider configuration across restarts. */
    protected PersistProviderConfiguration providerConfiguration;
    /** The reconfigurable services whose configuration is persisted and restored. */
    protected final ArrayList<ReconfigurableService> reconfigurableServices = new ArrayList<>();

    /**
     * Default constructor for the generic NMF provider.
     */
    protected NMFProvider() {
    }

    /**
     * Initializes the NMF provider using a monitoring and control adapter that
     * connects to the Monitor and Control services.
     *
     * @param mcAdapter The Monitor and Control Adapter.
     */
    public abstract void init(final MonitorAndControlNMFAdapter mcAdapter);

    @Override
    public COMServicesProvider getCOMServices() throws NMFException {
        return comServices;
    }

    @Override
    public MCServicesProviderNMF getMCServices() throws NMFException {
        if (this.mcServices == null) {
            throw new NMFException("The Monitor and Control services are not available.");
        }

        return mcServices;
    }

    @Override
    public PlatformServicesConsumer getPlatformServices() throws NMFException {
        if (this.platformServices == null) {
            throw new NMFException("The Platform services are not available.");
        }

        return platformServices;
    }

    @Override
    public void reportExecutionProgress(final boolean success, final int errorNumber,
            final int progressStage, final int totalNumberOfProgressStages,
            final long executionId) throws NMFException {
        if (this.getMCServices() == null) {
            throw new NMFException(MC_SERVICES_NOT_INITIALIZED);
        }

        try {
            this.getMCServices().getActionService().reportExecutionProgress(success,
                    new UInteger(errorNumber), progressStage, totalNumberOfProgressStages, executionId);
        } catch (IOException ex) {
            throw new NMFException("The action execution progress could not be reported!", ex);
        }
    }

    @Override
    public Long publishAlertEvent(final String alertDefinitionName,
            final AttributeValueList attributeValues) throws NMFException {
        if (this.getMCServices() == null) {
            throw new NMFException(MC_SERVICES_NOT_INITIALIZED);
        }

        return this.getMCServices().getAlertService().publishAlertEvent(null,
                new Identifier(alertDefinitionName), attributeValues, null);
    }

    @Override
    public Boolean pushParameterValue(final String name, final Serializable content) throws NMFException {
        if (this.getMCServices() == null) {
            throw new NMFException(MC_SERVICES_NOT_INITIALIZED);
        }

        // The Parameter service decides on archiving, from Const.STORE_IN_ARCHIVE_PROPERTY
        return this.getMCServices().getParameterService().pushMultipleParameterValues(toParameterInstances(name, content));
    }

    @Override
    public Boolean pushParameterValue(final String name,
            final Serializable content, final boolean storeIt) throws NMFException {
        if (this.getMCServices() == null) {
            throw new NMFException(MC_SERVICES_NOT_INITIALIZED);
        }

        return this.getMCServices().getParameterService().pushMultipleParameterValues(toParameterInstances(name, content), storeIt);
    }

    private static ArrayList<ParameterInstance> toParameterInstances(final String name,
            final Serializable content) throws NMFException {
        Object obj = Attribute.javaType2Attribute(content); // Convert to MAL type if possible

        // Only MO attribute types can be pushed. Arbitrary objects are no longer
        // serialized into a Blob, so that untrusted bytes cannot later be deserialized.
        if (!(obj instanceof Attribute)) {
            throw new NMFException("The value of parameter '" + name + "' is not an MO attribute type. "
                    + "Pushing arbitrary serializable objects as parameter values is no longer supported.");
        }

        ParameterInstance instance = new ParameterInstance(new Identifier(name), (Attribute) obj, null);
        ArrayList<ParameterInstance> parameters = new ArrayList<>(1); // We just add 1 element
        parameters.add(instance);
        return parameters;
    }

    /**
     * Pushes a set of parameter values to the Parameter service in a single call.
     *
     * @param parameters the parameter instances to push
     * @param storeIt {@code true} to also store the values in the COM Archive
     * @return {@code true} if the values were successfully pushed
     * @throws NMFException if the Monitor and Control services are not initialized
     */
    public Boolean pushMultipleParameterValues(final ArrayList<ParameterInstance> parameters,
            final boolean storeIt) throws NMFException {
        if (this.getMCServices() == null) {
            throw new NMFException(MC_SERVICES_NOT_INITIALIZED);
        }

        return this.getMCServices().getParameterService().pushMultipleParameterValues(parameters, storeIt);
    }

    /**
     * Creates and initializes the Monitor and Control services from the given adapter and
     * registers them as reconfigurable services. Does nothing if {@code mcAdapter} is
     * {@code null}.
     *
     * @param mcAdapter the Monitor and Control adapter, or {@code null} to skip M&amp;C setup
     * @throws MALException if the Monitor and Control services fail to initialize
     */
    public final void startMCServices(MonitorAndControlNMFAdapter mcAdapter) throws MALException {
        if (mcAdapter != null) {
            mcServices = new MCServicesProviderNMF();
            mcServices.init(comServices, mcAdapter);
            // Until the adapter registered its parameters, which comes after the
            // previous configuration is loaded: they cannot be read before
            mcServices.holdPeriodicReporting();
            this.reconfigurableServices.add(mcServices.getActionService());
            this.reconfigurableServices.add(mcServices.getParameterService());
            this.reconfigurableServices.add(mcServices.getAggregationService());
            this.reconfigurableServices.add(mcServices.getAlertService());
        }
    }

    /**
     * Ends the periodic reports of a provider that closes. It has to be called
     * before the provider closes anything that the values can come from, such
     * as a device or the connection to the Supervisor.
     */
    protected final void endPeriodicReports() {
        if (mcServices != null) {
            mcServices.holdPeriodicReporting();
        }
    }

    /**
     * Sets the transport dispatcher executor threads configurations.
     */
    public void configureTransportThreads() {
        System.setProperty("org.ccsds.moims.mo.mal.transport.gen.inputprocessors", "5");

        // Clean up idle threads after 2 seconds:  (does not seem to work)
        // System.setProperty("org.ccsds.moims.mo.mal.transport.gen.idleinputprocessors", "2");
        // let's have a minimum of 2 threads:  (does not seem to work)
        // System.setProperty("org.ccsds.moims.mo.mal.transport.gen.mininputprocessors", "2");
    }

    @Override
    public void setOnConfigurationChangeListener(ConfigurationChangeListener configurationAdapter) {
        this.providerConfigurationAdapter = configurationAdapter;
    }

    @Override
    public ArrayList<ReconfigurableService> getServices() {
        return reconfigurableServices;
    }

    @Override
    public Boolean reloadConfiguration(ObjectKeysList configurationObjectDetails) {
        throw new UnsupportedOperationException("The NMF does no support reconfiguration.");
    }

    @Override
    public ObjectKeysList getCurrentConfiguration() {
        throw new UnsupportedOperationException("The NMF does no support reconfiguration.");
    }

    @Override
    public Identifier getProviderName() {
        return new Identifier(this.providerName);
    }

    @Override
    public void setCloseAppListener(final CloseAppListener closeAppAdapter) {
        this.closeAppAdapter = closeAppAdapter;
    }

    /**
     * Returns the listener notified when the app is requested to close.
     *
     * @return the close-app listener, or {@code null} if none is set
     */
    public CloseAppListener getCloseAppListener() {
        return this.closeAppAdapter;
    }

    /**
     * Hints the GC to do Garbage Collection and also hints it to go through the
     * finalization method of the pending finalization objects.
     */
    public void hintGC() {
        System.gc();
        System.runFinalization();
    }

    /**
     * Reads the first line of the file that carries the Central Directory
     * service URI. Returns null if the file was not found.
     *
     * @return The URI of the Central Directory service or null if not found.
     */
    public final URI readCentralDirectoryServiceURI() {
        if (System.getProperty(Const.CENTRAL_DIRECTORY_URI_PROPERTY) != null) {
            return new URI(System.getProperty(Const.CENTRAL_DIRECTORY_URI_PROPERTY));
        } else {
            String path = ".."
                    + File.separator + ".."
                    + File.separator
                    + Const.NANOSAT_MO_SUPERVISOR_NAME
                    + File.separator
                    + Const.FILENAME_CENTRAL_DIRECTORY_SERVICE;
            Logger.getLogger(NMFProvider.class.getName()).log(Level.INFO,
                    "Property {0} not set. Falling back to reading from {1}.",
                    new Object[]{Const.CENTRAL_DIRECTORY_URI_PROPERTY, path});

            File file = new File(path); // Select the file that we want to read from

            // Get the text out of that file...
            try (BufferedReader br = new BufferedReader(
                    new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
                String line = br.readLine(); // Reads the first line!
                return new URI(line);
            } catch (FileNotFoundException ex) {
                Logger.getLogger(NMFProvider.class.getName()).log(Level.WARNING,
                        "The File {0} could not be found!", file.getPath());
                return null;
            } catch (IOException ex) {
                Logger.getLogger(NMFProvider.class.getName()).log(
                        Level.SEVERE, "An error happened!", ex);
            }
            return null;
        }
    }

    /**
     * The transport that is used when there is no transport.properties file to
     * say otherwise: MAL TCP/IP with the fixed binary encoding.
     *
     * @return The properties that select the default transport.
     */
    protected static Properties getTransportDefaults() {
        Properties props = new Properties();
        props.setProperty("org.ccsds.moims.mo.mal.transport.default.protocol", "maltcp://");
        props.setProperty("org.ccsds.moims.mo.mal.transport.protocol.maltcp",
                "esa.mo.mal.transport.tcpip.TCPIPTransportFactoryImpl");
        props.setProperty("org.ccsds.moims.mo.mal.encoding.protocol.maltcp",
                "esa.mo.mal.encoder.binary.fixed.FixedBinaryStreamFactory");
        props.setProperty("org.ccsds.moims.mo.mal.transport.tcpip.autohost", "true");
        return props;
    }

    /**
     * Sets the default transport in this process and stops the properties files
     * from being looked for afterwards. A property given on the command line is
     * left as it is, so a -D always wins.
     */
    protected static void useDefaultTransport() {
        getTransportDefaults().forEach(System.getProperties()::putIfAbsent);
        // "PropertiesLoadedFlag" is the skip guard of the HelperMisc: set it so
        // that a later loadPropertiesFile() call leaves the files alone.
        System.setProperty("PropertiesLoadedFlag", "true");
    }

    /**
     * Reads the provider and transport properties files, and falls back to the
     * default transport when neither of them is there.
     *
     * A provider that is deployed without those files is not misconfigured, it
     * simply has nothing to say beyond the defaults, so their absence is passed
     * over rather than reported. A file that is present is always read.
     */
    protected static void loadPropertiesOrDefaults() {
        boolean hasProvider = new File(System.getProperty("provider.properties",
                HelperMisc.PROVIDER_PROPERTIES_FILE)).exists();
        boolean hasTransport = new File(System.getProperty("transport.properties",
                HelperMisc.TRANSPORT_PROPERTIES_FILE)).exists();

        if (!hasProvider && !hasTransport) {
            useDefaultTransport();
            return;
        }

        HelperMisc.loadPropertiesFile();
    }

    /**
     * Loads the MO Elements for all the sets of services.
     */
    public static void loadMOElements() {
        Thread t1 = new Thread() {
            @Override
            public void run() {
                long duration = System.currentTimeMillis();
                // Load the MAL factories for the supported services
                MALContextFactory.getElementsRegistry().loadFullArea(COMHelper.COM_AREA);
                MALContextFactory.getElementsRegistry().loadFullArea(MCHelper.MC_AREA);
                MALContextFactory.getElementsRegistry().loadFullArea(SMHelper.SM_AREA);
                MALContextFactory.getElementsRegistry().loadFullArea(PlatformHelper.PLATFORM_AREA);

                duration = System.currentTimeMillis() - duration;
                Logger.getLogger(NMFProvider.class.getName()).log(Level.INFO,
                        "The MO Areas were loaded in: {0} ms", duration);
            }
        };
        t1.start();
    }

    /**
     * Writes the Central Directory service URI (and an optional secondary URI) to the file
     * read back by {@link #readCentralDirectoryServiceURI()}.
     *
     * @param centralDirectoryURI the primary Central Directory service URI
     * @param secondaryURI an optional secondary URI written on the first line, or {@code null}
     */
    public final void writeCentralDirectoryServiceURI(final String centralDirectoryURI, final String secondaryURI) {
        String filename = Const.FILENAME_CENTRAL_DIRECTORY_SERVICE;

        try ( BufferedWriter wrt = new BufferedWriter(new FileWriter(filename, false))) {
            // Reset the files
            if (secondaryURI != null) {
                wrt.write(secondaryURI);
                wrt.write("\n");
            }

            wrt.write(centralDirectoryURI);
        } catch (IOException ex) {
            Logger.getLogger(NMFProvider.class.getName()).log(Level.WARNING,
                    "Unable to reset URI information from properties file: " + filename, ex);
        }
    }

    /**
     * Configures the COM Archive Database property to point to the correct
     * directory.
     */
    protected void configureCOMArchiveDatabaseLocation() {
        File dbFile = getDatabaseLocationInUserDirectory();
        String path = "jdbc:sqlite:" + dbFile.getAbsolutePath();
        System.setProperty("esa.nmf.archive.persistence.jdbc.url", path);
    }

    /**
     * Returns the major version of this java package.
     *
     * @return The major version of this java package.
     * @since 5.0
     */
    public static Integer getMajorVersionNMF() {
        String nmfVersion = getVersionNMF();

        int version = 1;
        if (nmfVersion != null) {
            // The conversion to Integer is on deliberate because
            // this way, no attempt of path injections can be made
            try {
                version = Integer.parseInt(nmfVersion.split("\\.")[0]);
            } catch (NumberFormatException ex) {
                Logger.getLogger(NMFProvider.class.getName()).log(Level.WARNING,
                        "The NMF version could not be read from: {0}", nmfVersion);
            }
        }
        return version;
    }

    /**
     * Returns the version of the NMF, as written by the build into the
     * nmf-version.properties resource. Unlike the jar manifest, the resource is
     * also there when the classes are loaded from a directory, such as in a
     * reactor build or from an IDE.
     *
     * @return The version of the NMF, or null if it cannot be read.
     * @since 6.0
     */
    public static String getVersionNMF() {
        try (InputStream in = NMFProvider.class.getResourceAsStream("nmf-version.properties")) {
            if (in == null) {
                Logger.getLogger(NMFProvider.class.getName()).log(Level.WARNING,
                        "The resource nmf-version.properties is missing, so the NMF version is not known");
                return null;
            }
            Properties properties = new Properties();
            properties.load(in);
            return properties.getProperty("version");
        } catch (IOException ex) {
            Logger.getLogger(NMFProvider.class.getName()).log(Level.WARNING,
                    "The resource nmf-version.properties could not be read", ex);
            return null;
        }
    }

    /**
     * Returns the COM Archive location for the database, inside the user
     * directory for the App or the Supervisor.
     *
     * @return The location for the database.
     */
    public File getDatabaseLocationInUserDirectory() {
        Integer version = getMajorVersionNMF();
        File nmfDir = AppStorage.getAppNMFInternalDir();
        return new File(nmfDir, "comArchive_v" + version + ".db");
    }

    /**
     * Generates a starting Banner that can be used for NMF Providers.
     *
     * @return The banner.
     */
    protected String generateStartBanner() {
        Properties p = System.getProperties();
        final String SEPARATOR = "------------\n";

        StringBuilder banner = new StringBuilder(256);
        banner.append("\n");
        banner.append(SEPARATOR);
        banner.append("NanoSat MO Framework\n");

        // OS version
        banner.append("OS: ");
        banner.append(p.getProperty("os.name", "?"));
        banner.append(" (version: ");
        banner.append(p.getProperty("os.version", "?"));
        banner.append(")\n");

        // User
        banner.append("Running as User: ");
        banner.append(p.getProperty("user.name", "?"));
        banner.append("\n");

        // Java version
        banner.append("Java: ");
        banner.append(p.getProperty("java.runtime.name", "?"));
        banner.append(" (version: ");
        banner.append(p.getProperty("java.runtime.version", "?"));
        banner.append(")\n");

        // MO services version
        /*
        banner.append("MO Services version: ");
        Package moPack = MALContextFactory.class.getPackage();
        String moVersion = moPack.getImplementationVersion();
        banner.append(moVersion == null ? "?" : moVersion);
        banner.append("\n");
         */
        // NMF version
        banner.append("NMF version: ");
        String nmfVersion = getVersionNMF();
        banner.append(nmfVersion == null ? "?" : nmfVersion);
        banner.append("\n");

        banner.append(SEPARATOR);
        return banner.toString();
    }

}
