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

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.ccsds.moims.mo.mal.MALException;
import org.ccsds.moims.mo.mal.MALInteractionException;
import org.ccsds.moims.mo.mal.MALPubSubOperation;
import org.ccsds.moims.mo.mal.OperationField;
import org.ccsds.moims.mo.mal.ServiceInfo;
import org.ccsds.moims.mo.mal.consumer.MALConsumer;
import org.ccsds.moims.mo.mal.consumer.MALInteractionAdapter;
import org.ccsds.moims.mo.mal.structures.Attribute;
import org.ccsds.moims.mo.mal.structures.AttributeList;
import org.ccsds.moims.mo.mal.structures.Identifier;
import org.ccsds.moims.mo.mal.structures.IdentifierList;
import org.ccsds.moims.mo.mal.structures.NullableAttribute;
import org.ccsds.moims.mo.mal.structures.NullableAttributeList;
import org.ccsds.moims.mo.mal.structures.Subscription;
import org.ccsds.moims.mo.mal.structures.SubscriptionFilter;
import org.ccsds.moims.mo.mal.structures.SubscriptionFilterList;
import org.ccsds.moims.mo.mal.structures.UpdateHeader;
import org.ccsds.moims.mo.mal.transport.MALErrorBody;
import org.ccsds.moims.mo.mal.transport.MALMessageHeader;
import org.ccsds.moims.mo.mal.transport.MALNotifyBody;

/**
 * Turns a PUB-SUB operation into three MCP tools, as an MCP tool call is a
 * request and a response and cannot carry a stream of updates:
 * <ul>
 * <li>{@code <Service>_<operation>_subscribe} registers a subscription with
 * the provider. Its updates are kept by this server as they arrive.</li>
 * <li>{@code <Service>_<operation>_read} returns the updates received since the
 * last read, and can wait for the first one.</li>
 * <li>{@code <Service>_<operation>_unsubscribe} deregisters the subscription.</li>
 * </ul>
 * A subscription keeps at most {@value #MAX_KEPT_UPDATES} updates that have not
 * been read. When more arrive, the oldest are dropped, and the next read says
 * how many.
 *
 * <p>
 * A subscription may filter the updates on the subscription keys of the
 * operation. The consumer side of the MAL does not know the types of the keys,
 * so a filter value given as a JSON number is sent as a MAL Long, and any other
 * value as a MAL Identifier. These are the types of the keys of the NMF
 * services, apart from the stageType key of the Action service.
 */
public final class PubSubTools {

    private static final Logger LOGGER = Logger.getLogger(PubSubTools.class.getName());

    /** The most updates kept per subscription until they are read. */
    static final int MAX_KEPT_UPDATES = 1000;

    /** The most updates a read returns when no maximum is given. */
    private static final int DEFAULT_READ_COUNT = 100;

    /** The longest a read may wait for an update. */
    private static final int MAX_WAIT_SECONDS = 60;

    private final MALConsumer consumer;
    private final MALPubSubOperation op;
    private final OperationField[] notifyFields;
    private final List<String> keyNames;
    private final Map<String, Updates> subscriptions = new ConcurrentHashMap<>();

    private PubSubTools(ServiceInfo service, MALConsumer consumer, MALPubSubOperation op) {
        this.consumer = consumer;
        this.op = op;
        this.notifyFields = op.getFieldsOnStage(MALPubSubOperation.NOTIFY_STAGE);
        this.keyNames = keyNamesOf(service, op);
    }

    /**
     * Builds the subscribe, read and unsubscribe tools of a PUB-SUB operation.
     *
     * @param service The service metadata ({@code <Service>Info}).
     * @param consumer The MAL consumer used to register the subscriptions.
     * @param op The PUB-SUB operation.
     * @return The three tools.
     */
    static List<McpTool> toolsFor(ServiceInfo service, MALConsumer consumer, MALPubSubOperation op) {
        PubSubTools tools = new PubSubTools(service, consumer, op);
        String name = service.getName().getValue() + "_" + op.getName().getValue();
        String operation = op.getName().getValue();
        String comment = (op.getComment() != null) ? op.getComment() + " " : "";

        return List.of(
                new McpTool(name + "_subscribe",
                        comment + "Subscribes to the updates of " + operation + ". They are kept until "
                        + "they are read with " + name + "_read. Subscribing again with the same "
                        + "subscriptionId replaces the subscription.",
                        tools.subscribeSchema(), tools::subscribe),
                new McpTool(name + "_read",
                        "Returns the updates of a subscription to " + operation + " received since the "
                        + "last read, oldest first, and forgets them.",
                        readSchema(), tools::read),
                new McpTool(name + "_unsubscribe",
                        "Ends a subscription to " + operation + ".",
                        unsubscribeSchema(), tools::unsubscribe));
    }

    /**
     * Returns the names of the subscription keys of an operation. The MAL does
     * not expose them on the operation: the generated service metadata keeps
     * them in a private constant, {@code <OPERATION>_OP_KEY_NAMES}, which is
     * read here. An empty list is returned if it is not there, and the keys
     * are then given by position.
     *
     * <p>
     * To be replaced when NMF moves to mo-services-java 16.0: the operation
     * gives its keys there through {@code MALPubSubOperation.getSubscriptionKeys()},
     * and the private constant read here is removed, so this method would find
     * nothing and the keys would be named key1, key2, and so on.
     */
    static List<String> keyNamesOf(ServiceInfo service, MALPubSubOperation op) {
        String constant = op.getName().getValue().toUpperCase(Locale.ROOT) + "_OP_KEY_NAMES";
        try {
            Field field = service.getClass().getDeclaredField(constant);
            if (!Modifier.isStatic(field.getModifiers())) {
                return List.of();
            }
            field.setAccessible(true);
            Object value = field.get(null);
            if (!(value instanceof IdentifierList)) {
                return List.of();
            }
            List<String> names = new ArrayList<>();
            for (Identifier key : (IdentifierList) value) {
                names.add(key.getValue());
            }
            return names;
        } catch (ReflectiveOperationException | RuntimeException ex) {
            LOGGER.log(Level.FINE, "The key names of " + op.getName() + " are not known", ex);
            return List.of();
        }
    }

    // -------------------------------------------------------------------------
    // Schemas
    // -------------------------------------------------------------------------
    private String subscribeSchema() {
        StringBuilder keys = new StringBuilder();
        if (!keyNames.isEmpty()) {
            keys.append(" The keys are: ").append(String.join(", ", keyNames)).append(".");
        }
        return "{\"type\":\"object\",\"properties\":{"
                + subscriptionIdProperty()
                + ",\"filters\":{\"type\":\"object\",\"description\":\"Only the updates whose "
                + "subscription key has one of the given values, as an object from a key name to a list "
                + "of values. A number is sent as a MAL Long, any other value as a MAL Identifier. "
                + "Without filters, every update is received." + escape(keys.toString()) + "\","
                + "\"additionalProperties\":{\"type\":\"array\"}}"
                + "},\"required\":[]}";
    }

    private static String readSchema() {
        return "{\"type\":\"object\",\"properties\":{"
                + subscriptionIdProperty()
                + ",\"maxCount\":{\"type\":\"integer\",\"description\":\"The most updates to return; "
                + "the others are kept for the next read. Default " + DEFAULT_READ_COUNT + ".\"}"
                + ",\"waitSeconds\":{\"type\":\"integer\",\"description\":\"How long to wait for an "
                + "update when none has been received, at most " + MAX_WAIT_SECONDS
                + " seconds. Default 0.\"}"
                + "},\"required\":[]}";
    }

    private static String unsubscribeSchema() {
        return "{\"type\":\"object\",\"properties\":{" + subscriptionIdProperty() + "},\"required\":[]}";
    }

    private static String subscriptionIdProperty() {
        return "\"subscriptionId\":{\"type\":\"string\",\"description\":\"The identifier of the "
                + "subscription. Default: the name of the operation.\"}";
    }

    private static String escape(String text) {
        return text.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    // -------------------------------------------------------------------------
    // Tool handlers
    // -------------------------------------------------------------------------
    private McpTool.Result subscribe(Map<String, Object> args) {
        String id = subscriptionIdOf(args);
        SubscriptionFilterList filters;
        try {
            filters = filtersOf(args.get("filters"));
        } catch (IllegalArgumentException ex) {
            return new McpTool.Result(ex.getMessage(), true);
        }

        Updates updates = new Updates();
        Subscription subscription = new Subscription(new Identifier(id), null, null, filters);
        try {
            consumer.register(op, subscription, updates);
        } catch (MALInteractionException ex) {
            LOGGER.log(Level.WARNING, "The provider refused the subscription ''{0}'' to {1}: {2}",
                    new Object[]{id, op.getName(), ex.getStandardError()});
            return new McpTool.Result("Error subscribing to '" + op.getName() + "': " + ex.getStandardError(), true);
        } catch (MALException ex) {
            LOGGER.log(Level.WARNING, "The subscription '" + id + "' to " + op.getName() + " failed", ex);
            return new McpTool.Result("Error subscribing to '" + op.getName() + "': " + ex.getMessage(), true);
        }
        subscriptions.put(id, updates);
        return new McpTool.Result("Subscribed to '" + op.getName() + "' as '" + id + "'.", false);
    }

    private McpTool.Result read(Map<String, Object> args) {
        String id = subscriptionIdOf(args);
        Updates updates = subscriptions.get(id);
        if (updates == null) {
            return new McpTool.Result("There is no subscription '" + id + "' to '" + op.getName() + "'.", true);
        }
        int maxCount = Math.max(1, intOf(args.get("maxCount"), DEFAULT_READ_COUNT));
        int waitSeconds = Math.min(MAX_WAIT_SECONDS, Math.max(0, intOf(args.get("waitSeconds"), 0)));

        Updates.Taken taken;
        try {
            taken = updates.take(maxCount, waitSeconds);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return new McpTool.Result("Interrupted while waiting for an update.", true);
        }

        StringBuilder text = new StringBuilder();
        if (taken.dropped() > 0) {
            text.append(taken.dropped()).append(" older updates were dropped, as more than ")
                    .append(MAX_KEPT_UPDATES).append(" were not read.\n");
        }
        if (taken.updates().isEmpty()) {
            text.append("No new updates.\n");
        }
        for (String update : taken.updates()) {
            text.append(update);
        }
        if (taken.remaining() > 0) {
            text.append(taken.remaining()).append(" more updates are waiting.\n");
        }
        if (taken.error() != null) {
            subscriptions.remove(id, updates);
            text.append("The subscription ended: ").append(taken.error()).append("\n");
            return new McpTool.Result(text.toString(), true);
        }
        return new McpTool.Result(text.toString(), false);
    }

    private McpTool.Result unsubscribe(Map<String, Object> args) {
        String id = subscriptionIdOf(args);
        if (subscriptions.remove(id) == null) {
            return new McpTool.Result("There is no subscription '" + id + "' to '" + op.getName() + "'.", true);
        }
        IdentifierList ids = new IdentifierList();
        ids.add(new Identifier(id));
        try {
            consumer.deregister(op, ids);
        } catch (MALInteractionException ex) {
            LOGGER.log(Level.WARNING, "The provider refused the deregistration of ''{0}'' from {1}: {2}",
                    new Object[]{id, op.getName(), ex.getStandardError()});
            return new McpTool.Result("Error unsubscribing '" + id + "': " + ex.getStandardError(), true);
        } catch (MALException ex) {
            LOGGER.log(Level.WARNING, "The deregistration of '" + id + "' from " + op.getName() + " failed", ex);
            return new McpTool.Result("Error unsubscribing '" + id + "': " + ex.getMessage(), true);
        }
        return new McpTool.Result("Unsubscribed '" + id + "' from '" + op.getName() + "'.", false);
    }

    private String subscriptionIdOf(Map<String, Object> args) {
        Object id = (args == null) ? null : args.get("subscriptionId");
        return (id == null || id.toString().isBlank()) ? op.getName().getValue() : id.toString().trim();
    }

    private static int intOf(Object value, int fallback) {
        return (value instanceof Number) ? ((Number) value).intValue() : fallback;
    }

    /**
     * Builds the subscription filters from the {@code filters} argument: an
     * object from a key name to a list of values.
     *
     * <p>
     * To be replaced when NMF moves to mo-services-java 16.0: the type of a
     * value is guessed here (a number is sent as a Long, anything else as an
     * Identifier). In 16.0, {@code MALPubSubOperation.getSubscriptionKeys()}
     * gives the type of each key, so each value can be sent with its key's
     * type, and an enumeration key such as stageType can be filtered on.
     */
    static SubscriptionFilterList filtersOf(Object argument) {
        if (argument == null) {
            return null;
        }
        if (!(argument instanceof Map)) {
            throw new IllegalArgumentException("filters must be an object from a key name to a list of values.");
        }
        SubscriptionFilterList filters = new SubscriptionFilterList();
        for (Map.Entry<?, ?> entry : ((Map<?, ?>) argument).entrySet()) {
            Object given = entry.getValue();
            List<?> values = (given instanceof List) ? (List<?>) given : List.of(given);
            AttributeList attributes = new AttributeList();
            for (Object value : values) {
                if (value instanceof Number) {
                    attributes.addAsJavaType(((Number) value).longValue());
                } else {
                    attributes.add(new Identifier(String.valueOf(value)));
                }
            }
            filters.add(new SubscriptionFilter(new Identifier(String.valueOf(entry.getKey())), attributes));
        }
        return filters.isEmpty() ? null : filters;
    }

    // -------------------------------------------------------------------------
    // Updates
    // -------------------------------------------------------------------------
    /**
     * Formats a received update as text: the subscription key values, then a
     * line per field of the update.
     */
    String format(MALNotifyBody body, IdentifierList selectedKeys) throws MALException {
        // The fields of the notify stage are the subscription identifier, the
        // update header, then the fields of the update. The identifier is
        // known to the reader, and the header is given as its key values.
        StringBuilder keys = new StringBuilder();
        StringBuilder fields = new StringBuilder();
        int count = Math.min(notifyFields.length, body.getElementCount());
        for (int i = 1; i < count; i++) {
            Object element = body.getBodyElement(i, null);
            if (element instanceof UpdateHeader) {
                keys.append(keysText((UpdateHeader) element, selectedKeys));
                continue;
            }
            if (element instanceof Attribute) {
                element = Attribute.attribute2JavaType(element);
            }
            fields.append("  ").append(notifyFields[i].getFieldName()).append(": ").append(element).append("\n");
        }
        return "- update" + keys + "\n" + fields;
    }

    private String keysText(UpdateHeader header, IdentifierList selectedKeys) {
        NullableAttributeList values = header.getKeyValues();
        if (values == null || values.isEmpty()) {
            return "";
        }
        List<String> names = new ArrayList<>(keyNames);
        if (selectedKeys != null && !selectedKeys.isEmpty()) {
            names.clear();
            for (Identifier key : selectedKeys) {
                names.add(key.getValue());
            }
        }
        StringBuilder text = new StringBuilder(" (");
        for (int i = 0; i < values.size(); i++) {
            NullableAttribute value = values.get(i);
            Object plain = (value == null || value.getValue() == null)
                    ? null : Attribute.attribute2JavaType(value.getValue());
            String name = (i < names.size()) ? names.get(i) : "key" + (i + 1);
            text.append((i > 0) ? ", " : "").append(name).append("=").append(plain);
        }
        return text.append(")").toString();
    }

    /**
     * Receives the updates of one subscription and keeps them, formatted, until
     * they are read. The oldest are dropped when too many are kept.
     */
    final class Updates extends MALInteractionAdapter {

        private final Deque<String> kept = new ArrayDeque<>();
        private int dropped;
        private String error;

        record Taken(List<String> updates, int remaining, int dropped, String error) {
        }

        @Override
        public void notifyReceived(MALMessageHeader header, MALNotifyBody body,
                IdentifierList selectedKeys, Map qos) {
            String update;
            try {
                update = format(body, selectedKeys);
            } catch (MALException | RuntimeException ex) {
                LOGGER.log(Level.WARNING, "An update of " + op.getName() + " could not be read", ex);
                update = "- an update could not be read: " + ex.getMessage() + "\n";
            }
            synchronized (this) {
                if (kept.size() >= MAX_KEPT_UPDATES) {
                    kept.removeFirst();
                    dropped++;
                }
                kept.addLast(update);
                notifyAll();
            }
        }

        @Override
        public void notifyErrorReceived(MALMessageHeader header, MALErrorBody body, Map qos) {
            String message;
            try {
                message = String.valueOf(body.getError());
            } catch (MALException ex) {
                message = ex.getMessage();
            }
            synchronized (this) {
                error = message;
                notifyAll();
            }
        }

        /**
         * Takes up to the given number of kept updates, waiting up to the given
         * time for the first one when none is kept.
         */
        synchronized Taken take(int maxCount, int waitSeconds) throws InterruptedException {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(waitSeconds);
            while (kept.isEmpty() && error == null) {
                long left = deadline - System.nanoTime();
                if (left <= 0) {
                    break;
                }
                TimeUnit.NANOSECONDS.timedWait(this, left);
            }
            List<String> taken = new ArrayList<>();
            while (!kept.isEmpty() && taken.size() < maxCount) {
                taken.add(kept.removeFirst());
            }
            Taken result = new Taken(taken, kept.size(), dropped, (kept.isEmpty()) ? error : null);
            dropped = 0;
            return result;
        }
    }
}
