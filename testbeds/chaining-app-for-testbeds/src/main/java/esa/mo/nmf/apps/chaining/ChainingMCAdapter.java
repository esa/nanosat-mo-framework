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
package esa.mo.nmf.apps.chaining;

import esa.mo.nmf.MCRegistration;
import esa.mo.nmf.MCRegistration.RegistrationMode;
import esa.mo.nmf.MonitorAndControlNMFAdapter;
import org.ccsds.moims.mo.mal.structures.*;
import org.ccsds.moims.mo.mc.structures.*;

/**
 * The Monitor and Control adapter for the {@link ChainingApp}. Its parameters
 * hold what the app got from its peer, and have no value until then:
 * <ul>
 * <li>{@code Received_Value} — the last value of the peer's parameter;</li>
 * <li>{@code Peer_Execution_Id} — the execution id that the peer gave to the
 * action that this app launched on it.</li>
 * </ul>
 */
public class ChainingMCAdapter extends MonitorAndControlNMFAdapter {

    public static final String PARAM_RECEIVED_VALUE = "Received_Value";
    public static final String PARAM_PEER_EXECUTION_ID = "Peer_Execution_Id";

    private volatile Double receivedValue;
    private volatile Long peerExecutionId;

    void setReceivedValue(final Double value) {
        this.receivedValue = value;
    }

    void setPeerExecutionId(final Long executionId) {
        this.peerExecutionId = executionId;
    }

    @Override
    public void initialRegistrations(MCRegistration registration) {
        registration.setMode(RegistrationMode.DONT_UPDATE_IF_EXISTS);

        ParameterDefinitionList params = new ParameterDefinitionList();
        params.add(new ParameterDefinition(new Identifier(PARAM_RECEIVED_VALUE),
                "The last value received from the other app.",
                AttributeType.DOUBLE, "unit", false, new Duration(2), null, false));
        params.add(new ParameterDefinition(new Identifier(PARAM_PEER_EXECUTION_ID),
                "The execution id of the action launched on the other app.",
                AttributeType.LONG, "", false, new Duration(2), null, false));
        registration.registerParameters(params);
    }

    @Override
    public Attribute onGetValue(Identifier identifier) {
        if (identifier == null || identifier.getValue() == null) {
            return null;
        }
        switch (identifier.getValue()) {
            case PARAM_RECEIVED_VALUE:
                return (Attribute) Attribute.javaType2Attribute(receivedValue);
            case PARAM_PEER_EXECUTION_ID:
                return (Attribute) Attribute.javaType2Attribute(peerExecutionId);
            default:
                return null;
        }
    }

    @Override
    public Boolean onSetValue(IdentifierList identifiers, ParameterRawValueList values) {
        return false; // This app does not support setting parameters.
    }

}
