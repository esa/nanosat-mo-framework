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
package esa.mo.nmf.testbed.examples;

import esa.mo.nmf.testbed.e2e.AppHarness;
import esa.mo.nmf.testbed.e2e.SupervisorHarness;
import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.List;
import org.ccsds.moims.mo.mal.structures.Attribute;
import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

/**
 * A parameter value that ground set must still be there after the App starts
 * again, also when the parameter is reported periodically.
 * <p>
 * The reporting is part of the saved configuration. If it starts before the App
 * registered its parameters, it archives a report without a value, and the App
 * then restores that one instead of the value that ground set.
 */
public class ParameterRestoreTest {

    private static final int SUPERVISOR_TIMEOUT_S = 60;
    private static final long STOP_TIMEOUT_MS = 20_000;
    private static final String PARAMETER = "camera.gain.r";
    private static final float DEFAULT_VALUE = 1.0f;
    private static final float NEW_VALUE = 2.5f;

    private final SupervisorHarness supervisor = new SupervisorHarness();
    private final AppHarness app = new AppHarness("payloads-test", supervisor);

    @Before
    public void startSupervisor() throws IOException {
        supervisor.start(new File(System.getProperty(SupervisorHarness.PROP_FILESYSTEM)),
                Collections.emptyMap(), SUPERVISOR_TIMEOUT_S);
        supervisor.presentGroundCredential();
    }

    @After
    public void stopAll() throws IOException {
        app.tearDown();
        supervisor.tearDown();
    }

    @Test
    public void aReportedParameterKeepsItsValueWhenTheAppStartsAgain() throws Exception {
        app.start();
        app.setParameterValue(PARAMETER, NEW_VALUE);
        app.enableParameterReporting(PARAMETER, true);
        Assert.assertEquals("The value must be set", NEW_VALUE, value());
        Assert.assertTrue("The App must stop", app.stop(STOP_TIMEOUT_MS));
        Assert.assertTrue("The App must be gone", app.waitProcessGone(STOP_TIMEOUT_MS));

        app.start();
        try {
            Assert.assertEquals("The value that ground set must be restored" + app.getDiagnostics(),
                    NEW_VALUE, value());
        } finally {
            // The App keeps its archive between runs of the testbed
            app.enableParameterReporting(PARAMETER, false);
            app.setParameterValue(PARAMETER, DEFAULT_VALUE);
        }
    }

    private Object value() throws IOException {
        Attribute raw = app.getParameterValues(List.of(PARAMETER)).get(0).getRawValue();
        return raw == null ? null : Attribute.attribute2JavaType(raw);
    }
}
