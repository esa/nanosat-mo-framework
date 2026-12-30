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
package esa.mo.nmf.testbed.e2e.tests;

import esa.mo.nmf.mcp.McpAdapterServer;
import esa.mo.nmf.mcp.McpTool;
import esa.mo.nmf.testbed.e2e.SupervisorHarness;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.ccsds.moims.mo.com.structures.ObjectType;
import org.ccsds.moims.mo.sm.appslauncher.AppsLauncherServiceInfo;
import org.junit.AfterClass;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;

/**
 * Drives the MCP adapter against a live Supervisor: it reads the provider from
 * the Directory, turns every service the provider offers into tools, a tool
 * call returns the provider's answer or its error, and a subscription receives
 * what the provider publishes. No call installs or starts anything, and the
 * object that is stored in the archive is deleted, so that everything stays as
 * the other tests expect it.
 */
public class McpAdapterE2ETest {

    private static final SupervisorHarness harness = new SupervisorHarness();
    private static List<McpTool> tools;

    @BeforeClass
    public static void setUpClass() throws Exception {
        harness.setUp();
        // The harness presents the supervisor secret, so these calls are accepted
        tools = McpAdapterServer.toolsForProvider(harness.getDirectoryURI(), null);
    }

    @AfterClass
    public static void tearDownClass() throws IOException {
        harness.tearDown();
    }

    @Test
    public void everyServiceOfTheProviderBecomesTools() {
        Set<String> names = tools.stream().map(McpTool::getName).collect(Collectors.toSet());

        // The Supervisor provides a COM, an MC and an SM stack; a tool of each
        // confirms that the services are discovered from the Directory, not a list
        Assert.assertTrue("A COM service is exposed", names.stream()
                .anyMatch(n -> n.startsWith("Archive_") || n.startsWith("Directory_")));
        Assert.assertTrue("An MC service is exposed", names.contains("Parameter_listDefinition"));
        Assert.assertTrue("An SM service is exposed", names.contains("AppsLauncher_listApp"));
        Assert.assertTrue("The Heartbeat service is exposed", names.contains("Heartbeat_getTime"));

        Assert.assertTrue("Several services are turned into tools: " + names.size(), names.size() >= 10);
    }

    @Test
    public void aReadOnlyToolReturnsTheProvidersAnswer() {
        McpTool getTime = tool("Heartbeat_getTime");
        McpTool.Result result = getTime.getHandler().apply(new HashMap<>());

        Assert.assertFalse("The call to the provider succeeds: " + result.text(), result.isError());
        Assert.assertTrue(result.text(), result.text().contains("timestamp"));
    }

    @Test
    public void listAppReturnsTheInstalledApps() {
        McpTool listApp = tool("AppsLauncher_listApp");
        HashMap<String, Object> arguments = new HashMap<>();
        arguments.put("appNames", List.of("*"));

        McpTool.Result result = listApp.getHandler().apply(arguments);

        Assert.assertFalse("listApp succeeds: " + result.text(), result.isError());
        Assert.assertTrue(result.text(), result.text().contains("appIds"));
    }

    @Test
    public void anEnumerationSelectsWhatIsReturned() {
        McpTool findPackage = tool("PackageManagement_findPackage");

        McpTool.Result result = findPackage.getHandler().apply(
                Map.of("names", List.of("*"), "types", List.of("NMF")));

        Assert.assertFalse("findPackage succeeds: " + result.text(), result.isError());
        Assert.assertTrue("The NMF of the filesystem is found: " + result.text(),
                result.text().contains("type=NMF"));
        Assert.assertFalse("The packages of the Apps are not returned: " + result.text(),
                result.text().contains("type=APP"));
    }

    @Test
    public void anActionReceivesTheArgumentsWithTheirTypes() {
        long definitionId = idOfGenerateFromDelta();

        // The action takes the file name of a delta. There is no such file, so nothing is generated
        String fileName = "does-not-exist.nmfpack";
        McpTool.Result accepted = executeAction(definitionId, "STRING", fileName);
        Assert.assertFalse("The action is accepted: " + accepted.text(), accepted.isError());

        McpTool.Result executions = tool("Action_listExecutions").getHandler().apply(
                Map.of("definitionIds", List.of(definitionId), "maxCount", 1));
        Assert.assertTrue("The action received the file name: " + executions.text(),
                executions.text().contains("(AttributeValue: value=" + fileName + ")"));

        McpTool.Result refused = executeAction(definitionId, "UINTEGER", 1);
        Assert.assertTrue("The type is not the one of the argument: " + refused.text(), refused.isError());
        Assert.assertTrue(refused.text(), refused.text().contains("Invalid Argument"));
    }

    @Test
    public void anObjectOfTheArchiveCanBeStoredFoundChangedAndDeleted() {
        // The first object of the archive has the domain of the Supervisor
        McpTool.Result first = call("Archive_query", Map.of(
                "objType", Map.of("area", 0, "service", 0, "version", 0, "number", 0),
                "archiveQuery", Map.of("related", 0),
                "queryFilter", Map.of("type", "PaginationFilter", "value", Map.of("limit", 1, "offset", 0))));
        Matcher domain = Pattern.compile("domain: \\[(.+)\\]").matcher(first.text());
        Assert.assertTrue("The archive has an object: " + first.text(), domain.find());

        ObjectType appStopped = AppsLauncherServiceInfo.APPSTOPPED_OBJECT_TYPE;
        Map<String, Object> object = Map.of("domain", List.of(domain.group(1).split(", ")),
                "objType", Map.of("area", appStopped.getArea().getValue(),
                        "service", appStopped.getService().getValue(),
                        "version", appStopped.getVersion().getValue(),
                        "number", appStopped.getNumber().getValue()));

        // With the id 0, the archive gives the object its id. No process has an exit code above 255
        long id = idIn(call("Archive_store", with(object, Map.of("returnIds", true,
                "objDetails", List.of(archiveDetailsOf(0)), "objBodies", List.of(appStoppedWith(1001))))));
        try {
            McpTool.Result updated = call("Archive_update", with(object, Map.of(
                    "objDetails", List.of(archiveDetailsOf(id)), "objBodies", List.of(appStoppedWith(1002)))));
            Assert.assertFalse(updated.text(), updated.isError());

            Map<String, Object> query = Map.of("objType", object.get("objType"), "archiveQuery", Map.of("related", 0));
            Assert.assertEquals("The object was changed", "count: 0\n",
                    call("Archive_count", with(query, Map.of("queryFilter", exitCodeEqualTo(1001)))).text());
            McpTool.Result found = call("Archive_query",
                    with(query, Map.of("returnBody", true, "queryFilter", exitCodeEqualTo(1002))));
            Assert.assertTrue(found.text(), found.text().contains("stopReason=CRASHED, exitCode=1002"));
        } finally {
            McpTool.Result deleted = call("Archive_delete", with(object, Map.of("ids", List.of(id))));
            Assert.assertEquals("deletedIds: [" + id + "]\n", deleted.text());
        }
    }

    @Test
    public void theServiceXMLOfAnAreaIsReturnedAsText() {
        McpTool.Result result = call("Directory_getAreaXML", Map.of("filename", "area051-COM.xml"));

        Assert.assertFalse(result.isError());
        Assert.assertTrue("The data types can be read", result.text().contains("name=\"PaginationFilter\""));
    }

    @Test
    public void theErrorOfTheProviderIsReturned() {
        McpTool install = tool("PackageManagement_install");

        McpTool.Result result = install.getHandler().apply(
                Map.of("packages", List.of(Map.of("name", "does-not-exist.nmfpack"))));

        Assert.assertTrue("There is no such package: " + result.text(), result.isError());
        Assert.assertTrue(result.text(), result.text().contains("errorName=\"Unknown\""));
    }

    @Test
    public void aSubscriptionReceivesTheUpdatesThatTheProviderPublishes() {
        McpTool subscribe = tool("Heartbeat_beat_subscribe");
        McpTool read = tool("Heartbeat_beat_read");
        McpTool unsubscribe = tool("Heartbeat_beat_unsubscribe");
        HashMap<String, Object> id = new HashMap<>();
        id.put("subscriptionId", "e2eBeat");

        McpTool.Result subscribed = subscribe.getHandler().apply(id);
        Assert.assertFalse("The subscription is accepted: " + subscribed.text(), subscribed.isError());
        try {
            // The Supervisor publishes a beat every 10 seconds
            HashMap<String, Object> wait = new HashMap<>(id);
            wait.put("waitSeconds", 25);
            McpTool.Result beats = read.getHandler().apply(wait);

            Assert.assertFalse(beats.text(), beats.isError());
            Assert.assertTrue("A beat is received: " + beats.text(), beats.text().contains("- update"));
        } finally {
            McpTool.Result ended = unsubscribe.getHandler().apply(id);
            Assert.assertFalse("The subscription ends: " + ended.text(), ended.isError());
        }
    }

    @Test
    public void aSubscriptionIsFilteredOnAKeyWithAnEnumeration() {
        Map<String, Object> id = Map.of("subscriptionId", "e2eEnds");
        McpTool.Result subscribed = call("Action_monitorExecution_subscribe",
                with(id, Map.of("filters", Map.of("stageType", List.of("END")))));
        Assert.assertFalse(subscribed.text(), subscribed.isError());
        try {
            executeAction(idOfGenerateFromDelta(), "STRING", "does-not-exist.nmfpack");
            String updates = call("Action_monitorExecution_read", with(id, Map.of("waitSeconds", 10))).text();

            Assert.assertTrue("The end of the action is received: " + updates, updates.contains("stageType=END"));
            Assert.assertFalse("Its start is not: " + updates, updates.contains("stageType=START"));
        } finally {
            call("Action_monitorExecution_unsubscribe", id);
        }
    }

    @Test(timeout = 60_000)
    public void theAdapterServesUntilItsInputIsClosed() throws Exception {
        String java = ProcessHandle.current().info().command().orElse("java");
        File credential = new File(harness.getNmfDir(), "bootloader/supervisor-secret.credential");
        Process adapter = new ProcessBuilder(java, "-cp", System.getProperty("java.class.path"),
                McpAdapterServer.class.getName(), harness.getDirectoryURI(),
                "--credential-file", credential.getAbsolutePath())
                .redirectError(ProcessBuilder.Redirect.DISCARD).start();
        try (BufferedReader answers = adapter.inputReader(); BufferedWriter requests = adapter.outputWriter()) {
            requests.write("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{"
                    + "\"protocolVersion\":\"2025-06-18\",\"capabilities\":{},"
                    + "\"clientInfo\":{\"name\":\"e2e\",\"version\":\"1\"}}}\n");
            requests.flush();
            String answer = answers.readLine();
            Assert.assertTrue("The adapter serves: " + answer, answer != null && answer.contains("nmf-mcp-adapter"));

            requests.close();
            Assert.assertTrue("The adapter ends with its client", adapter.waitFor(10, TimeUnit.SECONDS));
            Assert.assertEquals(0, adapter.exitValue());
        } finally {
            adapter.destroyForcibly();
        }
    }

    private static long idOfGenerateFromDelta() {
        return idIn(call("Action_listDefinition", Map.of("actionNames", List.of("package.generate-from-delta"))));
    }

    /** Returns the only id in the list of ids that a call returned. */
    private static long idIn(McpTool.Result result) {
        Matcher ids = Pattern.compile("\\[(\\d+)\\]").matcher(result.text());
        Assert.assertTrue("One id is returned: " + result.text(), !result.isError() && ids.find());
        return Long.parseLong(ids.group(1));
    }

    private static Map<String, Object> archiveDetailsOf(long id) {
        return Map.of("id", id, "timestamp", "2026-12-31T12:00:00Z", "provider", "testbed-e2e");
    }

    private static Map<String, Object> appStoppedWith(int exitCode) {
        return Map.of("type", "AppStopped", "value", Map.of("stopReason", "CRASHED", "exitCode", exitCode));
    }

    private static Map<String, Object> exitCodeEqualTo(int value) {
        return Map.of("type", "CompositeFilterSet", "value", Map.of("filters", List.of(Map.of(
                "fieldName", "exitCode", "type", "EQUAL",
                "fieldValue", Map.of("type", "INTEGER", "value", value)))));
    }

    /** Returns the arguments together with more arguments. */
    private static Map<String, Object> with(Map<String, Object> arguments, Map<String, Object> more) {
        Map<String, Object> all = new HashMap<>(arguments);
        all.putAll(more);
        return all;
    }

    private static McpTool.Result call(String tool, Map<String, Object> arguments) {
        return tool(tool).getHandler().apply(arguments);
    }

    private static McpTool.Result executeAction(long definitionId, String type, Object value) {
        return tool("Action_executeAction").getHandler().apply(Map.of("executionRequest", Map.of(
                "definitionId", definitionId,
                "argumentValues", List.of(Map.of("value", Map.of("type", type, "value", value))))));
    }

    private static McpTool tool(String name) {
        return tools.stream().filter(t -> t.getName().equals(name)).findFirst()
                .orElseThrow(() -> new AssertionError("No tool named " + name + " was generated"));
    }
}
