/* ----------------------------------------------------------------------------
 * Copyright (C) 2021      European Space Agency
 *                         European Space Operations Centre
 *                         Darmstadt
 *                         Germany
 * ----------------------------------------------------------------------------
 * System                : ESA NanoSat MO Framework
 * ----------------------------------------------------------------------------
 * Licensed under European Space Agency Public License (ESA-PL) Weak Copyleft - v2.4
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
package esa.mo.com.impl.provider;

import esa.mo.com.impl.util.COMServicesProvider;
import esa.mo.com.impl.util.HelperArchive;
import esa.mo.com.impl.util.HelperCOM;
import esa.mo.helpertools.misc.RepeatedCalls;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.ccsds.moims.mo.com.DuplicateException;
import org.ccsds.moims.mo.com.InvalidArgumentException;
import org.ccsds.moims.mo.com.directory.DirectoryHelper;
import org.ccsds.moims.mo.com.directory.DirectoryServiceInfo;
import org.ccsds.moims.mo.com.directory.provider.DirectoryInheritanceSkeleton;
import org.ccsds.moims.mo.com.structures.*;
import org.ccsds.moims.mo.mal.AuthorisationFailException;
import org.ccsds.moims.mo.mal.InternalException;
import org.ccsds.moims.mo.mal.MALException;
import org.ccsds.moims.mo.mal.MALInteractionException;
import org.ccsds.moims.mo.mal.UnknownException;
import org.ccsds.moims.mo.mal.helpertools.connections.ConfigurationProviderSingleton;
import org.ccsds.moims.mo.mal.helpertools.connections.ConnectionProvider;
import org.ccsds.moims.mo.mal.helpertools.connections.ServicesConnectionDetails;
import org.ccsds.moims.mo.mal.helpertools.connections.SingleConnectionDetails;
import org.ccsds.moims.mo.mal.provider.MALInteraction;
import org.ccsds.moims.mo.mal.provider.MALProvider;
import org.ccsds.moims.mo.mal.structures.*;
import org.ccsds.moims.mo.mal.transport.MALMessageHeader;

/**
 * Directory service Provider.
 */
public class DirectoryProviderServiceImpl extends DirectoryInheritanceSkeleton {

    private static final Logger LOGGER
            = Logger.getLogger(DirectoryProviderServiceImpl.class.getName());

    private MALProvider directoryServiceProvider;
    private boolean initialiased = false;
    private boolean running = false;
    private final ConnectionProvider connection = new ConnectionProvider();
    /** The providers currently advertised, keyed by their COM object instance id. */
    private final Map<Long, Provider> providersAvailable = new ConcurrentHashMap<>();
    /**
     * Held while an operation reads and changes {@link #providersAvailable} and
     * the Archive, so that the operations do not interleave.
     */
    private final Object lock = new Object();
    private COMServicesProvider comServices;
    /** The names of the providers whose entries this service added for itself. */
    private final Set<String> ownEntries = ConcurrentHashMap.newKeySet();
    private volatile EntryCheck entryCheck;
    private final RepeatedCalls repeatedCalls = new RepeatedCalls();

    /**
     * Checks that a consumer may add or remove the entry of a provider, such as
     * the access control of the Supervisor.
     */
    @FunctionalInterface
    public interface EntryCheck {

        /**
         * Checks that the consumer of a request may add or remove the entry of
         * the given provider.
         *
         * @param header the header of the request
         * @param entry the name of the provider whose entry the request adds or removes
         * @param operation the operation: add or remove
         * @param own true if this service added the entry for itself
         * @throws AuthorisationFailException if the request is refused
         */
        void check(MALMessageHeader header, String entry, String operation, boolean own)
                throws AuthorisationFailException;
    }

    /**
     * Default constructor.
     */
    public DirectoryProviderServiceImpl() {
    }

    /**
     * Creates the MAL objects, the publisher used to create updates and starts
     * the publishing thread
     *
     * @param comServices The COM services.
     * @throws MALException On initialisation error.
     */
    public synchronized void init(COMServicesProvider comServices) throws MALException {
        long timestamp = System.currentTimeMillis();
        this.comServices = comServices;

        // shut down old service transport
        if (directoryServiceProvider != null) {
            connection.closeAll();
        }

        directoryServiceProvider = connection.startService(
                DirectoryHelper.DIRECTORY_SERVICE, false, this);

        running = true;
        initialiased = true;
        timestamp = System.currentTimeMillis() - timestamp;
        LOGGER.info("Directory service: READY! (" + timestamp + " ms)");
    }

    private static AddressDetails getServiceAddressDetails(final SingleConnectionDetails conn) {
        return new AddressDetails(conn.getProviderURI(), conn.getBrokerURI());
    }

    private static AddressDetailsList findAddressDetailsListOfService(final ServiceId key,
            final ServiceCapabilityList capabilities) {
        if (key == null) {
            return null;
        }

        // Iterate all capabilities until you find the serviceName
        for (ServiceCapability capability : capabilities) {
            if (capability != null) {
                if (key.equals(capability.getServiceId())) {
                    return capability.getServiceAddresses();
                }
            }
        }

        return null; // Not found!
    }

    /**
     * Builds a {@link ServiceId} from a list of three integers (area, service and version).
     *
     * @param keys the area number, service number and area version, in that order
     * @return the corresponding service id
     */
    public static ServiceId generateServiceKey(final IntegerList keys) {
        return new ServiceId(new UShort(keys.get(0)), new UShort(keys.get(1)), new UOctet(keys.get(2).shortValue()));
    }

    /**
     * Closes all running threads and releases the MAL resources.
     */
    public void close() {
        try {
            if (null != directoryServiceProvider) {
                directoryServiceProvider.close();
            }

            connection.closeAll();
            running = false;
        } catch (MALException ex) {
            LOGGER.log(Level.WARNING, "Exception during close down of the provider {0}", ex);
        }
    }

    @Override
    public ConnectionProvider getConnection() {
        return this.connection;
    }

    /**
     * Sets what checks that a consumer may add or remove the entry of a
     * provider. Without one, a consumer may add or remove every entry except
     * those that this service added for itself.
     *
     * @param check the check
     */
    public void setEntryCheck(final EntryCheck check) {
        this.entryCheck = check;
    }

    /**
     * Checks that the consumer of an interaction may add or remove the entry of
     * the given provider. This service itself, which makes no interaction, may
     * add or remove every entry.
     */
    private void checkEntry(final String entry, final String operation, final MALInteraction interaction)
            throws AuthorisationFailException {
        if (interaction == null) {
            return;
        }
        boolean own = ownEntries.contains(entry);
        EntryCheck check = this.entryCheck;
        if (check != null) {
            check.check(interaction.getMessageHeader(), entry, operation, own);
        } else if (own) {
            String caller = String.valueOf(interaction.getMessageHeader().getFromURI().getValue());
            this.logCall("refused", "Refused: " + RepeatedCalls.loggable(caller) + " tried to " + operation
                    + " the entry of '" + entry + "', which this Directory added for itself");
            throw new AuthorisationFailException("Only the provider '" + entry
                    + "' may " + operation + " its entry in the Directory");
        }
    }

    @Override
    public ProviderList lookup(final ServiceFilter filter, final MALInteraction interaction)
            throws InvalidArgumentException, MALException {
        if (filter == null) { // Is the input null?
            throw new InvalidArgumentException("The filter field must not be NULL");
        }

        final IdentifierList inputDomain = filter.getDomain();

        // Check if the domain contains any wildcard that is not in the end, if so, throw error
        for (int i = 0; inputDomain != null && i < inputDomain.size(); i++) {
            Identifier domainPart = inputDomain.get(i);

            if (domainPart.toString().equals("*") && i != (inputDomain.size() - 1)) {
                throw new InvalidArgumentException("The domain field may contain the wildcard only as its last part");
            }
        }

        final HashMap<Long, Provider> list;

        synchronized (lock) {
            list = new HashMap<>(providersAvailable);
        }

        LongList keys = new LongList();
        keys.addAll(list.keySet());

        // Initialize the final Provider Summary List
        ProviderList outputList = new ProviderList();

        // Filter...
        for (int i = 0; i < keys.size(); i++) { // Filter through all providers
            Provider provider = list.get(keys.get(i));

            // Check service provider name: NULL and '*' match every name (requirement: Directory.lookup#5)
            Identifier name = filter.getProviderName();
            if (name != null && !name.toString().equals("*")) {
                if (!provider.getProviderName().toString().equals(name.toString())) {
                    continue;
                }
            }

            // A NULL domain matches every domain (requirement: Directory.lookup#7)
            if (inputDomain != null && HelperCOM.domainContainsWildcard(inputDomain)) {  // Does it contain a wildcard in the filter?
                // Compare each object one by one...

                if (!HelperCOM.domainMatchesWildcardDomain(provider.getDomain(), inputDomain)) {
                    continue;
                }

            } else if (inputDomain != null && !inputDomain.equals(provider.getDomain())) {
                continue;
            }

            // Set the Provider Details structure
            ServiceCapabilityList outCap = new ServiceCapabilityList();

            // Go through all the services and check each service:
            // a NULL serviceId matches every service (requirement: Directory.lookup#9)
            final ServiceId serviceId = filter.getServiceId();
            for (ServiceCapability serviceCapability : provider.getServiceCapabilities()) {
                // Check service key - area field
                if (serviceId != null && serviceId.getKeyArea().getValue() != 0) {
                    if (!serviceCapability.getServiceId().getKeyArea().equals(serviceId.getKeyArea())) {
                        continue;
                    }
                }

                // Check service key - service field
                if (serviceId != null && serviceId.getKeyService().getValue() != 0) {
                    if (!serviceCapability.getServiceId().getKeyService().equals(serviceId.getKeyService())) {
                        continue;
                    }
                }

                // Check service key - version field
                if (serviceId != null && serviceId.getKeyAreaVersion().getValue() != 0) {
                    if (!serviceCapability.getServiceId().getKeyAreaVersion().equals(
                            serviceId.getKeyAreaVersion())) {
                        continue;
                    }
                }

                ServiceCapability newServiceCapability = new ServiceCapability(
                        serviceCapability.getServiceId(),
                        serviceCapability.getServiceProperties(),
                        new AddressDetailsList()
                );

                IdentifierList schemeFilter = filter.getAddressSchemeFilter();
                if (schemeFilter != null && !schemeFilter.isEmpty()) {
                    for (AddressDetails addr : serviceCapability.getServiceAddresses()) {
                        String uri = addr.getServiceURI().toString();
                        for (Identifier scheme : schemeFilter) {
                            if (uri.startsWith(scheme.getValue())) {
                                newServiceCapability.getServiceAddresses().add(addr);
                                break;
                            }
                        }
                    }
                } else {
                    newServiceCapability.getServiceAddresses().addAll(serviceCapability.getServiceAddresses());
                }

                // Add the service to the list of matching services
                outCap.add(newServiceCapability);
            }

            // It passed all the tests!
            outputList.add(new Provider(keys.get(i),
                    provider.getProviderName(), provider.getDomain(), outCap,
                    provider.getProviderAddresses(), provider.getProviderType()));
        }

        // Errors
        // The operation does not return any errors.
        return outputList;  // requirement: Directory.lookup#3
    }

    @Override
    public Long add(final Provider newProviderDetails, final MALInteraction interaction)
            throws InvalidArgumentException, AuthorisationFailException, InternalException, MALException {
        checkProviderDetails(newProviderDetails);
        Identifier serviceProviderName = newProviderDetails.getProviderName();

        synchronized (lock) {
            checkEntry(serviceProviderName.getValue(), "add", interaction);

            ArchiveDetailsList archDetails = (interaction == null)
                    ? HelperArchive.generateArchiveDetailsList(null,
                            connection.getPrimaryConnectionDetails().getProviderURI())
                    : HelperArchive.generateArchiveDetailsList((Long) null, interaction.getMessageHeader().getFromURI());

            // Check if there are comServices...
            if (comServices == null) {
                throw new InternalException("The COM services are not available");
            }

            // Check if the archive is available...
            if (comServices.getArchiveService() == null) {
                throw new InternalException("The Archive service is not available");
            }

            HeterogeneousList body = new HeterogeneousList();
            body.add(newProviderDetails);

            // Store the Provider COM object in the Archive and get an object instance identifier
            final LongList returnedProvObjIds;
            try {
                returnedProvObjIds = comServices.getArchiveService().store(true,
                        DirectoryServiceInfo.PROVIDER_OBJECT_TYPE, ConfigurationProviderSingleton.getDomain(),
                        archDetails, body, null);
            } catch (DuplicateException | InvalidArgumentException ex) {
                LOGGER.log(Level.SEVERE, "The Provider object could not be stored", ex);
                throw new InternalException("The Provider object could not be stored: " + ex.getMessage());
            }

            if (returnedProvObjIds.isEmpty()) {
                throw new InternalException("The Archive returned no id for the Provider object");
            }

            Long provObjId = returnedProvObjIds.get(0);

            // The new entry is stored, so the old entry of the same provider can go:
            // if the store had failed, the old entry would have been kept
            for (Long key : new HashMap<>(providersAvailable).keySet()) {
                Provider provider = this.providersAvailable.get(key);
                if (serviceProviderName.getValue().equals(provider.getProviderName().getValue())) {
                    this.logCall("replaced", "There was already a provider with the name '"
                            + RepeatedCalls.loggable(serviceProviderName.getValue())
                            + "' in the Directory service. Replacing it with the new one...");
                    removeEntry(key);
                }
            }

            this.providersAvailable.put(provObjId, newProviderDetails);
            if (interaction == null) {
                ownEntries.add(serviceProviderName.getValue());
            }
            return provObjId;
        }
    }

    @Override
    public void remove(Long providerObjectKey, MALInteraction interaction)
            throws UnknownException, InvalidArgumentException, AuthorisationFailException, MALException {
        if (providerObjectKey == null || providerObjectKey == 0) {
            throw new InvalidArgumentException(null);
        }
        synchronized (lock) {
            if (!this.providersAvailable.containsKey(providerObjectKey)) { // The requested provider does not exist
                throw new UnknownException(null);
            }
            checkEntry(this.providersAvailable.get(providerObjectKey).getProviderName().getValue(),
                    "remove", interaction);
            removeEntry(providerObjectKey);
        }
    }

    /**
     * Logs a call, unless one of the same kind was already logged in this
     * minute, so that a consumer that repeats a call cannot fill the log.
     */
    private void logCall(final String kind, final String what) {
        if (repeatedCalls.add(kind, what)) {
            LOGGER.warning(what);
        }
    }

    /**
     * Checks the provider details of an add request.
     *
     * @param details The provider details.
     * @throws InvalidArgumentException if the details are NULL, the name or the
     * domain is empty or holds the wildcard, or a ServiceId holds a '0'.
     */
    private static void checkProviderDetails(final Provider details) throws InvalidArgumentException {
        if (details == null) {
            throw new InvalidArgumentException("The newProviderDetails field must not be NULL");
        }
        Identifier name = details.getProviderName();
        if (name == null || name.getValue() == null || name.getValue().isEmpty()
                || name.getValue().contains("*")) {
            throw new InvalidArgumentException("The providerName must not be empty or contain the wildcard '*'");
        }
        IdentifierList domain = details.getDomain();
        if (domain == null || domain.isEmpty() || HelperCOM.domainContainsWildcard(domain)) {
            throw new InvalidArgumentException("The domain must not be empty or contain the wildcard '*'");
        }
        if (details.getServiceCapabilities() != null) {
            for (ServiceCapability capability : details.getServiceCapabilities()) {
                ServiceId id = capability.getServiceId();
                if (id.getKeyArea().getValue() == 0 || id.getKeyService().getValue() == 0
                        || id.getKeyAreaVersion().getValue() == 0) {
                    throw new InvalidArgumentException("The area, service and version of a ServiceId must not be '0'");
                }
            }
        }
    }

    /** Removes an entry, from the Archive too, without any check. The caller holds the lock. */
    private void removeEntry(final Long providerObjectKey) throws MALException {
        ArchiveManager manager = comServices.getArchiveService().getArchiveManager();
        IdentifierList domain = ConfigurationProviderSingleton.getDomain();
        LongList providerIds = new LongList();
        providerIds.add(providerObjectKey);
        manager.removeEntries(DirectoryServiceInfo.PROVIDER_OBJECT_TYPE, domain, providerIds, null);

        this.providersAvailable.remove(providerObjectKey); // Remove the provider...
    }

    /**
     * @return a copy of the entries of the providers, as they are now
     */
    protected List<Provider> providers() {
        synchronized (lock) {
            return new ArrayList<>(providersAvailable.values());
        }
    }

    /**
     * Withdraws the entry of a provider that is gone, such as an App whose
     * process ended without removing its entry. The entries that this service
     * added for itself are kept.
     *
     * @param providerName the name of the provider
     * @return true if an entry was withdrawn
     * @throws MALException if the entry could not be removed from the Archive
     */
    public boolean withdrawProvider(final String providerName) throws MALException {
        if (ownEntries.contains(providerName)) {
            return false;
        }
        boolean withdrawn = false;
        synchronized (lock) {
            for (Map.Entry<Long, Provider> entry : new HashMap<>(providersAvailable).entrySet()) {
                if (providerName.equals(entry.getValue().getProviderName().getValue())) {
                    removeEntry(entry.getKey());
                    withdrawn = true;
                }
            }
        }
        return withdrawn;
    }

    /**
     * Withdraws all the currently advertised providers from the Directory.
     *
     * @throws UnknownException if a provider to remove is unknown
     * @throws InvalidArgumentException if an argument is invalid
     * @throws MALException if a communication error occurs
     */
    public void withdrawAllProviders() throws UnknownException, InvalidArgumentException, MALException {
        synchronized (lock) {
            for (Long key : providersAvailable.keySet()) {
                removeEntry(key);
            }
        }
    }

    /**
     * Advertises this provider in the Directory using the global connection details.
     *
     * @param providerName the name to advertise the provider under
     * @return the published provider
     */
    public Provider loadURIs(final String providerName) {
        return loadURIs(providerName, null);
    }

    /**
     * Advertises this provider in the Directory using the global connection details.
     *
     * @param providerName the name to advertise the provider under
     * @param providerType the type of provider, or {@code null} for the default
     * @return the published provider
     */
    public Provider loadURIs(final String providerName, final NMFProviderType providerType) {
        ServicesConnectionDetails primaryConnectionDetails = ConnectionProvider.getGlobalProvidersDetailsPrimary();
        ServicesConnectionDetails secondaryAddresses = ConnectionProvider.getGlobalProvidersDetailsSecondary();

        // Services' connections
        HashMap<String, SingleConnectionDetails> connsMap = primaryConnectionDetails.getServices();
        Object[] serviceNames = connsMap.keySet().toArray();

        final ServiceCapabilityList capabilities = new ServiceCapabilityList();

        // Iterate all the services and make them available...
        for (Object serviceName : serviceNames) {
            SingleConnectionDetails conn = connsMap.get((String) serviceName);
            AddressDetails serviceAddress = DirectoryProviderServiceImpl.getServiceAddressDetails(conn);
            AddressDetailsList serviceAddresses = new AddressDetailsList();
            serviceAddresses.add(serviceAddress);
            ServiceId key = DirectoryProviderServiceImpl.generateServiceKey(conn.getServiceKey());
            ServiceCapability capability = new ServiceCapability(key, new NamedValueList(), serviceAddresses);
            capabilities.add(capability);
        }

        // Second iteration needed here for the secondaryAddresses
        if (secondaryAddresses != null) {
            connsMap = secondaryAddresses.getServices();
            serviceNames = connsMap.keySet().toArray();

            for (Object serviceName : serviceNames) {
                SingleConnectionDetails conn2 = connsMap.get((String) serviceName);
                AddressDetails serviceAddress = DirectoryProviderServiceImpl.getServiceAddressDetails(conn2);
                ServiceId key2 = DirectoryProviderServiceImpl.generateServiceKey(conn2.getServiceKey());
                AddressDetailsList serviceAddresses
                        = DirectoryProviderServiceImpl.findAddressDetailsListOfService(key2, capabilities);
                ServiceCapability capability;

                if (serviceAddresses == null) { // If not found
                    serviceAddresses = new AddressDetailsList();

                    // Then create a new capability object
                    capability = new ServiceCapability(key2, new NamedValueList(), serviceAddresses);
                    capabilities.add(capability);
                }
                serviceAddresses.add(serviceAddress);
            }
        }

        Provider newProviderDetails = new Provider(null,
                new Identifier(providerName),
                ConfigurationProviderSingleton.getDomain(),
                capabilities,
                new AddressDetailsList(),
                providerType);

        try {
            this.add(newProviderDetails, null);
            return newProviderDetails;
        } catch (InvalidArgumentException | AuthorisationFailException | InternalException | MALException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
        }

        return null;
    }

    @Override
    public FileList getAreaXML(String filename, MALInteraction interaction)
            throws InvalidArgumentException, UnknownException, InternalException, MALException {
        if (filename == null || filename.isEmpty()) {
            throw new InvalidArgumentException("The filename field must not be NULL or empty");
        }
        try {
            FileList result = AreaXMLExtractor.loadAreaXML(filename);
            if (result == null && !"*".equals(filename)) {
                throw new UnknownException(null);
            }
            return result;
        } catch (IOException ex) {
            LOGGER.log(Level.SEVERE, "Failed to load XML resources from classpath", ex);
            throw new InternalException("Failed to load XML resources: " + ex.getMessage());
        }
    }

}
