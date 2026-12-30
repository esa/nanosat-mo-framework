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

import com.google.gson.JsonObject;
import esa.mo.nmf.mcp.MoDataTypes.DataType;
import esa.mo.nmf.mcp.MoDataTypes.Field;
import esa.mo.nmf.mcp.MoDataTypes.TypeReference;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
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
import org.ccsds.moims.mo.mal.structures.Enumeration;
import org.ccsds.moims.mo.mal.structures.Identifier;
import org.ccsds.moims.mo.mal.structures.IdentifierList;
import org.ccsds.moims.mo.mal.structures.NullableAttributeList;
import org.ccsds.moims.mo.mal.structures.Subscription;
import org.ccsds.moims.mo.mal.structures.SubscriptionFilter;
import org.ccsds.moims.mo.mal.structures.SubscriptionFilterList;
import org.ccsds.moims.mo.mal.structures.UShort;
import org.ccsds.moims.mo.mal.structures.Union;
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
 * A subscription keeps the updates that have not been read: at most
 * {@value #MAX_KEPT_UPDATES}, and at most {@value #MAX_KEPT_MEGABYTES} MB, as an
 * update can have a picture. When more arrive, the oldest are dropped, and the
 * next read says how many.
 *
 * <p>
 * A subscription may filter the updates on the subscription keys of the
 * operation. The values are given like the arguments of an operation. The value
 * of a key has to be an attribute, so a provider publishes an enumeration, such
 * as the stageType key of the Action service, as an UShort with its number.
 */
public final class PubSubTools {

    private static final Logger LOGGER = Logger.getLogger(PubSubTools.class.getName());

    /** The most updates kept per subscription until they are read. */
    static final int MAX_KEPT_UPDATES = 1000;

    /** The most megabytes of updates kept per subscription until they are read. */
    static final int MAX_KEPT_MEGABYTES = 20;

    /** The most updates a read returns when no maximum is given. */
    private static final int DEFAULT_READ_COUNT = 100;

    /** The longest a read may wait for an update. */
    private static final int MAX_WAIT_SECONDS = 60;

    private static final TypeReference STRING = new TypeReference("MAL", "String", false);
    private static final TypeReference INTEGER = new TypeReference("MAL", "Integer", false);

    /** The argument that each of the three tools has. */
    private static final Field SUBSCRIPTION_ID = new Field("subscriptionId", STRING, true,
            "The identifier of the subscription. Default: the name of the operation.");

    /** The argument of the subscribe tool with a list of values for each subscription key. */
    private static final String FILTERS = "filters";

    private static final List<Field> READ_FIELDS = List.of(SUBSCRIPTION_ID,
            new Field("maxCount", INTEGER, true, "The most updates to return; the others are kept for the "
                    + "next read. Default " + DEFAULT_READ_COUNT + "."),
            new Field("waitSeconds", INTEGER, true, "How long to wait for an update when none has been "
                    + "received, at most " + MAX_WAIT_SECONDS + " seconds. Default 0."));

    private final MALConsumer consumer;
    private final MALPubSubOperation op;
    private final OperationField[] notifyFields;
    private final List<Field> keys;
    private final Map<String, Updates> subscriptions = new ConcurrentHashMap<>();

    private PubSubTools(MALConsumer consumer, MALPubSubOperation op) {
        this.consumer = consumer;
        this.op = op;
        this.notifyFields = op.getFieldsOnStage(MALPubSubOperation.NOTIFY_STAGE);
        this.keys = MoDataTypes.INSTANCE.fieldsOf(op);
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
        PubSubTools tools = new PubSubTools(consumer, op);
        String name = service.getName().getValue() + "_" + op.getName().getValue();
        String operation = op.getName().getValue();
        String comment = (op.getComment() != null) ? op.getComment() + " " : "";

        return List.of(
                new McpTool(name + "_subscribe",
                        comment + "Subscribes to the updates of " + operation + ". They are kept until "
                        + "they are read with " + name + "_read. Subscribing again with the same "
                        + "subscriptionId replaces the subscription.",
                        tools.subscribeSchema().toString(), checked(tools::subscribe)),
                new McpTool(name + "_read",
                        "Returns the updates of a subscription to " + operation + " received since the "
                        + "last read, oldest first, and forgets them.",
                        MoJsonConverter.schemaOf(READ_FIELDS).toString(), checked(tools::read)),
                new McpTool(name + "_unsubscribe",
                        "Ends a subscription to " + operation + ".",
                        MoJsonConverter.schemaOf(List.of(SUBSCRIPTION_ID)).toString(),
                        checked(tools::unsubscribe)));
    }

    private JsonObject subscribeSchema() {
        JsonObject filters = MoJsonConverter.schemaOf(filterFields());
        filters.addProperty("description", "Only the updates whose subscription key has one of the "
                + "given values. Without filters, every update is received.");
        JsonObject schema = MoJsonConverter.schemaOf(List.of(SUBSCRIPTION_ID));
        schema.getAsJsonObject("properties").add(FILTERS, filters);
        return schema;
    }

    // -------------------------------------------------------------------------
    // Tool handlers
    // -------------------------------------------------------------------------
    /** Turns the exception of a handler for an argument that is not valid into the result of a failed call. */
    private static Function<Map<String, Object>, McpTool.Result> checked(
            Function<Map<String, Object>, McpTool.Result> handler) {
        return args -> {
            try {
                return handler.apply(args);
            } catch (IllegalArgumentException ex) {
                return new McpTool.Result(ex.getMessage(), true);
            }
        };
    }

    private McpTool.Result subscribe(Map<String, Object> args) {
        MoJsonConverter.checkNames(List.of(SUBSCRIPTION_ID.name(), FILTERS), args, "");
        String id = subscriptionIdOf(args);
        SubscriptionFilterList filters = filtersOf(args.get(FILTERS));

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
        Object[] values = MoJsonConverter.toBody(READ_FIELDS, args);
        String id = subscriptionIdOf(args);
        Updates updates = subscriptions.get(id);
        if (updates == null) {
            return new McpTool.Result("There is no subscription '" + id + "' to '" + op.getName() + "'.", true);
        }
        int maxCount = Math.max(1, intOf(values[1], DEFAULT_READ_COUNT));
        int waitSeconds = Math.min(MAX_WAIT_SECONDS, Math.max(0, intOf(values[2], 0)));

        Updates.Taken taken;
        try {
            taken = updates.take(maxCount, waitSeconds);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return new McpTool.Result("Interrupted while waiting for an update.", true);
        }

        AnswerBuilder answer = new AnswerBuilder();
        if (taken.dropped() > 0) {
            answer.addText(taken.dropped() + " older updates were dropped, as at most " + MAX_KEPT_UPDATES
                    + " updates and " + MAX_KEPT_MEGABYTES + " MB are kept.\n");
        }
        if (taken.updates().isEmpty()) {
            answer.addText("No new updates.\n");
        }
        for (McpTool.Result update : taken.updates()) {
            answer.add(update);
        }
        if (taken.remaining() > 0) {
            answer.addText(taken.remaining() + " more updates are waiting.\n");
        }
        if (taken.error() != null) {
            subscriptions.remove(id, updates);
            answer.addText("The subscription ended: " + taken.error() + "\n");
        }
        return answer.toResult(taken.error() != null);
    }

    private McpTool.Result unsubscribe(Map<String, Object> args) {
        MoJsonConverter.checkNames(List.of(SUBSCRIPTION_ID.name()), args, "");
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
        Object id = args.get(SUBSCRIPTION_ID.name());
        return (id == null || id.toString().isBlank()) ? op.getName().getValue() : id.toString().trim();
    }

    private static int intOf(Object value, int fallback) {
        return (value == null) ? fallback : ((Union) value).getIntegerValue();
    }

    /** Returns the fields of the {@code filters} argument: a list of values for each subscription key. */
    private List<Field> filterFields() {
        List<Field> fields = new ArrayList<>();
        for (Field key : keys) {
            fields.add(new Field(key.name(), key.type().list(), true, key.comment()));
        }
        return fields;
    }

    /** Builds the subscription filters from the {@code filters} argument, or null if there are none. */
    @SuppressWarnings("unchecked")
    private SubscriptionFilterList filtersOf(Object argument) {
        if (argument != null && !(argument instanceof Map)) {
            throw new IllegalArgumentException("'filters' must be an object");
        }
        Object[] valuesPerKey = MoJsonConverter.toBody(filterFields(), (Map<String, Object>) argument);
        SubscriptionFilterList filters = new SubscriptionFilterList();
        for (int i = 0; i < valuesPerKey.length; i++) {
            if (valuesPerKey[i] == null) {
                continue;
            }
            AttributeList values = new AttributeList();
            for (Object value : (List<?>) valuesPerKey[i]) {
                values.addAsJavaType((value instanceof Enumeration)
                        ? new UShort(((Enumeration) value).getValue()) : value);
            }
            filters.add(new SubscriptionFilter(new Identifier(keys.get(i).name()), values));
        }
        return (filters.isEmpty()) ? null : filters;
    }

    // -------------------------------------------------------------------------
    // Updates
    // -------------------------------------------------------------------------
    /**
     * Converts a received update to the result that a read returns for it: a
     * line with the subscription key values, then the fields of the update.
     */
    private McpTool.Result toResult(MALNotifyBody body) throws MALException {
        // The fields of the notify stage are the subscription identifier, the
        // update header, then the fields of the update. The identifier is
        // known to the reader, and the header is given as its key values.
        AnswerBuilder answer = new AnswerBuilder();
        UpdateHeader header = (UpdateHeader) body.getBodyElement(1, null);
        answer.addText("- update" + keysText(header) + "\n");
        for (int i = 2; i < notifyFields.length; i++) {
            answer.addField("  " + notifyFields[i].getFieldName(), body.getBodyElement(i, null));
        }
        return answer.toResult(false);
    }

    private String keysText(UpdateHeader header) {
        NullableAttributeList values = header.getKeyValues();
        if (values == null || values.isEmpty()) {
            return "";
        }
        List<String> texts = new ArrayList<>();
        for (int i = 0; i < values.size(); i++) {
            texts.add(keys.get(i).name() + "=" + keyValueOf(keys.get(i), values.get(i).getValue()));
        }
        return " (" + String.join(", ", texts) + ")";
    }

    /** Returns the value of a key as it is given in a filter, so an enumeration by its name. */
    private static Object keyValueOf(Field key, Attribute value) {
        if (value instanceof UShort) {
            DataType type = MoDataTypes.INSTANCE.find(key.type());
            for (Map.Entry<String, Integer> item : type.values().entrySet()) {
                if (item.getValue() == ((UShort) value).getValue()) {
                    return item.getKey();
                }
            }
        }
        return value;
    }

    /**
     * Receives the updates of one subscription and keeps them until they are
     * read. The oldest are dropped when too many are kept.
     */
    final class Updates extends MALInteractionAdapter {

        private final Deque<McpTool.Result> kept = new ArrayDeque<>();
        private long keptBytes;
        private int dropped;
        private String error;

        record Taken(List<McpTool.Result> updates, int remaining, int dropped, String error) {
        }

        @Override
        public void notifyReceived(MALMessageHeader header, MALNotifyBody body,
                IdentifierList selectedKeys, Map qos) {
            try {
                keep(toResult(body));
            } catch (MALException ex) {
                keep(notReadable(ex));
            } catch (RuntimeException ex) {
                keep(notReadable(ex));
            }
        }

        private McpTool.Result notReadable(Exception reason) {
            LOGGER.log(Level.WARNING, "An update of " + op.getName() + " could not be read", reason);
            return new McpTool.Result("- an update could not be read: " + reason.getMessage() + "\n", false);
        }

        private synchronized void keep(McpTool.Result update) {
            kept.addLast(update);
            keptBytes += sizeOf(update);
            // The last update is always kept, whatever its size
            while (kept.size() > MAX_KEPT_UPDATES
                    || (keptBytes > MAX_KEPT_MEGABYTES * 1024L * 1024L && kept.size() > 1)) {
                removeOldest();
                dropped++;
            }
            notifyAll();
        }

        private McpTool.Result removeOldest() {
            McpTool.Result oldest = kept.removeFirst();
            keptBytes -= sizeOf(oldest);
            return oldest;
        }

        private static long sizeOf(McpTool.Result update) {
            long size = update.text().length();
            for (McpTool.Picture picture : update.pictures()) {
                size += picture.content().length;
            }
            return size;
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
            List<McpTool.Result> taken = new ArrayList<>();
            while (!kept.isEmpty() && taken.size() < maxCount) {
                taken.add(removeOldest());
            }
            Taken result = new Taken(taken, kept.size(), dropped, (kept.isEmpty()) ? error : null);
            dropped = 0;
            return result;
        }
    }
}
