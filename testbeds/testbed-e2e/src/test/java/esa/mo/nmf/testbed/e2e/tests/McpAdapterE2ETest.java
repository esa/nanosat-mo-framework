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
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.AfterClass;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;

/**
 * Drives the MCP adapter against a live Supervisor: it reads the provider from
 * the Directory, turns every service the provider offers into tools, a tool
 * call returns the provider's answer or its error, and a subscription receives
 * what the provider publishes. No call installs or starts anything, so that the
 * shared filesystem stays as the other tests expect it.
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
        McpTool.Result found = tool("Action_listDefinition").getHandler().apply(
                Map.of("actionNames", List.of("package.generate-from-delta")));
        Matcher ids = Pattern.compile("\\[(\\d+)\\]").matcher(found.text());
        Assert.assertTrue("The action is found: " + found.text(), ids.find());
        int definitionId = Integer.parseInt(ids.group(1));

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

    private static McpTool.Result executeAction(int definitionId, String type, Object value) {
        return tool("Action_executeAction").getHandler().apply(Map.of("executionRequest", Map.of(
                "definitionId", definitionId,
                "argumentValues", List.of(Map.of("value", Map.of("type", type, "value", value))))));
    }

    private static McpTool tool(String name) {
        return tools.stream().filter(t -> t.getName().equals(name)).findFirst()
                .orElseThrow(() -> new AssertionError("No tool named " + name + " was generated"));
    }
}
