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

import esa.mo.mc.impl.interfaces.ActionNotFoundException;
import esa.mo.nmf.MCRegistration;
import esa.mo.nmf.MonitorAndControlNMFAdapter;
import esa.mo.nmf.environment.Deployment;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.ccsds.moims.mo.mal.provider.MALInteraction;
import org.ccsds.moims.mo.mal.structures.Attribute;
import org.ccsds.moims.mo.mal.structures.AttributeType;
import org.ccsds.moims.mo.mal.structures.Identifier;
import org.ccsds.moims.mo.mal.structures.UShort;
import org.ccsds.moims.mo.mc.ExecutionFailedException;
import org.ccsds.moims.mo.mc.structures.ActionDefinition;
import org.ccsds.moims.mo.mc.structures.ActionDefinitionList;
import org.ccsds.moims.mo.mc.structures.ArgumentDefinition;
import org.ccsds.moims.mo.mc.structures.ArgumentDefinitionList;
import org.ccsds.moims.mo.mc.structures.AttributeValueList;

/**
 * A default Supervisor MC adapter with the action that sets the on-board
 * clock. Part of the default MC set that every NMF Supervisor provides.
 * <p>
 * The action is registered only when the mission provides the executable
 * {@code drivers/set-clock}, which receives the delta in milliseconds as its
 * only argument, so that no Supervisor offers an action it cannot perform. Its
 * exit codes are {@value #EXIT_CLOCK_SET} (done), {@value #EXIT_BAD_ARGUMENT}
 * (bad argument), {@value #EXIT_SYSTEM_TIME_NOT_SET} (system time not set) and
 * {@value #EXIT_HARDWARE_CLOCK_NOT_SET} (system time set, but not the hardware
 * clock).
 */
public class ClockMCAdapter extends MonitorAndControlNMFAdapter {

    /** Name of the action shifting the on-board clock by a delta. */
    public static final String ACTION_CLOCK_SET_TIME = "clock.set-time-using-delta-milliseconds";
    /** Name of the executable in the drivers directory that sets the clock. */
    public static final String SET_CLOCK_EXECUTABLE = "set-clock";
    /** Exit code of {@code set-clock}: the clock was set. */
    public static final int EXIT_CLOCK_SET = 0;
    /** Exit code of {@code set-clock}: the argument is not a valid delta. */
    public static final int EXIT_BAD_ARGUMENT = 1;
    /** Exit code of {@code set-clock}: the system time could not be set. */
    public static final int EXIT_SYSTEM_TIME_NOT_SET = 2;
    /** Exit code of {@code set-clock}: the system time was set, but not the hardware clock. */
    public static final int EXIT_HARDWARE_CLOCK_NOT_SET = 3;

    private static final Logger LOGGER = Logger.getLogger(ClockMCAdapter.class.getName());
    private static final long SET_CLOCK_TIMEOUT_SECONDS = 30;

    private final File setClock;
    private final long setClockTimeoutSeconds;

    /**
     * Default constructor. The clock is set with {@code set-clock} in the
     * drivers directory of the NMF.
     */
    public ClockMCAdapter() {
        this(new File(Deployment.getDriversDir(), SET_CLOCK_EXECUTABLE), SET_CLOCK_TIMEOUT_SECONDS);
    }

    /**
     * Creates the adapter with the executable that sets the clock.
     *
     * @param setClock the executable that sets the clock
     * @param setClockTimeoutSeconds the time after which the executable is killed
     */
    ClockMCAdapter(File setClock, long setClockTimeoutSeconds) {
        this.setClock = setClock;
        this.setClockTimeoutSeconds = setClockTimeoutSeconds;
    }

    private boolean canSetClock() {
        return setClock.isFile() && setClock.canExecute();
    }

    @Override
    public void initialRegistrations(MCRegistration registration) {
        registration.setMode(MCRegistration.RegistrationMode.DONT_UPDATE_IF_EXISTS);

        if (!canSetClock()) {
            LOGGER.log(Level.INFO, "The action {0} is not available: {1} is not an executable file.",
                    new Object[]{ACTION_CLOCK_SET_TIME, setClock.getAbsolutePath()});
            return;
        }

        ArgumentDefinitionList clockArgs = new ArgumentDefinitionList();
        clockArgs.add(new ArgumentDefinition(new Identifier("delta"), null, AttributeType.LONG, "milliseconds"));
        ActionDefinitionList actionDefs = new ActionDefinitionList();
        actionDefs.add(new ActionDefinition(new Identifier(ACTION_CLOCK_SET_TIME),
                "Sets the clock using a diff between the on-board time and the desired time.",
                new UShort(0), clockArgs));
        registration.registerActions(actionDefs);
    }

    @Override
    public Attribute onGetValue(Identifier identifier) {
        return null; // The adapter has no parameters
    }

    @Override
    public void actionArrived(Identifier name, AttributeValueList attributeValues,
            Long executionId, MALInteraction interaction)
            throws ExecutionFailedException, ActionNotFoundException {
        if (name != null && ACTION_CLOCK_SET_TIME.equals(name.getValue())) {
            setTimeUsingDeltaMilliseconds((Long) Attribute.attribute2JavaType(attributeValues.get(0).getValue()));
            return;
        }
        throw new ActionNotFoundException(name == null ? null : name.getValue());
    }

    private void setTimeUsingDeltaMilliseconds(Long delta) throws ExecutionFailedException {
        if (delta == null) {
            throw new ExecutionFailedException("The delta argument is missing.");
        }
        if (!canSetClock()) {
            throw new ExecutionFailedException("The clock cannot be set: "
                    + setClock.getAbsolutePath() + " is not an executable file.");
        }

        Process process;
        try {
            process = new ProcessBuilder(setClock.getAbsolutePath(), Long.toString(delta))
                    .redirectErrorStream(true).start();
        } catch (IOException ex) {
            // Unexpected, as the helper was found executable: logged with its stack trace,
            // which the reason sent to ground does not carry
            LOGGER.log(Level.SEVERE, "The clock could not be set.", ex);
            throw new ExecutionFailedException("The clock could not be set: " + AdapterErrors.reasonOf(ex));
        }
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        Thread reader = new Thread(() -> copy(process.getInputStream(), output), "set-clock output");
        reader.setDaemon(true);
        reader.start();

        int exitCode;
        try {
            if (!process.waitFor(setClockTimeoutSeconds, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                // Thrown on to the Action service, which reports it to ground: not logged here
                throw new ExecutionFailedException("The clock could not be set: " + SET_CLOCK_EXECUTABLE
                        + " did not finish within " + setClockTimeoutSeconds + " seconds.");
            }
            exitCode = process.exitValue();
            reader.join(TimeUnit.SECONDS.toMillis(1));
        } catch (InterruptedException ex) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new ExecutionFailedException("The clock could not be set: interrupted.");
        }

        if (exitCode == EXIT_CLOCK_SET) {
            LOGGER.log(Level.INFO, "The clock was shifted by {0} ms.", delta);
            return;
        }
        String failure;
        switch (exitCode) {
            case EXIT_BAD_ARGUMENT:
                failure = "The clock could not be set: the delta was refused";
                break;
            case EXIT_SYSTEM_TIME_NOT_SET:
                failure = "The system time could not be set";
                break;
            case EXIT_HARDWARE_CLOCK_NOT_SET:
                failure = "The system time was set, but the hardware clock could not be updated";
                break;
            default:
                failure = "The clock could not be set: " + SET_CLOCK_EXECUTABLE
                        + " exited with code " + exitCode;
                break;
        }
        String details;
        synchronized (output) {
            details = new String(output.toByteArray(), StandardCharsets.UTF_8).trim();
        }
        // Thrown on to the Action service, which reports it to ground: not logged here
        throw new ExecutionFailedException(details.isEmpty() ? failure + "." : failure + ": " + details);
    }

    private static void copy(InputStream in, ByteArrayOutputStream out) {
        byte[] buffer = new byte[1024];
        try (InputStream input = in) {
            int n;
            while ((n = input.read(buffer)) != -1) {
                synchronized (out) {
                    // Keep the first lines only: they are for the failure message
                    if (out.size() < 4096) {
                        out.write(buffer, 0, Math.min(n, 4096 - out.size()));
                    }
                }
            }
        } catch (IOException ex) {
            // The process ended: what was read is enough
        }
    }
}
