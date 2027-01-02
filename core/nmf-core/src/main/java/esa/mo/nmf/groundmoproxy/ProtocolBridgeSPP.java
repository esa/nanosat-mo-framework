/* ----------------------------------------------------------------------------
 * Copyright (C) 2021      European Space Agency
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
package esa.mo.nmf.groundmoproxy;

import java.util.Map;
import java.util.Properties;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.ccsds.moims.mo.mal.MALException;
import org.ccsds.moims.mo.mal.MOErrorException;
import org.ccsds.moims.mo.mal.structures.Identifier;
import org.ccsds.moims.mo.mal.structures.URI;
import org.ccsds.moims.mo.mal.transport.MALEndpoint;
import org.ccsds.moims.mo.mal.transport.MALMessage;
import org.ccsds.moims.mo.mal.transport.MALMessageBody;
import org.ccsds.moims.mo.mal.transport.MALMessageHeader;
import org.ccsds.moims.mo.mal.transport.MALMessageListener;
import org.ccsds.moims.mo.mal.transport.MALTransmitErrorException;
import org.ccsds.moims.mo.mal.transport.MALTransport;

/**
 * The Protocol Bridge class for SPP.
 */
@SuppressWarnings("removal") // See the next steps in ProtocolBridge
public class ProtocolBridgeSPP extends ProtocolBridge {

    private static final Logger LOGGER = Logger.getLogger(ProtocolBridgeSPP.class.getName());
    /** System property name for the start of the SPP APID range assigned to virtual URIs. */
    public static final String PROPERTY_APID_RANGE_START = "esa.mo.nmf.groundmoproxy.protocolbrige.spp.apid.start";
    /** System property name for the end of the SPP APID range assigned to virtual URIs. */
    public static final String PROPERTY_APID_RANGE_END = "esa.mo.nmf.groundmoproxy.protocolbrige.spp.apid.end";
    private static final String PROTOCOL_SPP = "malspp";
    private MALTransport transportA;
    private MALTransport transportB;
    private MALEndpoint epB;
    private VirtualSPPURIsManager virtualSPPURI;

    /**
     * Default constructor.
     */
    public ProtocolBridgeSPP() {
    }

    /**
     * Initializes the SPP bridge between the SPP transport and the given protocol, allocating
     * virtual SPP URIs from the APID range set through {@link #PROPERTY_APID_RANGE_START} and
     * {@link #PROPERTY_APID_RANGE_END}.
     *
     * @param protocol the non-SPP transport protocol to bridge with (for example {@code maltcp})
     * @param properties the transport properties passed to both transports
     * @throws Exception if the APID range is not set or a transport/endpoint cannot be created
     */
    public void init(final String protocol, final Map properties) throws Exception {
        transportA = createTransport(PROTOCOL_SPP, properties);
        transportB = createTransport(protocol, properties);

        if (System.getProperty(PROPERTY_APID_RANGE_START) == null || System.getProperty(PROPERTY_APID_RANGE_END) ==
            null) {
            throw new MALException("The APID ranges need to be set using the properties: " + PROPERTY_APID_RANGE_START +
                " and " + PROPERTY_APID_RANGE_END);
        }

        // To do: Get the ranges from the properties file
        int apidStart;
        int apidEnd;
        try {
            apidStart = Integer.parseInt(System.getProperty(PROPERTY_APID_RANGE_START).trim());
            apidEnd = Integer.parseInt(System.getProperty(PROPERTY_APID_RANGE_END).trim());
        } catch (NumberFormatException ex) {
            throw new MALException("The APID ranges set using the properties " + PROPERTY_APID_RANGE_START
                + " and " + PROPERTY_APID_RANGE_END + " must be numbers", ex);
        }

        virtualSPPURI = new VirtualSPPURIsManager(apidStart, apidEnd);

        epB = createEndpoint(protocol, transportB);

        LOGGER.log(Level.INFO, "Linking transports...");
        epB.setMessageListener(new BridgeMessageHandlerSPP(null, epB));

        LOGGER.log(Level.INFO, "Starting message delivery...");
        epB.startMessageDelivery();
    }

    /**
     * Returns the routing URI of the non-SPP endpoint.
     *
     * @return the URI of the non-SPP endpoint
     */
    public URI getRoutingProtocol() {
        return epB.getURI();
    }

    /**
     * Message listener bridging between an SPP endpoint and a non-SPP endpoint, translating
     * the addressing in both directions.
     */
    protected class BridgeMessageHandlerSPP implements MALMessageListener {

        private final MALEndpoint epSPP;
        private final MALEndpoint epOther;

        /**
         * Creates the handler.
         *
         * @param epSPP the SPP-side endpoint
         * @param epOther the non-SPP-side endpoint
         */
        public BridgeMessageHandlerSPP(MALEndpoint epSPP, MALEndpoint epOther) {
            this.epSPP = epSPP;
            this.epOther = epOther;
        }

        @Override
        public void onInternalError(MALEndpoint callingEndpoint, Throwable err) {
            throw new UnsupportedOperationException("Not supported yet.");
        }

        @Override
        public void onTransmitError(MALEndpoint callingEndpoint,
                MALMessageHeader srcMessageHeader, MOErrorException err, Map qosMap) {
            throw new UnsupportedOperationException("Not supported yet.");
        }

        @Override
        public void onMessage(MALEndpoint callingEndpoint, MALMessage srcMessage) {
            try {
                String uriFrom = srcMessage.getHeader().getFrom().getValue();
                LOGGER.log(Level.FINER, "Received message from: {0}", uriFrom);

                MALMessage dMsg;

                if (this.isSPP(uriFrom)) {
                    String uriTrans = virtualSPPURI.getURI(srcMessage.getHeader().getToURI().getValue());

                    // copy source message into destination message format
                    dMsg = cloneForwardMessageFromSPP(epOther, srcMessage, new URI(uriTrans));
                    LOGGER.log(Level.FINE, "Injecting message... Ground<-Space");
                    epOther.sendMessage(dMsg);
                } else {
                    String virtualURIs = virtualSPPURI.getVirtualSPPURI(uriFrom);

                    // copy source message into destination message format
                    MALEndpoint ep = transportA.getEndpoint(virtualURIs);

                    if (ep == null) {
                        Properties props = new Properties(System.getProperties());
                        int apid = VirtualSPPURIsManager.getAPIDFromVirtualSPPURI(virtualURIs);
                        props.put("org.ccsds.moims.mo.malspp.apid", apid);
                        ep = transportA.createEndpoint(virtualURIs, props, null);
                        ep.setMessageListener(new BridgeMessageHandlerSPP(ep, epOther));
                        ep.startMessageDelivery();
                    }

                    dMsg = cloneForwardMessageToSPP(ep, srcMessage, virtualURIs);
                    LOGGER.log(Level.FINE, "Injecting message... Ground->Space");
                    ep.sendMessage(dMsg);
                }
            } catch (MALException ex) {
                LOGGER.log(Level.SEVERE, "MALException", ex);
                // To do: needs to bounce this back to source?
            } catch (MALTransmitErrorException ex) {
                LOGGER.log(Level.SEVERE, "MALTransmitErrorException: Maybe the consumer was disconnected?", ex);
                // To do: needs to bounce this back to source?
            }
        }

        @Override
        public void onMessages(MALEndpoint callingEndpoint, MALMessage[] srcMessageList) {
            try {
                MALMessage[] dMsgList = new MALMessage[srcMessageList.length];
                for (int i = 0; i < srcMessageList.length; i++) {
                    dMsgList[i] = cloneForwardMessage(epSPP, srcMessageList[i]);
                }

                epSPP.sendMessages(dMsgList);
            } catch (MALException ex) {
                // ToDo need to bounce this back to source
            }
        }

        private boolean isSPP(String value) {
            return value.startsWith(PROTOCOL_SPP);
        }

    }

    /**
     * Clones a non-SPP source message into a new message addressed to an SPP endpoint,
     * setting the {@code from} field to the given virtual SPP URI.
     *
     * @param destination the SPP endpoint the message is forwarded to
     * @param srcMessage the source message to clone
     * @param virtualURI the virtual SPP URI used as the {@code from} of the cloned message
     * @return the cloned message ready to be sent over SPP
     * @throws MALException if the message cannot be cloned
     */
    protected static MALMessage cloneForwardMessageToSPP(final MALEndpoint destination, final MALMessage srcMessage,
        final String virtualURI) throws MALException {
        MALMessageHeader sourceHdr = srcMessage.getHeader();
        MALMessageBody body = srcMessage.getBody();
        int size = body.getElementCount();
        LOGGER.log(Level.FINER, "Body size: {0}", size);
        LOGGER.log(Level.FINER, "Local URI: {0}", destination.getURI());

        Object[] objList = new Object[size];

        for (int i = 0; i < body.getElementCount(); i++) {
            objList[i] = body.getBodyElement(i, null);
        }

        LOGGER.log(Level.FINER, "cloneForwardMessage from: {0} to: {1}", new Object[]{sourceHdr.getFrom(),
          sourceHdr.getToURI()});
        String endpointUriPart = sourceHdr.getToURI().getValue();

        final int iSecond = endpointUriPart.indexOf("@");
        endpointUriPart = endpointUriPart.substring(iSecond + 1);
        URI to = new URI(endpointUriPart);
        Identifier from = new Identifier(virtualURI);

        LOGGER.log(Level.FINER, "cloneForwardMessage from: {0} to: {1}",
                new Object[]{from, to});

        MALMessage destMessage = destination.createMessage(
                sourceHdr.getAuthenticationId(),
                to,
                sourceHdr.getTimestamp(),
                sourceHdr.getInteractionType(),
                sourceHdr.getInteractionStage(),
                sourceHdr.getTransactionId(),
                sourceHdr.getServiceArea(),
                sourceHdr.getService(),
                sourceHdr.getOperation(),
                sourceHdr.getAreaVersion(),
                sourceHdr.getIsErrorMessage(),
                sourceHdr.getSupplements(),
                srcMessage.getQoSProperties(),
                objList);

        destMessage.getHeader().setFrom(from);
        return destMessage;
    }

    /**
     * Clones an SPP source message into a new message addressed to a non-SPP endpoint,
     * restoring the original destination URI.
     *
     * @param destination the non-SPP endpoint the message is forwarded to
     * @param srcMessage the source message to clone
     * @param reverse the destination URI to address the cloned message to
     * @return the cloned message ready to be sent to the non-SPP endpoint
     * @throws MALException if the message cannot be cloned
     */
    protected static MALMessage cloneForwardMessageFromSPP(final MALEndpoint destination, final MALMessage srcMessage,
        final URI reverse) throws MALException {
        MALMessageHeader sourceHdr = srcMessage.getHeader();
        MALMessageBody body = srcMessage.getBody();
        int size = body.getElementCount();
        LOGGER.log(Level.FINER, "Body size: {0}", size);
        LOGGER.log(Level.FINER, "Local URI: {0}", destination.getURI());

        Object[] objList = new Object[size];

        for (int i = 0; i < body.getElementCount(); i++) {
            objList[i] = body.getBodyElement(i, null);
        }

        LOGGER.log(Level.FINER, "cloneForwardMessage from : {0} to: {1}", new Object[]{sourceHdr.getFrom(),
          sourceHdr.getToURI()});
        URI to = reverse;
        Identifier from = new Identifier(destination.getURI().getValue() + "@" + sourceHdr.getFrom().getValue());

        LOGGER.log(Level.FINER, "cloneForwardMessage from: {0} to: {1}", new Object[]{from, reverse});

        MALMessage destMessage = destination.createMessage(
                sourceHdr.getAuthenticationId(),
                to,
                sourceHdr.getTimestamp(),
                sourceHdr.getInteractionType(),
                sourceHdr.getInteractionStage(),
                sourceHdr.getTransactionId(),
                sourceHdr.getServiceArea(),
                sourceHdr.getService(),
                sourceHdr.getOperation(),
                sourceHdr.getAreaVersion(),
                sourceHdr.getIsErrorMessage(),
                sourceHdr.getSupplements(),
                srcMessage.getQoSProperties(),
                objList);

        destMessage.getHeader().setFrom(from);
        return destMessage;
    }

}
