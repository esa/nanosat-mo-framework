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

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.ccsds.moims.mo.mal.MALException;
import org.ccsds.moims.mo.mal.consumer.MALConsumer;
import org.ccsds.moims.mo.mal.consumer.MALInteractionListener;
import org.ccsds.moims.mo.mal.structures.Identifier;
import org.ccsds.moims.mo.mal.structures.IdentifierList;
import org.ccsds.moims.mo.mal.structures.NullableAttribute;
import org.ccsds.moims.mo.mal.structures.NullableAttributeList;
import org.ccsds.moims.mo.mal.structures.Subscription;
import org.ccsds.moims.mo.mal.structures.SubscriptionFilter;
import org.ccsds.moims.mo.mal.structures.SubscriptionFilterList;
import org.ccsds.moims.mo.mal.structures.Union;
import org.ccsds.moims.mo.mal.structures.UpdateHeader;
import org.ccsds.moims.mo.mal.transport.MALNotifyBody;
import org.ccsds.moims.mo.sm.appslauncher.AppsLauncherServiceInfo;
import org.junit.Assert;
import org.junit.Before;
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

    @Before
    public void setUp() {
        tools = new HashMap<>();
        for (McpTool tool : PubSubTools.toolsFor(new AppsLauncherServiceInfo(), fakeConsumer(),
                AppsLauncherServiceInfo.MONITOREXECUTION_OP)) {
            tools.put(tool.getName(), tool);
        }
    }

    @Test
    public void theKeyNamesAreReadFromTheServiceMetadata() {
        Assert.assertEquals(List.of("appName", "appId"), PubSubTools.keyNamesOf(
                new AppsLauncherServiceInfo(), AppsLauncherServiceInfo.MONITOREXECUTION_OP));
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
    public void filtersSendNumbersAsLongsAndOtherValuesAsIdentifiers() {
        Map<String, Object> filters = new HashMap<>();
        filters.put("appName", List.of("camera"));
        filters.put("appId", List.of(7));

        call("subscribe", Map.of("subscriptionId", "cam", "filters", filters));

        SubscriptionFilterList sent = registered.get(0).getFilters();
        Assert.assertEquals(2, sent.size());
        for (SubscriptionFilter filter : sent) {
            Object value = filter.getValues().get(0);
            if ("appName".equals(filter.getName().getValue())) {
                Assert.assertEquals(new Identifier("camera"), value);
            } else {
                Assert.assertEquals(new Union(7L), value);
            }
        }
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
    private McpTool.Result call(String suffix, Map<String, Object> args) {
        return tools.get("AppsLauncher_monitorExecution_" + suffix).getHandler().apply(args);
    }

    /** Delivers an update of monitorExecution to the listener of a subscription. */
    private void deliver(String subscriptionId, String appName, Long appId, String output) throws MALException {
        NullableAttributeList keys = new NullableAttributeList();
        keys.add(new NullableAttribute(new Identifier(appName)));
        keys.add(new NullableAttribute(new Union(appId)));
        UpdateHeader header = new UpdateHeader(new Identifier("supervisor"), new IdentifierList(), keys);
        Object[] elements = {new Identifier(subscriptionId), header, new Union(output)};

        MALNotifyBody body = (MALNotifyBody) Proxy.newProxyInstance(
                MALNotifyBody.class.getClassLoader(),
                new Class<?>[]{MALNotifyBody.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getElementCount" -> elements.length;
                    case "getBodyElement" -> elements[(Integer) args[0]];
                    case "getSubscriptionId" -> elements[0];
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
