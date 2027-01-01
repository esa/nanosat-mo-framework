/* ----------------------------------------------------------------------------
 * Copyright (C) 2027      European Space Agency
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
package esa.mo.sm.testbed.tests;

import esa.mo.nmf.groundmoproxy.GroundHeartbeatAdapter;
import esa.mo.nmf.groundmoproxy.GroundMOProxy;
import esa.mo.sm.impl.consumer.HeartbeatConsumerServiceImpl;
import esa.mo.sm.impl.provider.HeartbeatProviderServiceImpl;
import java.util.Arrays;
import java.util.logging.Logger;
import org.ccsds.moims.mo.mal.helpertools.connections.ConnectionProvider;
import org.ccsds.moims.mo.mal.helpertools.connections.SingleConnectionDetails;
import org.ccsds.moims.mo.sm.heartbeat.HeartbeatServiceInfo;
import org.junit.Assert;
import org.junit.Test;

/**
 * Tests the adapter with which the Ground MO Proxy follows the heartbeat of the
 * spacecraft.
 */
public class GroundHeartbeatAdapterTest {

    private static final Logger LOGGER = Logger.getLogger(GroundHeartbeatAdapterTest.class.getName());

    /**
     * The proxy replaces its adapter each time that it loses the spacecraft and
     * reaches it again, so nothing may be left of the one before.
     */
    @Test
    public void testAStoppedAdapterLeavesNoThread() throws Exception {
        LOGGER.info("Running: testAStoppedAdapterLeavesNoThread()");
        GroundMOProxy proxy = new GroundMOProxy() {
            @Override
            public void additionalHandling() {
                // Nothing to do
            }
        };
        HeartbeatProviderServiceImpl provider = new HeartbeatProviderServiceImpl();
        provider.init();
        SingleConnectionDetails details = ConnectionProvider.getGlobalProvidersDetailsPrimary()
                .get(HeartbeatServiceInfo.HEARTBEAT_SERVICE_NAME.toString());
        HeartbeatConsumerServiceImpl heartbeat = new HeartbeatConsumerServiceImpl(details, null);
        try {
            long threads = periodicThreads();
            for (int i = 0; i < 10; i++) {
                GroundHeartbeatAdapter adapter = new GroundHeartbeatAdapter(heartbeat, proxy);
                Assert.assertEquals("An adapter has one thread, which checks when the last beat came",
                        threads + 1, periodicThreadsAfterwards(threads + 1));
                adapter.stop();
                Assert.assertEquals("The thread of an adapter must end with it",
                        threads, periodicThreadsAfterwards(threads));
            }
        } finally {
            heartbeat.closeConnection();
            provider.close();
        }
    }

    /** The threads that run a periodic task, or wait until it is due. */
    private static long periodicThreads() {
        return Thread.getAllStackTraces().values().stream()
                .filter(stack -> Arrays.stream(stack).anyMatch(call -> call.getClassName()
                        .startsWith("java.util.concurrent.ScheduledThreadPoolExecutor")))
                .count();
    }

    /** Gives the threads some time to start, or to end, and returns how many there are. */
    private static long periodicThreadsAfterwards(final long expected) throws InterruptedException {
        for (int i = 0; i < 100 && periodicThreads() != expected; i++) {
            Thread.sleep(20);
        }
        return periodicThreads();
    }
}
