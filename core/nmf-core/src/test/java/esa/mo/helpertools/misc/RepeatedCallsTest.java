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
package esa.mo.helpertools.misc;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;
import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

/**
 * Holds that only the first call of each kind in a minute is to be logged, and
 * that the log then says how many more there were.
 */
public class RepeatedCallsTest {

    private static final Logger LOGGER = Logger.getLogger(RepeatedCalls.class.getName());

    private final List<Runnable> afterAMinute = new ArrayList<>();
    private final RepeatedCalls calls = new RepeatedCalls(afterAMinute::add);
    private final List<String> logged = new ArrayList<>();
    private final Handler log = new Handler() {
        @Override
        public void publish(final LogRecord entry) {
            logged.add(entry.getLevel() + ": " + new SimpleFormatter().formatMessage(entry));
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() {
        }
    };

    @Before
    public void readTheLog() {
        LOGGER.addHandler(log);
    }

    @After
    public void stopReadingTheLog() {
        LOGGER.removeHandler(log);
    }

    @Test
    public void onlyTheFirstCallOfAKindIsLogged() {
        Assert.assertTrue(calls.add("add", "call 1"));
        Assert.assertTrue("Another kind has its own first call", calls.add("remove", "call 2"));
        Assert.assertFalse(calls.add("add", "call 3"));
        Assert.assertFalse(calls.add("remove", "call 4"));
    }

    @Test
    public void theNumberOfTheOthersIsLoggedWhenTheMinuteEnds() {
        calls.add("add", "Refused: call 1 of {0}");
        calls.add("remove", "call 2");
        calls.add("lookup", "call 3");
        for (int i = 0; i < 12; i++) {
            calls.add("add", "call " + (4 + i));
        }
        calls.add("remove", "call 16");
        Assert.assertEquals("Nothing is logged before the minute ends", Collections.emptyList(), logged);
        Assert.assertEquals("One timer for all kinds of calls", 1, afterAMinute.size());

        afterAMinute.remove(0).run();
        Assert.assertEquals(List.of(
                "WARNING: 12 more call(s) like this one in the last minute: Refused: call 1 of {0}",
                "WARNING: 1 more call(s) like this one in the last minute: call 2"), logged);
    }

    @Test
    public void theNextMinuteStartsAgain() {
        calls.add("add", "call 1");
        calls.add("add", "call 2");
        afterAMinute.remove(0).run();
        logged.clear();

        Assert.assertTrue("The call is a first one again", calls.add("add", "call 3"));
        Assert.assertEquals("The minute starts with a call", 1, afterAMinute.size());
        afterAMinute.remove(0).run();
        Assert.assertEquals("There was only one call", Collections.emptyList(), logged);
    }

    @Test
    public void aTextOfTheCallerIsShortAndOnOneLine() {
        Assert.assertEquals("maltcp://10.0.0.2:1025/caller",
                RepeatedCalls.loggable("maltcp://10.0.0.2:1025/caller"));
        Assert.assertEquals("x".repeat(200) + "...", RepeatedCalls.loggable("x".repeat(1_000_000)));
        // Line breaks, and commands of a terminal: delete the line, and write from right to left
        Assert.assertEquals("a??b???[2Kc?d", RepeatedCalls.loggable("a\r\nb\u0085\u2028\u001b[2Kc\u202ed"));
    }
}
