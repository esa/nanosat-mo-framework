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
package esa.mo.nmf.mcadapters;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.ccsds.moims.mo.mal.structures.Attribute;
import org.ccsds.moims.mo.mal.structures.Identifier;
import org.ccsds.moims.mo.mc.ExecutionFailedException;
import org.ccsds.moims.mo.mc.structures.AttributeValue;
import org.ccsds.moims.mo.mc.structures.AttributeValueList;
import org.junit.Assert;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * Tests the clock adapter against a fake
 * {@code drivers/set-clock}, so that the clock of the machine is never touched.
 */
public class ClockMCAdapterTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private File setClock;
    private File arguments;

    @Before
    public void setUp() throws Exception {
        Assume.assumeTrue("The fake set-clock is a shell script", new File("/bin/sh").canExecute());
        setClock = new File(tmp.getRoot(), ClockMCAdapter.SET_CLOCK_EXECUTABLE);
        arguments = new File(tmp.getRoot(), "arguments");
    }

    /** Writes a fake set-clock that records its arguments, then runs the given commands. */
    private void fakeSetClock(String commands) throws Exception {
        Files.write(setClock.toPath(), ("#!/bin/sh\n"
                + "echo \"$@\" > '" + arguments.getAbsolutePath() + "'\n"
                + commands + "\n").getBytes(StandardCharsets.UTF_8));
        Assert.assertTrue(setClock.setExecutable(true));
    }

    private ClockMCAdapter adapter(long timeoutSeconds) {
        return new ClockMCAdapter(setClock, timeoutSeconds);
    }

    private static void setClock(ClockMCAdapter adapter, long delta) throws Exception {
        AttributeValueList values = new AttributeValueList();
        values.add(new AttributeValue((Attribute) Attribute.javaType2Attribute(delta)));
        adapter.actionArrived(new Identifier(ClockMCAdapter.ACTION_CLOCK_SET_TIME), values, 1L, null);
    }

    private static String failureOf(ClockMCAdapter adapter, long delta) throws Exception {
        try {
            setClock(adapter, delta);
        } catch (ExecutionFailedException ex) {
            return String.valueOf(ex.getExtraInformation());
        }
        Assert.fail("Setting the clock must fail");
        return null;
    }

    @Test
    public void withoutSetClockTheActionIsNotRegistered() {
        FakePlatform.Registration registration = new FakePlatform.Registration();
        adapter(5).initialRegistrations(registration);

        Assert.assertTrue("The clock adapter has no parameters", registration.parameters.isEmpty());
        Assert.assertTrue("Without set-clock, the clock action must not be offered", registration.actions.isEmpty());
    }

    @Test
    public void aSetClockThatIsNotExecutableIsIgnored() throws Exception {
        fakeSetClock("exit 0");
        Assert.assertTrue(setClock.setExecutable(false));
        FakePlatform.Registration registration = new FakePlatform.Registration();
        adapter(5).initialRegistrations(registration);

        Assert.assertTrue(registration.actions.isEmpty());
    }

    @Test
    public void withSetClockTheActionIsRegisteredAndPassesTheDelta() throws Exception {
        fakeSetClock("exit 0");
        ClockMCAdapter adapter = adapter(5);
        FakePlatform.Registration registration = new FakePlatform.Registration();
        adapter.initialRegistrations(registration);
        Assert.assertTrue(registration.actions.containsKey(ClockMCAdapter.ACTION_CLOCK_SET_TIME));

        setClock(adapter, -1500L);

        String passed = new String(Files.readAllBytes(arguments.toPath()), StandardCharsets.UTF_8).trim();
        Assert.assertEquals("set-clock must get the delta as its only argument", "-1500", passed);
    }

    @Test
    public void aHardwareClockFailureIsReportedWithTheOutput() throws Exception {
        fakeSetClock("echo 'no RTC answer' >&2; exit " + ClockMCAdapter.EXIT_HARDWARE_CLOCK_NOT_SET);

        String message = failureOf(adapter(5), 10L);

        Assert.assertTrue(message, message.startsWith(
                "The system time was set, but the hardware clock could not be updated"));
        Assert.assertTrue("The output of set-clock must be in the failure: " + message,
                message.contains("no RTC answer"));
    }

    @Test
    public void eachExitCodeHasItsOwnFailure() throws Exception {
        fakeSetClock("exit " + ClockMCAdapter.EXIT_BAD_ARGUMENT);
        Assert.assertTrue(failureOf(adapter(5), 1L).contains("the delta was refused"));

        fakeSetClock("exit " + ClockMCAdapter.EXIT_SYSTEM_TIME_NOT_SET);
        Assert.assertTrue(failureOf(adapter(5), 1L).startsWith("The system time could not be set"));

        fakeSetClock("exit 42");
        Assert.assertTrue(failureOf(adapter(5), 1L).contains("exited with code 42"));
    }

    @Test
    public void aSetClockThatHangsIsKilled() throws Exception {
        fakeSetClock("exec sleep 30");

        long start = System.nanoTime();
        String message = failureOf(adapter(1), 1L);
        long seconds = (System.nanoTime() - start) / 1_000_000_000L;

        Assert.assertTrue(message, message.contains("did not finish within 1 seconds"));
        Assert.assertTrue("The action must not wait for set-clock beyond the timeout", seconds < 10);
    }
}
