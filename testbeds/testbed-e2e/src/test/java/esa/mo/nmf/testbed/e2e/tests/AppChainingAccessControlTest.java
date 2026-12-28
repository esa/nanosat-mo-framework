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
package esa.mo.nmf.testbed.e2e.tests;

import esa.mo.nmf.testbed.e2e.AppHarness;
import esa.mo.nmf.testbed.e2e.FilesystemHarness;
import esa.mo.nmf.testbed.e2e.SupervisorHarness;
import java.io.File;
import java.io.IOException;
import java.util.List;
import org.ccsds.moims.mo.mal.structures.Attribute;
import org.ccsds.moims.mo.mc.structures.ParameterValueList;
import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import static esa.mo.nmf.testbed.e2e.tests.SharedOutput.LOGGER;
import static esa.mo.nmf.testbed.e2e.tests.SharedOutput.SEP;

/**
 * App chaining must work while the Supervisor enforces access control: an App
 * finds another one in the Supervisor's Directory, receives its parameter
 * values, and launches an action of it.
 * <p>
 * The Supervisor runs on a copy of the filesystem, set to enforce mode, so that
 * the other tests keep the shared filesystem in audit mode.
 */
public class AppChainingAccessControlTest {

    private static final File FILESYSTEM_COPY =
            new File("target/space-filesystem-chaining/nanosat-mo-framework").getAbsoluteFile();
    private static final long TIMEOUT_MS = 20_000;

    // Names registered by the two Apps, and the value of the peer's parameter.
    // They are string literals because the Apps are nmfpack dependencies, not
    // on the test classpath.
    private static final String PARAM_RECEIVED_VALUE = "Received_Value";
    private static final String PARAM_PEER_EXECUTION_ID = "Peer_Execution_Id";
    private static final Double PEER_VALUE = 42.0;

    private final SupervisorHarness supervisor = new SupervisorHarness();
    private final AppHarness peer = new AppHarness("broken-app-for-testbeds", supervisor);
    private final AppHarness chained = new AppHarness("chaining-app-for-testbeds", supervisor);

    @Before
    public void startSupervisor() throws IOException {
        FilesystemHarness filesystem = new FilesystemHarness(FILESYSTEM_COPY);
        filesystem.setAccessControl("enforce");
        supervisor.setUp(filesystem.getNmfDir());
    }

    @After
    public void stopAll() throws IOException {
        chained.tearDown();
        peer.tearDown();
        supervisor.tearDown();
    }

    @Test
    public void anAppConsumesAnotherAppInEnforceMode() throws Exception {
        LOGGER.info(SEP + "\nRunning: anAppConsumesAnotherAppInEnforceMode()\n" + SEP);
        Assert.assertTrue("The Supervisor must enforce access control, or the test proves nothing",
                supervisor.getProviderLog().stream().anyMatch(l -> l.contains("Access control: enforce")));

        peer.start();
        chained.start();

        // The App launches the action after it received the value, so this comes last
        Object executionId = awaitValue(PARAM_PEER_EXECUTION_ID);
        Assert.assertEquals("The App must receive the parameter value of the other App"
                + chained.getDiagnostics(), PEER_VALUE, valueOf(PARAM_RECEIVED_VALUE));
        Assert.assertTrue("The other App must accept the action launched on it, but the execution id is "
                + executionId + chained.getDiagnostics(),
                executionId instanceof Long && (Long) executionId > 0);
    }

    /** Waits until a parameter of the chained App has a value, and returns it, or null if it got none. */
    private Object awaitValue(final String parameter) throws IOException, InterruptedException {
        long deadline = System.currentTimeMillis() + TIMEOUT_MS;
        Object value = valueOf(parameter);
        while (value == null && System.currentTimeMillis() < deadline) {
            Thread.sleep(200);
            value = valueOf(parameter);
        }
        return value;
    }

    private Object valueOf(final String parameter) throws IOException {
        ParameterValueList values = chained.getParameterValues(List.of(parameter));
        Assert.assertEquals("The parameter must be returned: " + parameter, 1, values.size());
        Attribute raw = values.get(0).getRawValue();
        return raw == null ? null : Attribute.attribute2JavaType(raw);
    }
}
