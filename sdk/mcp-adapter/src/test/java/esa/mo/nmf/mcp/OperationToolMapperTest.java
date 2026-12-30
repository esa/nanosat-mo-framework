/* ----------------------------------------------------------------------------
 * Copyright (C) 2026      European Space Agency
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
package esa.mo.nmf.mcp;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import esa.mo.nmf.NMFConsumer;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.ccsds.moims.mo.com.archivesync.ArchiveSyncServiceInfo;
import org.ccsds.moims.mo.mal.DeliveryTimedoutException;
import org.ccsds.moims.mo.mal.MALException;
import org.ccsds.moims.mo.mal.MALInteractionException;
import org.ccsds.moims.mo.mal.ServiceInfo;
import org.ccsds.moims.mo.mal.consumer.MALConsumer;
import org.ccsds.moims.mo.mal.consumer.MALInteractionListener;
import org.ccsds.moims.mo.mal.structures.Blob;
import org.ccsds.moims.mo.mal.structures.BooleanList;
import org.ccsds.moims.mo.mal.structures.UInteger;
import org.ccsds.moims.mo.mal.structures.UIntegerList;
import org.ccsds.moims.mo.mal.structures.Union;
import org.ccsds.moims.mo.mal.transport.MALMessageBody;
import org.ccsds.moims.mo.sm.PackageNotInstalledException;
import org.ccsds.moims.mo.sm.appslauncher.AppsLauncherServiceInfo;
import org.ccsds.moims.mo.sm.heartbeat.HeartbeatServiceInfo;
import org.ccsds.moims.mo.sm.packagemanagement.PackageManagementServiceInfo;
import org.ccsds.moims.mo.mc.action.ActionServiceInfo;
import org.ccsds.moims.mo.mc.parameter.ParameterServiceInfo;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;

/**
 * The {@link OperationToolMapper} turns the operations of a service into MCP
 * tools, named by the service and the operation, for the interaction patterns
 * that map to a single call, and reports a failed call as an error.
 */
public class OperationToolMapperTest {

    @BeforeClass
    public static void registerTheAreas() {
        NMFConsumer.initHelpers();
    }

    @Test
    public void everyRequestSubmitSendInvokeOrProgressOperationBecomesATool() {
        Set<String> names = toolNames(new AppsLauncherServiceInfo());

        // runApp and killApp are SUBMIT, listApp is REQUEST, stopApp is PROGRESS
        Assert.assertTrue(names.contains("AppsLauncher_runApp"));
        Assert.assertTrue(names.contains("AppsLauncher_killApp"));
        Assert.assertTrue(names.contains("AppsLauncher_listApp"));
        Assert.assertTrue("A PROGRESS operation is mapped", names.contains("AppsLauncher_stopApp"));

        // install, uninstall and update are INVOKE
        Set<String> pm = toolNames(new PackageManagementServiceInfo());
        Assert.assertTrue("An INVOKE operation is mapped", pm.contains("PackageManagement_install"));
        Assert.assertTrue(pm.contains("PackageManagement_uninstall"));
        Assert.assertTrue(pm.contains("PackageManagement_update"));
    }

    @Test
    public void aPubSubOperationBecomesSubscribeReadAndUnsubscribeTools() {
        // monitorExecution and monitorEvents are PUB-SUB
        Set<String> names = toolNames(new AppsLauncherServiceInfo());
        for (String op : List.of("AppsLauncher_monitorExecution", "AppsLauncher_monitorEvents")) {
            Assert.assertFalse("No tool carries the bare name " + op, names.contains(op));
            Assert.assertTrue(names.contains(op + "_subscribe"));
            Assert.assertTrue(names.contains(op + "_read"));
            Assert.assertTrue(names.contains(op + "_unsubscribe"));
        }
    }

    @Test
    public void toolNamesArePrefixedByTheServiceSoTheyDoNotClash() {
        Set<String> parameter = toolNames(new ParameterServiceInfo());
        Set<String> action = toolNames(new ActionServiceInfo());

        Assert.assertTrue("Both services have a listDefinition operation",
                parameter.contains("Parameter_listDefinition") && action.contains("Action_listDefinition"));
        for (String name : parameter) {
            Assert.assertTrue(name + " must be prefixed by its service", name.startsWith("Parameter_"));
        }
        Assert.assertTrue("The tools of two services never share a name",
                parameter.stream().noneMatch(action::contains));
    }

    @Test
    public void theSchemaRequiresTheNonNullableFields() {
        JsonObject schema = schemaOf(new AppsLauncherServiceInfo(), "AppsLauncher_listApp");
        JsonArray required = schema.getAsJsonArray("required");
        Assert.assertNotNull("listApp has a required field", required);
        Assert.assertTrue("appNames is required", contains(required, "appNames"));
    }

    @Test
    public void aRefusedCallNamesTheErrorOfTheProvider() {
        UIntegerList indexes = new UIntegerList();
        indexes.add(new UInteger(0));
        MALConsumer consumer = consumerFailingOnRequest(
                new MALInteractionException(new PackageNotInstalledException(indexes)));
        McpTool check = tool(new PackageManagementServiceInfo(), consumer, "PackageManagement_checkPackageIntegrity");

        McpTool.Result result = check.getHandler().apply(Map.of("names", List.of("a.nmfpack")));

        Assert.assertTrue("A refused call is an error", result.isError());
        Assert.assertTrue(result.text(), result.text().contains("errorName=\"Package Not Installed\""));
        Assert.assertTrue("The extra information is there too", result.text().contains("[0]"));
    }

    @Test
    public void anArgumentThatIsNotValidIsReportedAsAnError() {
        McpTool find = tool(new PackageManagementServiceInfo(), null, "PackageManagement_findPackage");

        McpTool.Result result = find.getHandler().apply(Map.of("names", "*"));

        Assert.assertTrue("The call is not sent", result.isError());
        Assert.assertTrue(result.text(), result.text().contains("'names' must be an array"));
    }

    @Test
    public void aCallThatFailsIsReportedAsAnError() {
        MALConsumer consumer = consumerFailingOnRequest(new MALException("the provider is not reachable"));
        McpTool getTime = tool(new HeartbeatServiceInfo(), consumer, "Heartbeat_getTime");

        McpTool.Result result = getTime.getHandler().apply(new HashMap<>());

        Assert.assertTrue("A failed call is an error", result.isError());
        Assert.assertTrue(result.text(), result.text().contains("Error invoking 'getTime'"));
    }

    @Test
    public void anInvokeReturnsTheFieldsOfTheAcknowledgementAndOfTheResponse() {
        BooleanList integrity = new BooleanList();
        integrity.add(true);
        MALConsumer consumer = consumerAnswering(listener -> {
            listener.invokeAckReceived(null, new Body(integrity), null);
            listener.invokeResponseReceived(null, new Body(), null);
        });
        McpTool install = tool(new PackageManagementServiceInfo(), consumer, "PackageManagement_install");

        McpTool.Result result = install.getHandler().apply(
                Map.of("packages", List.of(Map.of("name", "a.nmfpack"))));

        Assert.assertFalse(result.text(), result.isError());
        Assert.assertEquals("integrity: [true]\n", result.text());
    }

    @Test
    public void aProgressReturnsTheFieldsOfEveryMessageInTheirOrder() {
        MALConsumer consumer = consumerAnswering(listener -> {
            listener.progressAckReceived(null, new Body(new Union(7L)), null);
            listener.progressUpdateReceived(null, new Body(new Blob(new byte[]{1}), new UInteger(0)), null);
            listener.progressUpdateReceived(null, new Body(new Blob(new byte[]{2}), new UInteger(1)), null);
            listener.progressResponseReceived(null, new Body(new UInteger(2)), null);
        });
        McpTool retrieve = tool(new ArchiveSyncServiceInfo(), consumer, "ArchiveSync_retrieveRange");

        McpTool.Result result = retrieve.getHandler().apply(new HashMap<>());

        Assert.assertFalse(result.text(), result.isError());
        Assert.assertEquals("The ticket is needed to ask for a chunk again", List.of(
                "interactionTicket: 7", "chunk: " + new Blob(new byte[]{1}), "index: 0",
                "chunk: " + new Blob(new byte[]{2}), "index: 1", "numberOfChunks: 2"),
                result.text().lines().toList());
    }

    @Test
    public void anAnswerWithoutFieldsSaysThatTheOperationCompleted() {
        MALConsumer consumer = consumerAnswering(listener -> {
            listener.invokeAckReceived(null, new Body(), null);
            listener.invokeResponseReceived(null, new Body(), null);
        });
        McpTool uninstall = tool(new PackageManagementServiceInfo(), consumer, "PackageManagement_uninstall");

        McpTool.Result result = uninstall.getHandler().apply(
                Map.of("names", List.of("a.nmfpack"), "keepConfigurations", List.of(false)));

        Assert.assertFalse(result.text(), result.isError());
        Assert.assertEquals("Operation 'uninstall' completed successfully.", result.text());
    }

    @Test
    public void aCallThatReachesTheTimeLimitOfTheMALIsAnError() {
        MALConsumer consumer = consumerAnswering(listener -> {
            listener.progressAckReceived(null, new Body(), null);
            // The MAL does this when the time limit is reached, with no header
            listener.progressResponseErrorReceived(null, new DeliveryTimedoutException("too long"), null);
        });
        McpTool stop = tool(new AppsLauncherServiceInfo(), consumer, "AppsLauncher_stopApp");

        McpTool.Result result = stop.getHandler().apply(Map.of("appIds", List.of(1)));

        Assert.assertTrue("The call does not wait any longer", result.isError());
        Assert.assertTrue(result.text(), result.text().contains("too long"));
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------
    /** The body of a message, with the values of its fields. */
    private record Body(Object... elements) implements MALMessageBody {

        @Override
        public int getElementCount() {
            return elements.length;
        }

        @Override
        public Object getBodyElement(int index, Object element) {
            return elements[index];
        }
    }

    /** The messages that a provider sends when an INVOKE or PROGRESS operation is called. */
    private interface Messages {

        void giveTo(MALInteractionListener listener) throws MALException;
    }

    /** A MAL consumer whose INVOKE and PROGRESS calls get the given messages. */
    private static MALConsumer consumerAnswering(Messages messages) {
        return (MALConsumer) Proxy.newProxyInstance(
                MALConsumer.class.getClassLoader(),
                new Class<?>[]{MALConsumer.class},
                (proxy, method, args) -> {
                    Assert.assertTrue(method.getName(), method.getName().matches("asyncInvoke|asyncProgress"));
                    messages.giveTo((MALInteractionListener) args[1]);
                    return null;
                });
    }

    private static List<McpTool> tools(ServiceInfo service, MALConsumer consumer) {
        return OperationToolMapper.toolsFor(service, consumer);
    }

    private static Set<String> toolNames(ServiceInfo service) {
        // The consumer is not used to generate the tools, so none is needed
        return tools(service, null).stream().map(McpTool::getName).collect(Collectors.toSet());
    }

    private static McpTool tool(ServiceInfo service, MALConsumer consumer, String name) {
        return tools(service, consumer).stream()
                .filter(t -> t.getName().equals(name)).findFirst()
                .orElseThrow(() -> new AssertionError("No tool named " + name));
    }

    private static JsonObject schemaOf(ServiceInfo service, String toolName) {
        return JsonParser.parseString(tool(service, null, toolName).getInputSchema()).getAsJsonObject();
    }

    private static boolean contains(JsonArray array, String value) {
        for (int i = 0; i < array.size(); i++) {
            if (value.equals(array.get(i).getAsString())) {
                return true;
            }
        }
        return false;
    }

    /**
     * A MAL consumer whose {@code request} fails with the given exception, and
     * that does nothing for the other calls. It is enough to drive the error
     * path of a tool call.
     */
    private static MALConsumer consumerFailingOnRequest(Exception failure) {
        return (MALConsumer) Proxy.newProxyInstance(
                MALConsumer.class.getClassLoader(),
                new Class<?>[]{MALConsumer.class},
                (proxy, method, args) -> {
                    if ("request".equals(method.getName())) {
                        throw failure;
                    }
                    Class<?> returnType = method.getReturnType();
                    if (returnType == boolean.class) {
                        return false;
                    }
                    return returnType.isPrimitive() ? 0 : null;
                });
    }
}
