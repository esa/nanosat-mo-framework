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

import esa.mo.nmf.mcp.MoDataTypes.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.ccsds.moims.mo.mal.MALException;
import org.ccsds.moims.mo.mal.MALInteractionException;
import org.ccsds.moims.mo.mal.MALInvokeOperation;
import org.ccsds.moims.mo.mal.MALOperation;
import org.ccsds.moims.mo.mal.MALProgressOperation;
import org.ccsds.moims.mo.mal.MALPubSubOperation;
import org.ccsds.moims.mo.mal.MALRequestOperation;
import org.ccsds.moims.mo.mal.MALSendOperation;
import org.ccsds.moims.mo.mal.MALSubmitOperation;
import org.ccsds.moims.mo.mal.OperationField;
import org.ccsds.moims.mo.mal.ServiceInfo;
import org.ccsds.moims.mo.mal.consumer.MALConsumer;
import org.ccsds.moims.mo.mal.consumer.MALInteractionAdapter;
import org.ccsds.moims.mo.mal.structures.UOctet;
import org.ccsds.moims.mo.mal.transport.MALErrorBody;
import org.ccsds.moims.mo.mal.transport.MALMessageBody;
import org.ccsds.moims.mo.mal.transport.MALMessageHeader;

/**
 * Turns the operations of a MO service into {@link McpTool} descriptors by
 * reading the service metadata ({@code <Service>Info.OPERATIONS}). Each
 * operation becomes one tool whose name, description and argument schema are
 * derived entirely from the operation and its fields. The tool name is the
 * service name and the operation name, so that operations of the same name in
 * different services do not clash.
 *
 * <p>
 * A SEND, SUBMIT, REQUEST, INVOKE or PROGRESS operation becomes one tool. An
 * INVOKE or PROGRESS call waits for its final response, and returns the fields
 * of every message that the provider sent, so it reads as one call. A PUB-SUB
 * operation becomes a subscribe, a read and an unsubscribe tool, through the
 * {@link PubSubTools}.
 */
public final class OperationToolMapper {

    private static final Logger LOGGER = Logger.getLogger(OperationToolMapper.class.getName());

    private OperationToolMapper() {
    }

    /**
     * Builds the MCP tools for all operations of a service. The service name
     * and its operations are both read from the service metadata.
     *
     * @param service The service metadata ({@code <Service>Info}).
     * @param consumer The MAL consumer used to dispatch the operations.
     * @return The list of generated tools.
     */
    public static List<McpTool> toolsFor(ServiceInfo service, MALConsumer consumer) {
        List<McpTool> tools = new ArrayList<>();
        for (MALOperation op : service.getOperations()) {
            if (op instanceof MALPubSubOperation) {
                tools.addAll(PubSubTools.toolsFor(service, consumer, (MALPubSubOperation) op));
                continue;
            }
            // The service name and the operation name, so that operations of the
            // same name in different services do not clash as MCP tools
            String name = service.getName().getValue() + "_" + op.getName().getValue();
            List<Field> fields = MoDataTypes.INSTANCE.fieldsOf(op);
            tools.add(new McpTool(name, op.getComment(), MoJsonConverter.schemaOf(fields).toString(),
                    args -> invoke(consumer, op, fields, args)));
        }
        return tools;
    }

    private static McpTool.Result invoke(MALConsumer consumer, MALOperation op,
            List<Field> fields, Map<String, Object> args) {
        String name = op.getName().getValue();
        Object[] body;
        try {
            body = MoJsonConverter.toBody(fields, args);
        } catch (IllegalArgumentException ex) {
            return new McpTool.Result("Error invoking '" + name + "': " + ex.getMessage(), true);
        }

        try {
            if (op instanceof MALSubmitOperation) {
                consumer.submit((MALSubmitOperation) op, body);
                return new McpTool.Result("Operation '" + name + "' submitted successfully.", false);
            }
            if (op instanceof MALSendOperation) {
                consumer.send((MALSendOperation) op, body);
                return new McpTool.Result("Operation '" + name + "' sent.", false);
            }
            AnswerBuilder answer = new AnswerBuilder();
            if (op instanceof MALRequestOperation) {
                MALMessageBody response = consumer.request((MALRequestOperation) op, body);
                addFields(answer, op, MALRequestOperation.REQUEST_RESPONSE_STAGE, response);
            }
            if (op instanceof MALInvokeOperation) {
                MessageCollector messages = new MessageCollector();
                consumer.asyncInvoke((MALInvokeOperation) op, messages, body);
                messages.awaitResponse();
                addFields(answer, op, MALInvokeOperation.INVOKE_ACK_STAGE, messages.acknowledgement);
                addFields(answer, op, MALInvokeOperation.INVOKE_RESPONSE_STAGE, messages.response);
            }
            if (op instanceof MALProgressOperation) {
                MessageCollector messages = new MessageCollector();
                consumer.asyncProgress((MALProgressOperation) op, messages, body);
                messages.awaitResponse();
                addFields(answer, op, MALProgressOperation.PROGRESS_ACK_STAGE, messages.acknowledgement);
                for (MALMessageBody update : messages.updates) {
                    addFields(answer, op, MALProgressOperation.PROGRESS_UPDATE_STAGE, update);
                }
                addFields(answer, op, MALProgressOperation.PROGRESS_RESPONSE_STAGE, messages.response);
            }
            McpTool.Result result = answer.toResult(false);
            return (result.text().isEmpty())
                    ? new McpTool.Result("Operation '" + name + "' completed successfully.", false) : result;
        } catch (MALInteractionException ex) {
            // The provider refused the call, or did not answer in time, and the error says why
            LOGGER.log(Level.WARNING, "The call of ''{0}'' ended with an error: {1}",
                    new Object[]{name, ex.getStandardError()});
            return new McpTool.Result("Error invoking '" + name + "': " + ex.getStandardError(), true);
        } catch (MALException ex) {
            LOGGER.log(Level.WARNING, "Invocation of '" + name + "' failed", ex);
            return new McpTool.Result("Error invoking '" + name + "': " + ex.getMessage(), true);
        }
    }

    /** Adds the fields of a message that the provider sent at the given stage of an operation. */
    private static void addFields(AnswerBuilder answer, MALOperation op, UOctet stage, MALMessageBody body)
            throws MALException {
        OperationField[] fields = op.getFieldsOnStage(stage);
        for (int i = 0; i < fields.length; i++) {
            // The MAL knows the type of the field, so no element is given to decode into
            answer.addField(fields[i].getFieldName(), body.getBodyElement(i, null));
        }
    }

    /**
     * Turns the INVOKE and PROGRESS patterns into one blocking call: it collects
     * the messages of the provider until the final RESPONSE, or until an error.
     * The time limit of the MAL ends the call with an error too. The MAL gives
     * the messages one after the other, so they can be read after the last one.
     */
    private static final class MessageCollector extends MALInteractionAdapter {

        private final CountDownLatch done = new CountDownLatch(1);
        private final List<MALMessageBody> updates = new ArrayList<>();
        private MALMessageBody acknowledgement;
        private MALMessageBody response;
        private MALErrorBody error;

        /** Waits for the final RESPONSE, or throws the error of the stage that failed. */
        void awaitResponse() throws MALInteractionException, MALException {
            try {
                done.await();
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new MALException("Interrupted while waiting for the response", ex);
            }
            if (error != null) {
                throw new MALInteractionException(error.getError());
            }
        }

        private void finish(MALMessageBody body) {
            response = body;
            done.countDown();
        }

        private void fail(MALErrorBody body) {
            error = body;
            done.countDown();
        }

        @Override
        public void invokeAckReceived(MALMessageHeader header, MALMessageBody body, Map qos) {
            acknowledgement = body;
        }

        @Override
        public void invokeResponseReceived(MALMessageHeader header, MALMessageBody body, Map qos) {
            finish(body);
        }

        @Override
        public void invokeAckErrorReceived(MALMessageHeader header, MALErrorBody body, Map qos) {
            fail(body);
        }

        @Override
        public void invokeResponseErrorReceived(MALMessageHeader header, MALErrorBody body, Map qos) {
            fail(body);
        }

        @Override
        public void progressAckReceived(MALMessageHeader header, MALMessageBody body, Map qos) {
            acknowledgement = body;
        }

        @Override
        public void progressUpdateReceived(MALMessageHeader header, MALMessageBody body, Map qos) {
            updates.add(body);
        }

        @Override
        public void progressResponseReceived(MALMessageHeader header, MALMessageBody body, Map qos) {
            finish(body);
        }

        @Override
        public void progressAckErrorReceived(MALMessageHeader header, MALErrorBody body, Map qos) {
            fail(body);
        }

        @Override
        public void progressUpdateErrorReceived(MALMessageHeader header, MALErrorBody body, Map qos) {
            fail(body);
        }

        @Override
        public void progressResponseErrorReceived(MALMessageHeader header, MALErrorBody body, Map qos) {
            fail(body);
        }
    }
}
