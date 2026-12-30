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
package esa.mo.nmf.mcp;

import esa.mo.com.impl.util.HelperCommon;
import esa.mo.nmf.NMFConsumer;
import esa.mo.nmf.NMFProvider;
import esa.mo.nmf.accesscontrol.NMFAccessControl;
import io.modelcontextprotocol.json.McpJsonMapper;
import io.modelcontextprotocol.json.jackson3.JacksonMcpJsonMapperSupplier;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpServerFeatures;
import io.modelcontextprotocol.server.transport.StdioServerTransportProvider;
import io.modelcontextprotocol.spec.McpSchema;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.ccsds.moims.mo.com.structures.Provider;
import org.ccsds.moims.mo.com.structures.ServiceCapability;
import org.ccsds.moims.mo.com.structures.ProviderList;
import org.ccsds.moims.mo.mal.MALArea;
import org.ccsds.moims.mo.mal.MALContextFactory;
import org.ccsds.moims.mo.mal.ServiceInfo;
import org.ccsds.moims.mo.mal.structures.ServiceId;
import org.ccsds.moims.mo.mal.consumer.MALConsumer;
import org.ccsds.moims.mo.mal.helpertools.connections.ConnectionConsumer;
import org.ccsds.moims.mo.mal.helpertools.connections.SingleConnectionDetails;
import org.ccsds.moims.mo.mal.helpertools.helpers.HelperMisc;
import org.ccsds.moims.mo.mal.structures.URI;

/**
 * A Model Context Protocol server that exposes an NMF provider as MCP tools.
 * Every service the provider advertises in the Directory becomes tools, with
 * no list of services to keep: the server reads the provider's entry, opens a
 * consumer for each service it offers, and generates the tools from the service
 * metadata through the {@link OperationToolMapper}, so they reflect the
 * operations, fields and descriptions defined in the MO service XML, and a
 * service added to a provider appears on its own.
 *
 * <p>
 * It connects as a ground consumer (the same path as the CLI Tool) to the
 * Directory service URI passed as the first argument, then serves over stdio
 * until its client closes the standard input.
 *
 * <p>
 * A call fails if the provider does not answer within 10 minutes. The system
 * property {@value #TIME_LIMIT_PROPERTY} sets another time limit, in
 * milliseconds.
 */
public final class McpAdapterServer {

    private static final Logger LOGGER = Logger.getLogger(McpAdapterServer.class.getName());

    /** The time limit of the MAL for an interaction, which it only has if this property is set. */
    private static final String TIME_LIMIT_PROPERTY = "org.ccsds.moims.mo.mal.interaction.timeout";

    private static final String DEFAULT_TIME_LIMIT = "600000";

    /** What a client has to know to use the tools and is not in the schema of each of them. */
    private static final String INSTRUCTIONS = "Each tool is an operation of a service of an NMF provider, "
            + "with the name <service>_<operation>. The service XML specifies the operations and the data types. "
            + "Directory_getAreaXML returns it by the filename: area001-MAL.xml, area051-COM.xml, "
            + "area052-Monitor-and-Control.xml, area053-Software-Management.xml or area054-Platform.xml. "
            + "An argument or a field is NULL when it is left out. "
            + "A time in an answer is the number of milliseconds since 1970, and can be given as an argument "
            + "with this number in a string. A picture can be seen if it has the format PNG or JPG. Of any other "
            + "binary data, an answer has only the length. A call that takes too long ends with an error, "
            + "but the provider may still carry it out.";

    private McpAdapterServer() {
    }

    /**
     * Reads the services of a provider from the Directory, and serves them as
     * tools over stdio until the standard input is closed.
     *
     * @param args the URI of the Directory service, then optionally the name of
     * the provider, and {@code --credential-file} with the file of a credential
     * @throws Exception if the provider could not be read
     */
    public static void main(String[] args) throws Exception {
        String credentialFile = null;
        List<String> positionals = new ArrayList<>();
        for (int i = 0; i < args.length; i++) {
            if ("--credential-file".equals(args[i]) && i + 1 < args.length) {
                credentialFile = args[++i];
            } else {
                positionals.add(args[i]);
            }
        }

        if (positionals.isEmpty()) {
            System.err.println("Usage: McpAdapterServer <directory-service-uri> [provider-name] "
                    + "[--credential-file <file>]");
            System.exit(1);
        }
        String directoryURI = positionals.get(0);
        String providerName = (positionals.size() > 1) ? positionals.get(1) : null;

        // The MAL reads the property when it starts its first interaction
        if (System.getProperty(TIME_LIMIT_PROPERTY) == null) {
            System.setProperty(TIME_LIMIT_PROPERTY, DEFAULT_TIME_LIMIT);
        }
        presentSupervisorSecret(directoryURI, credentialFile);

        List<McpTool> tools = toolsForProvider(directoryURI, providerName);
        if (tools.isEmpty()) {
            throw new IllegalStateException("The provider exposes no operation that can be a tool");
        }
        LOGGER.log(Level.INFO, "Generated {0} MCP tools", tools.size());

        serve(tools);
        LOGGER.log(Level.INFO, "The MCP client closed the standard input");
        System.exit(0); // The threads of the MAL would keep the process running
    }

    /**
     * Builds the tools for every service that the provider advertises in the
     * Directory. The provider's entry lists each service it offers, with the
     * service key (area, service and version) and the address it is reached at.
     * For each, a consumer is opened and the service metadata is looked up, so
     * that any service the provider offers becomes tools, with no list of
     * services to keep: a service added to a provider appears on its own.
     *
     * The access control credential, if any, must be presented before this is
     * called, as the first connection is opened here.
     *
     * @param directoryURI the URI of the Supervisor's Directory
     * @param providerName the name of the provider, or null for the first one
     * @return the tools of every service the provider advertises
     * @throws Exception if the provider could not be read
     */
    public static List<McpTool> toolsForProvider(String directoryURI, String providerName)
            throws Exception {
        HelperMisc.loadPropertiesFile();
        // Registers the types of the MAL, COM, MC, SM and Platform areas, so
        // that a service of any of them can be looked up and its values decoded
        NMFConsumer.initHelpers();

        Provider provider = selectProvider(directoryURI, providerName);
        ConnectionConsumer connection = HelperCommon.providerToConnectionConsumer(provider);
        Map<String, SingleConnectionDetails> addresses = connection.getServicesDetails().getServices();

        List<McpTool> tools = new ArrayList<>();
        for (ServiceCapability capability : provider.getServiceCapabilities()) {
            ServiceId key = capability.getServiceId();
            try {
                ServiceInfo service = lookupService(key);
                if (service == null) {
                    LOGGER.log(Level.INFO, "The service with key {0} is not known and is skipped", key);
                    continue;
                }
                SingleConnectionDetails details = addresses.get(service.getName().toString());
                if (details == null) {
                    continue; // The provider advertises no address for the service
                }
                MALConsumer consumer = connection.startService(details, service, null, null);
                List<McpTool> serviceTools = OperationToolMapper.toolsFor(service, consumer);
                tools.addAll(serviceTools);
                LOGGER.log(Level.INFO, "Service {0}: {1} tools",
                        new Object[]{service.getName().getValue(), serviceTools.size()});
            } catch (Exception ex) {
                LOGGER.log(Level.WARNING, "The service with key " + key + " could not be read and is skipped", ex);
            }
        }
        return tools;
    }

    /**
     * Looks up the metadata of the service with the given key (area, service
     * and version), from the areas that {@link NMFConsumer#initHelpers()}
     * registered, or NULL if that service is not known to this build.
     */
    private static ServiceInfo lookupService(ServiceId key) {
        try {
            MALArea area = MALContextFactory.lookupArea(key.getKeyArea(), key.getKeyAreaVersion());
            return (area == null) ? null : area.getServiceByNumber(key.getKeyService());
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    /**
     * Selects the provider to connect to from the Directory: the one with the
     * given name, or the first one when no name is given.
     */
    private static Provider selectProvider(String directoryURI, String providerName) throws Exception {
        ProviderList providers = NMFConsumer.retrieveProvidersFromDirectory(new URI(directoryURI));
        if (providers.isEmpty()) {
            throw new IllegalStateException("No providers found at " + directoryURI);
        }
        if (providerName == null) {
            return providers.get(0);
        }
        for (Provider p : providers) {
            if (p.getProviderName().getValue().equals(providerName)) {
                return p;
            }
        }
        throw new IllegalStateException("Provider '" + providerName + "' not found");
    }

    /**
     * Presents the supervisor secret on the requests that this server sends
     * to the Supervisor, so that its calls are accepted when the Supervisor
     * enforces access control. It must run before the first connection is
     * opened. The credential comes from the file named by {@code --credential-file},
     * or, when none is given, from the file named by the supervisor secret
     * system property, as in the playground. Without either, no credential is
     * presented, which is enough only for a Supervisor that does not enforce
     * access control.
     *
     * @param directoryURI the URI of the Supervisor's Directory
     * @param credentialFile the credential file, or null
     * @throws IOException if the credential file cannot be read
     */
    private static void presentSupervisorSecret(String directoryURI, String credentialFile)
            throws IOException {
        NMFAccessControl.install();
        if (credentialFile != null) {
            NMFAccessControl.INSTANCE.presentSupervisorSecret(
                    NMFAccessControl.readCredential(credentialFile), directoryURI);
        } else {
            NMFAccessControl.presentSupervisorSecret(directoryURI);
        }
    }

    /**
     * Binds the generated tools to the MCP SDK and serves over stdio until the
     * standard input is closed.
     */
    private static void serve(List<McpTool> tools) throws InterruptedException {
        McpJsonMapper jsonMapper = new JacksonMcpJsonMapperSupplier().get();
        CountDownLatch inputClosed = new CountDownLatch(1);
        // The transport does not tell when it reaches the end of its input
        InputStream input = new FilterInputStream(System.in) {
            @Override
            public int read(byte[] buffer, int offset, int length) throws IOException {
                int count = super.read(buffer, offset, length);
                if (count < 0) {
                    inputClosed.countDown();
                }
                return count;
            }
        };
        StdioServerTransportProvider transport = new StdioServerTransportProvider(jsonMapper, input, System.out);

        List<McpServerFeatures.SyncToolSpecification> specs = new ArrayList<>();
        for (McpTool tool : tools) {
            specs.add(toSpecification(jsonMapper, tool));
        }

        String version = NMFProvider.getVersionNMF();
        McpServer.sync(transport)
                .serverInfo("nmf-mcp-adapter", (version != null) ? version : "unknown")
                .instructions(INSTRUCTIONS)
                .tools(specs)
                // The tools check their arguments, and say which one is not valid and why. The check
                // of the SDK would list the errors for each type that an abstract type stands for
                .validateToolInputs(false)
                .build();

        // The stdio transport serves on its own threads; block the main thread.
        inputClosed.await();
    }

    private static McpServerFeatures.SyncToolSpecification toSpecification(
            McpJsonMapper jsonMapper, McpTool tool) {
        String description = (tool.getDescription() != null) ? tool.getDescription() : "";
        McpSchema.Tool schemaTool = new McpSchema.Tool.Builder()
                .name(tool.getName())
                .description(description)
                .inputSchema(jsonMapper, tool.getInputSchema())
                .build();

        return new McpServerFeatures.SyncToolSpecification.Builder()
                .tool(schemaTool)
                .callHandler((exchange, request) -> {
                    Map<String, Object> arguments = (request.arguments() != null) ? request.arguments() : Map.of();
                    return toCallToolResult(tool.getHandler().apply(arguments));
                })
                .build();
    }

    static McpSchema.CallToolResult toCallToolResult(McpTool.Result result) {
        List<McpSchema.Content> contents = new ArrayList<>();
        contents.add(new McpSchema.TextContent(result.text()));
        for (McpTool.Picture picture : result.pictures()) {
            contents.add(new McpSchema.ImageContent(null,
                    Base64.getEncoder().encodeToString(picture.content()), picture.mimeType()));
        }
        return new McpSchema.CallToolResult(contents, result.isError(), null, null);
    }
}
