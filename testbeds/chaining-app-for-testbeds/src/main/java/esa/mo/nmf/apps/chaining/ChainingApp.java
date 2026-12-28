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

import esa.mo.nmf.NMFException;
import esa.mo.nmf.composites.NanoSatMOConnectorImpl;
import esa.mo.nmf.composites.SimpleDataReceivedListener;
import esa.mo.nmf.composites.SpaceMOAdapterImpl;
import java.io.Serializable;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.ccsds.moims.mo.mal.structures.URI;

/**
 * An NMF app that is chained to another one, used only by the testbeds. It
 * finds its peer, the {@code broken-app-for-testbeds}, by name in the
 * Supervisor's Directory, subscribes to a parameter of it, and launches an
 * action of it once the first value arrives. What it got from its peer is read
 * through its own parameters (see {@link ChainingMCAdapter}).
 */
public class ChainingApp {

    private static final Logger LOGGER = Logger.getLogger(ChainingApp.class.getName());

    private static final String PEER_APP = "broken-app-for-testbeds";
    private static final String PEER_PARAMETER = "Healthy_Parameter";
    private static final String PEER_ACTION = "Healthy_Action";
    private static final long VALUE_TIMEOUT_SECONDS = 30;

    /**
     * Main command line entry point.
     *
     * @param args the command line arguments.
     * @throws Exception if there is an error during initialisation.
     */
    public static void main(final String[] args) throws Exception {
        NanoSatMOConnectorImpl connector = new NanoSatMOConnectorImpl();
        ChainingMCAdapter adapter = new ChainingMCAdapter();
        connector.init(adapter);

        URI directory = connector.readCentralDirectoryServiceURI();
        if (directory == null) {
            LOGGER.log(Level.WARNING, "There is no Supervisor, so no other app can be found.");
            return;
        }
        chainTo(SpaceMOAdapterImpl.forNMFApp(directory, PEER_APP), adapter);
    }

    private static void chainTo(final SpaceMOAdapterImpl peer, final ChainingMCAdapter adapter)
            throws NMFException, InterruptedException {
        CountDownLatch received = new CountDownLatch(1);
        peer.addDataReceivedListener(new SimpleDataReceivedListener() {
            @Override
            public void onDataReceived(String parameterName, Serializable data) {
                if (PEER_PARAMETER.equals(parameterName) && data instanceof Double) {
                    adapter.setReceivedValue((Double) data);
                    received.countDown();
                }
            }
        });
        peer.toggleParametersGeneration(List.of(PEER_PARAMETER), true);

        if (!received.await(VALUE_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
            LOGGER.log(Level.SEVERE, "No value of {0} was received from {1}.",
                    new Object[]{PEER_PARAMETER, PEER_APP});
            return;
        }
        adapter.setPeerExecutionId(peer.launchAction(PEER_ACTION, new Serializable[0]));
        peer.toggleParametersGeneration(List.of(PEER_PARAMETER), false);
    }

}
