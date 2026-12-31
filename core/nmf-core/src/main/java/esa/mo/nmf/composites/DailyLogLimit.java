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
package esa.mo.nmf.composites;

import java.io.OutputStream;
import java.io.PrintStream;
import java.time.LocalDate;
import java.util.function.Supplier;
import java.util.logging.ConsoleHandler;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogManager;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;

/**
 * Limits how much the Supervisor, or an App, writes into its log in a day, so
 * that a flood of messages cannot fill the storage. The Supervisor logs some
 * messages for every caller, whether it has a credential or not, such as the
 * ones that the MAL cannot decode (NMF-2026-021). An App can have a fault that
 * prints the same text again and again.
 * <p>
 * The log is what the process writes to its standard output and its standard
 * error. The limit is there, and not in the loggers, because Java writes some
 * errors directly, such as an exception that nobody catches.
 * <p>
 * Each start begins with a new count, so that a start is always logged.
 */
public final class DailyLogLimit {

    /** The property of the logging configuration that sets the maximum of the Supervisor, in KB. */
    static final String SUPERVISOR_PROPERTY = "esa.mo.nmf.supervisor.maxLogSizePerDayKb";

    /**
     * The property of the logging configuration that sets the maximum of each
     * App, in KB. The Supervisor passes it to the Apps that it starts, as a
     * system property.
     */
    public static final String APPS_PROPERTY = "esa.mo.nmf.apps.maxLogSizePerDayKb";

    /** The maximum if the logging configuration sets none, in KB: 50 MB. */
    static final int DEFAULT_KB = 50 * 1024;

    private static final Logger LOGGER = Logger.getLogger(DailyLogLimit.class.getName());

    private final String property;
    private final int maximumKb;
    private final Supplier<LocalDate> today;

    private LocalDate day;
    /** The bytes that are left of the day; negative once the maximum was reached. */
    private long left;

    private DailyLogLimit(final String property, final String setting) {
        this(property, maximumFrom(property, setting), LocalDate::now);
    }

    DailyLogLimit(final String property, final int maximumKb, final Supplier<LocalDate> today) {
        this.property = property;
        this.maximumKb = maximumKb;
        this.today = today;
    }

    /**
     * Returns the limit of the Supervisor, which the logging configuration sets.
     */
    static DailyLogLimit ofTheSupervisor() {
        return new DailyLogLimit(SUPERVISOR_PROPERTY, LogManager.getLogManager().getProperty(SUPERVISOR_PROPERTY));
    }

    /**
     * Returns the limit of this App: the one that the Supervisor passed to it, or
     * the default if the App was started in another way.
     */
    static DailyLogLimit ofThisApp() {
        return new DailyLogLimit(APPS_PROPERTY, System.getProperty(APPS_PROPERTY));
    }

    /**
     * Returns the maximum of each App, which the logging configuration of the
     * Supervisor sets.
     *
     * @return the maximum, in KB
     */
    public static int maximumOfTheApps() {
        return maximumFrom(APPS_PROPERTY, LogManager.getLogManager().getProperty(APPS_PROPERTY));
    }

    /**
     * Limits what this process writes from now on, with its loggers or directly.
     */
    void install() {
        System.setOut(this.limit(System.out));
        System.setErr(this.limit(System.err));

        // A handler keeps the output that it was created with
        Logger root = Logger.getLogger("");
        for (Handler handler : root.getHandlers()) {
            if (handler.getClass() == ConsoleHandler.class) {
                Handler limited = new ConsoleHandler();
                limited.setLevel(handler.getLevel());
                limited.setFilter(handler.getFilter());
                limited.setFormatter(handler.getFormatter());
                root.addHandler(limited);
                root.removeHandler(handler);
            }
        }
    }

    /**
     * Returns an output that writes to the given one until the maximum of the
     * day is reached. All the outputs of this limit share the maximum.
     *
     * @param output the output to limit
     * @return the limited output
     */
    PrintStream limit(final PrintStream output) {
        return new PrintStream(new OutputStream() {
            @Override
            public void write(final int text) {
                this.write(new byte[]{(byte) text}, 0, 1);
            }

            @Override
            public void write(final byte[] text, final int offset, final int length) {
                DailyLogLimit.this.write(output, text, offset, length);
            }

            @Override
            public void flush() {
                output.flush();
            }
        }, true, output.charset());
    }

    private synchronized void write(final PrintStream output, final byte[] text, final int offset, final int length) {
        LocalDate now = today.get();
        if (!now.equals(day)) {
            day = now;
            left = maximumKb * 1024L;
        }
        if (left < 0) {
            return; // The maximum was reached before
        }

        left -= length;
        if (left < 0) {
            output.print(this.lastLine());
        } else {
            output.write(text, offset, length);
        }
    }

    private String lastLine() {
        LogRecord line = new LogRecord(Level.WARNING, "The log of today has reached its maximum size ("
                + maximumKb + " KB), so nothing more is logged until tomorrow or the next start. "
                + "The maximum is set by " + property + " in etc/logging.properties");
        line.setSourceClassName(DailyLogLimit.class.getName());
        // The text before it can be cut in the middle of a line
        return System.lineSeparator() + new SimpleFormatter().format(line);
    }

    /**
     * Returns the maximum that a setting asks for.
     *
     * @param property the name of the setting
     * @param setting the value of the setting, or null if there is none
     * @return the maximum, in KB; the default if the setting cannot be used
     */
    static int maximumFrom(final String property, final String setting) {
        if (setting == null) {
            return DEFAULT_KB;
        }
        try {
            int maximum = Integer.parseInt(setting.trim());
            if (maximum > 0) {
                return maximum;
            }
        } catch (NumberFormatException ex) {
            // Reported below, as every value that cannot be used
        }
        LOGGER.log(Level.WARNING, "The value of {0} must be a number of KB above 0, but it is ''{1}'': "
                + "the default is used, {2} KB", new Object[]{property, setting, String.valueOf(DEFAULT_KB)});
        return DEFAULT_KB;
    }
}
