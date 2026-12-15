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

import esa.mo.helpertools.misc.OSValidator;
import esa.mo.helpertools.misc.ShellCommander;
import esa.mo.mc.impl.interfaces.ActionNotFoundException;
import esa.mo.nmf.MCRegistration;
import esa.mo.nmf.MonitorAndControlNMFAdapter;
import esa.mo.nmf.NMFProvider;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.ccsds.moims.mo.mal.provider.MALInteraction;
import org.ccsds.moims.mo.mal.structures.Attribute;
import org.ccsds.moims.mo.mal.structures.AttributeType;
import org.ccsds.moims.mo.mal.structures.Duration;
import org.ccsds.moims.mo.mal.structures.Identifier;
import org.ccsds.moims.mo.mal.structures.UShort;
import org.ccsds.moims.mo.mc.ExecutionFailedException;
import org.ccsds.moims.mo.mc.structures.ActionDefinition;
import org.ccsds.moims.mo.mc.structures.ActionDefinitionList;
import org.ccsds.moims.mo.mc.structures.ArgumentDefinition;
import org.ccsds.moims.mo.mc.structures.ArgumentDefinitionList;
import org.ccsds.moims.mo.mc.structures.AttributeValueList;
import org.ccsds.moims.mo.mc.structures.ParameterDefinition;
import org.ccsds.moims.mo.mc.structures.ParameterDefinitionList;

/**
 * A default Supervisor MC adapter exposing basic information about the running
 * framework and operating system as read-only parameters, and an action to set
 * the on-board clock. Part of the default MC set that every NMF Supervisor
 * provides, regardless of mission.
 *
 * @author Cesar Coelho
 */
public class SupervisorInfoMCAdapter extends MonitorAndControlNMFAdapter {

    /** Name of the parameter holding the version of the NMF. */
    public static final String PARAM_NMF_VERSION = "nmf.version";
    /** Name of the parameter holding the uptime of the Supervisor, in seconds. */
    public static final String PARAM_NMF_UPTIME = "nmf.uptime";
    /** Name of the parameter holding the version of the operating system. */
    public static final String PARAM_OS_VERSION = "os.version";
    /** Name of the action shifting the on-board clock by a delta. */
    public static final String ACTION_CLOCK_SET_TIME = "clock.set-time-using-delta-milliseconds";

    private static final Logger LOGGER = Logger.getLogger(SupervisorInfoMCAdapter.class.getName());
    private static final String DATE_PATTERN = "dd MMM yyyy HH:mm:ss.SSS";
    private static final String CMD_LINUX_VERSION = "uname -a";
    private static final String CMD_WINDOWS_VERSION = "systeminfo | findstr Version";

    private final ShellCommander shellCommander = new ShellCommander();
    private final OSValidator osValidator = new OSValidator();

    /**
     * Default constructor.
     */
    public SupervisorInfoMCAdapter() {
    }

    @Override
    public void initialRegistrations(MCRegistration registration) {
        registration.setMode(MCRegistration.RegistrationMode.DONT_UPDATE_IF_EXISTS);

        ParameterDefinitionList defs = new ParameterDefinitionList();
        defs.add(new ParameterDefinition(new Identifier(PARAM_NMF_VERSION),
                "The version of the NMF framework.",
                AttributeType.STRING, false, new Duration(0), true));
        defs.add(new ParameterDefinition(new Identifier(PARAM_NMF_UPTIME),
                "The uptime of the Supervisor process, in seconds.",
                AttributeType.DOUBLE, false, new Duration(0), true));
        defs.add(new ParameterDefinition(new Identifier(PARAM_OS_VERSION),
                "The version of the operating system.",
                AttributeType.STRING, false, new Duration(0), true));
        registration.registerParameters(defs);

        ArgumentDefinitionList clockArgs = new ArgumentDefinitionList();
        clockArgs.add(new ArgumentDefinition(new Identifier("delta"), null, AttributeType.LONG, "milliseconds"));
        ActionDefinitionList actionDefs = new ActionDefinitionList();
        actionDefs.add(new ActionDefinition(new Identifier(ACTION_CLOCK_SET_TIME),
                "Sets the clock using a diff between the on-board time and the desired time.",
                new UShort(0), clockArgs));
        registration.registerActions(actionDefs);
    }

    @Override
    public Attribute onGetValue(Identifier identifier) throws IOException {
        if (identifier == null) {
            return null;
        }
        switch (identifier.getValue()) {
            case PARAM_NMF_VERSION: {
                String version = NMFProvider.getVersionNMF();
                return (Attribute) Attribute.javaType2Attribute(version == null ? "unknown" : version);
            }
            case PARAM_NMF_UPTIME: {
                double seconds = ManagementFactory.getRuntimeMXBean().getUptime() / 1000.0;
                return (Attribute) Attribute.javaType2Attribute(seconds);
            }
            case PARAM_OS_VERSION: {
                String cmd = osValidator.isWindows() ? CMD_WINDOWS_VERSION : CMD_LINUX_VERSION;
                return (Attribute) Attribute.javaType2Attribute(shellCommander.runCommandAndGetOutputMessage(cmd));
            }
            default:
                return null;
        }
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

    private static void setTimeUsingDeltaMilliseconds(Long delta) throws ExecutionFailedException {
        if (delta == null) {
            throw new ExecutionFailedException("The delta argument is missing.");
        }
        String dateStr = new SimpleDateFormat(DATE_PATTERN, Locale.US).format(
                new Date(System.currentTimeMillis() + delta)) + " UTC";
        // Both commands need root. Their exit codes are checked so that a Supervisor
        // without the privilege reports the failure instead of a success.
        runClockCommand("The system time could not be set", "date", "-s", dateStr);
        runClockCommand("The system time was set, but the hardware clock could not be updated",
                "hwclock", "--systohc");
    }

    private static void runClockCommand(String failure, String... command) throws ExecutionFailedException {
        int exitCode;
        try {
            exitCode = new ProcessBuilder(command).inheritIO().start().waitFor();
        } catch (IOException ex) {
            LOGGER.log(Level.SEVERE, failure + ".", ex);
            throw new ExecutionFailedException(failure + ": " + ex.getMessage());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new ExecutionFailedException(failure + ": interrupted.");
        }
        if (exitCode != 0) {
            String message = failure + ": '" + command[0] + "' exited with code " + exitCode + ".";
            LOGGER.log(Level.SEVERE, message);
            throw new ExecutionFailedException(message);
        }
    }
}
