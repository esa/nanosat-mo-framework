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

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import esa.mo.nmf.NMFConsumer;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.ccsds.moims.mo.mal.MALException;
import org.ccsds.moims.mo.mal.MALPubSubOperation;
import org.ccsds.moims.mo.mal.ServiceInfo;
import org.ccsds.moims.mo.mal.consumer.MALConsumer;
import org.ccsds.moims.mo.mal.consumer.MALInteractionListener;
import org.ccsds.moims.mo.mal.structures.Attribute;
import org.ccsds.moims.mo.mal.structures.Blob;
import org.ccsds.moims.mo.mal.structures.Identifier;
import org.ccsds.moims.mo.mal.structures.IdentifierList;
import org.ccsds.moims.mo.mal.structures.NullableAttribute;
import org.ccsds.moims.mo.mal.structures.NullableAttributeList;
import org.ccsds.moims.mo.mal.structures.Subscription;
import org.ccsds.moims.mo.mal.structures.SubscriptionFilter;
import org.ccsds.moims.mo.mal.structures.SubscriptionFilterList;
import org.ccsds.moims.mo.mal.structures.UShort;
import org.ccsds.moims.mo.mal.structures.Union;
import org.ccsds.moims.mo.mal.structures.UpdateHeader;
import org.ccsds.moims.mo.mal.transport.MALNotifyBody;
import org.ccsds.moims.mo.mc.action.ActionServiceInfo;
import org.ccsds.moims.mo.platform.camera.CameraServiceInfo;
import org.ccsds.moims.mo.platform.structures.CameraSettings;
import org.ccsds.moims.mo.platform.structures.Picture;
import org.ccsds.moims.mo.sm.appslauncher.AppsLauncherServiceInfo;
import org.junit.Assert;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

/**
 * The {@link PubSubTools} subscribe to a PUB-SUB operation, keep its updates
 * until they are read, and deregister. The provider is a fake MAL consumer
 * that records the subscriptions and delivers updates to their listeners.
 */
public class PubSubToolsTest {

    private final Map<String, MALInteractionListener> listeners = new HashMap<>();
    private final List<Subscription> registered = new ArrayList<>();
    private final List<String> deregistered = new ArrayList<>();
    private Map<String, McpTool> tools;

    @BeforeClass
    public static void registerTheAreas() {
        NMFConsumer.initHelpers();
    }

    @Before
    public void setUp() {
        useToolsOf(new AppsLauncherServiceInfo(), AppsLauncherServiceInfo.MONITOREXECUTION_OP);
    }

    @Test
    public void anUpdateIsKeptUntilItIsRead() throws Exception {
        call("subscribe", Map.of());
        Assert.assertEquals("The subscription is named after the operation by default",
                "monitorExecution", registered.get(0).getSubscriptionId().getValue());

        deliver("monitorExecution", "camera", 7L, "picture taken");
        McpTool.Result read = call("read", Map.of());

        Assert.assertFalse(read.text(), read.isError());
        Assert.assertTrue(read.text(), read.text().contains("appName=camera, appId=7"));
        Assert.assertTrue(read.text(), read.text().contains("outputStream: picture taken"));

        McpTool.Result again = call("read", Map.of());
        Assert.assertTrue("An update is returned once", again.text().contains("No new updates."));
    }

    @Test
    public void aReadReturnsAtMostTheGivenCountAndKeepsTheRest() throws Exception {
        call("subscribe", Map.of());
        for (int i = 0; i < 3; i++) {
            deliver("monitorExecution", "camera", 7L, "line " + i);
        }

        McpTool.Result read = call("read", Map.of("maxCount", 2));

        Assert.assertTrue(read.text(), read.text().contains("line 0") && read.text().contains("line 1"));
        Assert.assertFalse(read.text(), read.text().contains("line 2"));
        Assert.assertTrue(read.text(), read.text().contains("1 more updates are waiting."));
        Assert.assertTrue(call("read", Map.of()).text().contains("line 2"));
    }

    @Test
    public void theOldestUpdatesAreDroppedWhenTooManyAreNotRead() throws Exception {
        call("subscribe", Map.of());
        for (int i = 0; i < PubSubTools.MAX_KEPT_UPDATES + 5; i++) {
            deliver("monitorExecution", "camera", 7L, "line " + i);
        }

        McpTool.Result read = call("read", Map.of("maxCount", 1));

        Assert.assertTrue(read.text(), read.text().contains("5 older updates were dropped"));
        Assert.assertTrue("The oldest kept is the sixth", read.text().contains("outputStream: line 5\n"));
    }

    @Test
    public void thePicturesOfTheUpdatesAreReturnedUpToTheMostMegabytes() throws Exception {
        useToolsOf(new CameraServiceInfo(), CameraServiceInfo.PICTURESSTREAM_OP);
        call("subscribe", Map.of());
        byte[] png = new byte[(PubSubTools.MAX_KEPT_MEGABYTES << 20) / 2 - 1000];
        System.arraycopy(new byte[]{(byte) 0x89, 'P', 'N', 'G'}, 0, png, 0, 4);
        for (long id = 1; id <= 3; id++) {
            deliver("picturesStream", List.of(new Identifier("cam"), new Union(id), new Union(640L), new Union(480L)),
                    new Picture(new CameraSettings(), new Blob(png)));
        }

        McpTool.Result read = call("read", Map.of());

        Assert.assertTrue(read.text(), read.text().startsWith("1 older updates were dropped"));
        Assert.assertTrue(read.text(), read.text().contains("(tag=cam, id=2, width=640, height=480)"));
        Assert.assertEquals("One picture per update", 2, read.pictures().size());
        Assert.assertSame(png, read.pictures().get(0).content());
    }

    @Test
    public void theFiltersHaveTheTypesOfTheKeys() {
        JsonObject filters = JsonParser.parseString(tools.get("subscribe").getInputSchema()).getAsJsonObject()
                .getAsJsonObject("properties").getAsJsonObject("filters").getAsJsonObject("properties");
        Assert.assertEquals("[appName, appId]", filters.keySet().toString());
        Assert.assertEquals("string", filters.getAsJsonObject("appName")
                .getAsJsonObject("items").get("type").getAsString());
        Assert.assertEquals("integer", filters.getAsJsonObject("appId")
                .getAsJsonObject("items").get("type").getAsString());

        call("subscribe", Map.of("filters", Map.of("appName", List.of("camera", "gps"), "appId", List.of(7))));

        SubscriptionFilterList sent = registered.get(0).getFilters();
        Assert.assertEquals(2, sent.size());
        assertFilter("appName", List.of(new Identifier("camera"), new Identifier("gps")), sent.get(0));
        assertFilter("appId", List.of(new Union(7L)), sent.get(1));
    }

    @Test
    public void aKeyWithAnEnumerationIsFilteredByNameAndReadByName() throws Exception {
        useToolsOf(new ActionServiceInfo(), ActionServiceInfo.MONITOREXECUTION_OP);

        call("subscribe", Map.of("filters", Map.of("stageType", List.of("END"))));
        SubscriptionFilterList sent = registered.get(0).getFilters();
        Assert.assertEquals(1, sent.size());
        assertFilter("stageType", List.of(new UShort(3)), sent.get(0));

        deliver("monitorExecution", List.of(new Union(5L), new Union(6L), new UShort(3)),
                new Union(true), null, null);
        String read = call("read", Map.of()).text();
        Assert.assertTrue(read, read.contains("(definitionId=5, executionId=6, stageType=END)"));
    }

    @Test
    public void anArgumentThatIsNotValidIsRefused() {
        assertRefused("'filter' is not known", "subscribe", Map.of("filter", Map.of("appId", List.of(7))));
        assertRefused("'filters' must be an object", "subscribe", Map.of("filters", "camera"));
        assertRefused("'name' is not known. The fields are: appName, appId",
                "subscribe", Map.of("filters", Map.of("name", List.of("camera"))));
        assertRefused("'appId[0]' must be a number",
                "subscribe", Map.of("filters", Map.of("appId", List.of("seven"))));
        Assert.assertTrue("No subscription without the filter was made", registered.isEmpty());

        assertRefused("'maxCount' must be a number", "read", Map.of("maxCount", "many"));
        assertRefused("'wait' is not known", "read", Map.of("wait", 5));
        assertRefused("'id' is not known", "unsubscribe", Map.of("id", "cam"));
    }

    @Test
    public void unsubscribingDeregistersAndForgetsTheSubscription() {
        call("subscribe", Map.of("subscriptionId", "cam"));

        McpTool.Result result = call("unsubscribe", Map.of("subscriptionId", "cam"));

        Assert.assertFalse(result.text(), result.isError());
        Assert.assertEquals(List.of("cam"), deregistered);
        Assert.assertTrue("A read of an ended subscription is an error",
                call("read", Map.of("subscriptionId", "cam")).isError());
    }

    @Test
    public void readingASubscriptionThatDoesNotExistIsAnError() {
        McpTool.Result result = call("read", Map.of("subscriptionId", "nothing"));
        Assert.assertTrue(result.isError());
        Assert.assertTrue(result.text(), result.text().contains("There is no subscription 'nothing'"));
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------
    /** Builds the tools of a PUB-SUB operation, by the last part of their names. */
    private void useToolsOf(ServiceInfo service, MALPubSubOperation op) {
        String prefix = service.getName().getValue() + "_" + op.getName().getValue() + "_";
        tools = new HashMap<>();
        for (McpTool tool : PubSubTools.toolsFor(service, fakeConsumer(), op)) {
            Assert.assertTrue(tool.getName(), tool.getName().startsWith(prefix));
            tools.put(tool.getName().substring(prefix.length()), tool);
        }
    }

    private McpTool.Result call(String tool, Map<String, Object> args) {
        return tools.get(tool).getHandler().apply(args);
    }

    private void assertRefused(String reason, String tool, Map<String, Object> args) {
        McpTool.Result result = call(tool, args);
        Assert.assertTrue(result.isError());
        Assert.assertTrue(result.text(), result.text().startsWith(reason));
    }

    private static void assertFilter(String key, List<Attribute> values, SubscriptionFilter filter) {
        Assert.assertEquals(key, filter.getName().getValue());
        Assert.assertEquals(values, new ArrayList<>(filter.getValues()));
    }

    /** Delivers an update of the monitorExecution operation of the AppsLauncher service. */
    private void deliver(String subscriptionId, String appName, Long appId, String output) throws MALException {
        deliver(subscriptionId, List.of(new Identifier(appName), new Union(appId)), new Union(output));
    }

    /** Delivers an update, with the values of its keys and of its fields, to the listener of a subscription. */
    private void deliver(String subscriptionId, List<Attribute> keyValues, Object... fields) throws MALException {
        NullableAttributeList keys = new NullableAttributeList();
        for (Attribute value : keyValues) {
            keys.add(new NullableAttribute(value));
        }
        List<Object> elements = new ArrayList<>();
        elements.add(new Identifier(subscriptionId));
        elements.add(new UpdateHeader(new Identifier("supervisor"), new IdentifierList(), keys));
        elements.addAll(Arrays.asList(fields));

        MALNotifyBody body = (MALNotifyBody) Proxy.newProxyInstance(
                MALNotifyBody.class.getClassLoader(),
                new Class<?>[]{MALNotifyBody.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getElementCount" -> elements.size();
                    case "getBodyElement" -> elements.get((Integer) args[0]);
                    case "getSubscriptionId" -> elements.get(0);
                    default -> null;
                });
        listeners.get(subscriptionId).notifyReceived(null, body, null, null);
    }

    /**
     * A MAL consumer that records the registrations and deregistrations, and
     * does nothing for the other calls.
     */
    private MALConsumer fakeConsumer() {
        return (MALConsumer) Proxy.newProxyInstance(
                MALConsumer.class.getClassLoader(),
                new Class<?>[]{MALConsumer.class},
                (proxy, method, args) -> {
                    if ("register".equals(method.getName())) {
                        Subscription subscription = (Subscription) args[1];
                        registered.add(subscription);
                        listeners.put(subscription.getSubscriptionId().getValue(),
                                (MALInteractionListener) args[2]);
                        return null;
                    }
                    if ("deregister".equals(method.getName())) {
                        for (Identifier id : (IdentifierList) args[1]) {
                            deregistered.add(id.getValue());
                        }
                        return null;
                    }
                    Class<?> returnType = method.getReturnType();
                    if (returnType == boolean.class) {
                        return false;
                    }
                    return returnType.isPrimitive() ? 0 : null;
                });
    }
}
