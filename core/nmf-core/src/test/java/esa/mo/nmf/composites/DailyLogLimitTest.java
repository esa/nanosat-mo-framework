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

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.time.LocalDate;
import java.util.List;
import java.util.logging.ConsoleHandler;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;
import java.util.regex.Pattern;
import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

/**
 * What the Supervisor (NMF-2026-021), or an App, writes into its log in a day has
 * a maximum size. The log is all that the process writes: the messages of the
 * loggers, and what Java itself writes.
 */
public class DailyLogLimitTest {

    private static final String PROPERTY = DailyLogLimit.APPS_PROPERTY;
    private static final int MAXIMUM_KB = 10;
    /** For the line that says that the maximum is reached. */
    private static final int MARGIN = 500;
    private static final String REACHED = "has reached its maximum size (" + MAXIMUM_KB + " KB)";

    private final PrintStream standardOutput = System.out;
    private final PrintStream standardError = System.err;
    private final Logger rootLogger = Logger.getLogger("");
    private final Handler[] handlers = rootLogger.getHandlers();

    private final ByteArrayOutputStream log = new ByteArrayOutputStream();
    private final PrintStream console = new PrintStream(log, true);
    private LocalDate today = LocalDate.of(2026, 12, 31);
    private final DailyLogLimit limit = new DailyLogLimit(PROPERTY, MAXIMUM_KB, () -> today);

    /** So that only the handlers of a test write into its log. */
    @Before
    public void removeTheHandlers() {
        this.setHandlers();
    }

    @After
    public void clearTheMaximumOfThisApp() {
        System.clearProperty(PROPERTY);
    }

    @After
    public void restoreTheOutputs() {
        System.setOut(standardOutput);
        System.setErr(standardError);
        this.setHandlers(handlers);
    }

    private void setHandlers(final Handler... newHandlers) {
        for (Handler handler : rootLogger.getHandlers()) {
            rootLogger.removeHandler(handler);
        }
        for (Handler handler : newHandlers) {
            rootLogger.addHandler(handler);
        }
    }

    @Test
    public void aShortLogIsWrittenAsItIs() {
        PrintStream limited = limit.limit(console);
        limited.println("The first message: \u03b1\u03b2\u03b3");
        limited.print("The second ");
        limited.write('m');
        limited.println("essage");
        Assert.assertEquals("The first message: \u03b1\u03b2\u03b3" + System.lineSeparator()
                + "The second message" + System.lineSeparator(), log.toString());
    }

    @Test
    public void theLogOfADayHasAMaximumSize() {
        writeMessages(limit.limit(console), 1_000);
        String text = log.toString();
        Assert.assertTrue("The messages until the maximum are kept: " + text.length() + " bytes",
                text.startsWith("Message 0 ") && text.length() > MAXIMUM_KB * 1024 - MARGIN);
        assertLimited(1);
        Assert.assertTrue("The last line must say why there is nothing more, but it is: " + lastLine(),
                lastLine().contains(REACHED));
    }

    @Test
    public void aLongTextIsCut() {
        limit.limit(console).println("x".repeat(1_000_000));
        assertLimited(1);
        List<String> lines = log.toString().lines().toList();
        Assert.assertTrue("The cut text must end its line", lines.get(0).matches("x+"));
        Assert.assertTrue("The last line must say why there is nothing more, but it is: " + lastLine(),
                lastLine().contains(REACHED));
    }

    @Test
    public void bothOutputsShareTheMaximum() {
        PrintStream output = limit.limit(console);
        PrintStream error = limit.limit(console);
        for (int i = 0; i < 100; i++) {
            writeMessages(output, 10);
            writeMessages(error, 10);
        }
        assertLimited(1);
    }

    @Test
    public void theNextDayIsLoggedAgain() {
        PrintStream limited = limit.limit(console);
        writeMessages(limited, 1_000);
        today = today.plusDays(1);
        limited.println("The first message of the next day");
        Assert.assertEquals("The first message of the next day", lastLine());

        writeMessages(limited, 1_000);
        assertLimited(2);
    }

    @Test
    public void theLoggersAndJavaItselfAreLimited() throws Exception {
        System.setOut(console);
        System.setErr(console);
        // This handler exists before the limit, and keeps the output that it was created with
        this.setHandlers(new ConsoleHandler());
        limit.install();

        Logger logger = Logger.getLogger(DailyLogLimitTest.class.getName());
        for (int i = 0; i < 100; i++) {
            logger.log(Level.WARNING, "A message that anybody can cause, number {0}", i);
        }
        Assert.assertTrue("The loggers must still write into the log", log.toString().contains("number 7"));
        assertLimited(1);

        int size = log.size();
        Thread thread = new Thread(() -> {
            throw new IllegalStateException("Nobody catches this");
        });
        thread.start();
        thread.join();
        Assert.assertEquals("An exception that nobody catches", size, log.size());
        System.out.println("Printed without a logger");
        Assert.assertEquals("A text on the standard output", size, log.size());
    }

    @Test
    public void theSettingsOfAHandlerAreKept() {
        System.setErr(console);
        ConsoleHandler handler = new ConsoleHandler();
        handler.setLevel(Level.WARNING);
        handler.setFilter(record -> !record.getMessage().contains("not this one"));
        handler.setFormatter(new SimpleFormatter() {
            @Override
            public String format(LogRecord record) {
                return "MISSION: " + record.getMessage() + "\n";
            }
        });
        this.setHandlers(handler);
        limit.install();

        Logger logger = Logger.getLogger(DailyLogLimitTest.class.getName());
        logger.info("An information");
        logger.warning("A warning, but not this one");
        logger.warning("A warning");
        Assert.assertEquals("MISSION: A warning\n", log.toString());
    }

    @Test
    public void theMaximumIsANumberOfKilobytes() {
        Assert.assertEquals("Without the setting", DailyLogLimit.DEFAULT_KB, DailyLogLimit.maximumFrom(PROPERTY, null));
        Assert.assertEquals(200, DailyLogLimit.maximumFrom(PROPERTY, "200"));
        Assert.assertEquals(200, DailyLogLimit.maximumFrom(PROPERTY, " 200 "));
        for (String wrong : new String[]{"", "50 MB", "0", "-1", "99999999999"}) {
            Assert.assertEquals("The setting '" + wrong + "' cannot be used",
                    DailyLogLimit.DEFAULT_KB, DailyLogLimit.maximumFrom(PROPERTY, wrong));
        }
    }

    @Test
    public void anAppHasTheMaximumThatTheSupervisorPassedToIt() {
        System.setProperty(PROPERTY, String.valueOf(MAXIMUM_KB));
        writeMessages(DailyLogLimit.ofThisApp().limit(console), 1_000);
        assertLimited(1);
        Assert.assertTrue("The last line must name the setting of the Apps, but it is: " + lastLine(),
                lastLine().contains(PROPERTY + " in etc/logging.properties"));
    }

    @Test
    public void anAppWithoutASupervisorHasTheDefault() {
        PrintStream limited = DailyLogLimit.ofThisApp().limit(console);
        String megabyte = "x".repeat(1024 * 1024 - 1) + "\n";
        for (int i = 0; i < 50; i++) {
            limited.print(megabyte);
        }
        Assert.assertEquals("50 MB fit into the log of a day", 50 * 1024 * 1024, log.size());

        limited.println("One more");
        Assert.assertTrue("The last line must say why there is nothing more, but it is: " + lastLine(),
                lastLine().contains("has reached its maximum size (51200 KB)"));
    }

    private void assertLimited(final int days) {
        int size = log.size();
        Assert.assertTrue("The log of " + days + " day(s) has " + size + " bytes",
                size <= days * (MAXIMUM_KB * 1024 + MARGIN));
        Assert.assertEquals("The log must say once in a day that it reached the maximum",
                days, log.toString().split(Pattern.quote(REACHED), -1).length - 1);
    }

    private String lastLine() {
        List<String> lines = log.toString().lines().toList();
        return lines.get(lines.size() - 1);
    }

    private static void writeMessages(final PrintStream output, final int messages) {
        for (int i = 0; i < messages; i++) {
            output.println("Message " + i + " that a caller without a credential can cause");
        }
    }
}
