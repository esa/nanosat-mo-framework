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
package esa.mo.sm.impl.provider;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.io.StringReader;
import java.nio.charset.Charset;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import org.junit.Assert;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;

/**
 * What a process prints is kept until it is passed on, but never so much of it
 * that it fills the memory, and the process never waits for good.
 */
public class ProcessOutputTest {

    private static final long A_LONG_TIME_MS = 60_000;

    /** Without the end of a wait, a test would not end. */
    @Rule
    public final Timeout timeout = new Timeout(20, TimeUnit.SECONDS);

    @Test
    public void theLinesAreTheOnesOfABufferedReader() throws Exception {
        for (String text : new String[]{"", "one\n", "one\ntwo\n", "one\r\ntwo\r\n", "10%\r20%\r", "\n\n\r\n\r\r\n",
            "one\n\rtwo", "the last line has no end", "\u03b1\u03b2\u03b3 \ud83d\udef0\n"}) {
            StringBuilder expected = new StringBuilder();
            BufferedReader reader = new BufferedReader(new StringReader(text));
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                expected.append(line).append('\n');
            }
            ProcessOutput output = outputOf(text, A_LONG_TIME_MS);
            output.read();
            Assert.assertEquals(expected.toString(), output.take());
            Assert.assertEquals("The text is passed on once", "", output.take());
        }
    }

    /** The CLI and the CTT look for the address of the App in what is passed on. */
    @Test
    public void aLineIsNotPassedOnBeforeItsEnd() throws Exception {
        PipedOutputStream process = new PipedOutputStream();
        ProcessOutput output = new ProcessOutput(new PipedInputStream(process), 1L, A_LONG_TIME_MS);
        Thread reading = startToRead(output);
        process.write("A line\nThe first half".getBytes(Charset.defaultCharset()));
        process.flush();
        Assert.assertEquals("A line\n", takeSome(output));
        process.write(" and the second\n".getBytes(Charset.defaultCharset()));
        process.flush();
        Assert.assertEquals("The first half and the second\n", takeSome(output));
        process.close();
        reading.join();
    }

    @Test
    public void aLongLineStaysOneLine() throws Exception {
        for (int length : new int[]{ProcessOutput.MAX_LINE - 1, ProcessOutput.MAX_LINE, ProcessOutput.MAX_LINE + 1,
            5 * ProcessOutput.MAX_LINE}) {
            String text = "before\n" + "x".repeat(length) + "\r\nafter\n";
            ProcessOutput output = outputOf(text, A_LONG_TIME_MS);
            output.read();
            Assert.assertEquals(text.replace("\r", ""), output.take());
        }
    }

    @Test
    public void aLineThatNeverEndsDoesNotFillTheMemory() throws Exception {
        EndlessLine line = new EndlessLine();
        ProcessOutput output = new ProcessOutput(line, 1L, A_LONG_TIME_MS);
        Thread reading = startToRead(output);
        for (int i = 1; i <= 5; i++) {
            // Reads what is kept, and the piece for which there is no space
            long expected = i * ProcessOutput.MAX_KEPT + ProcessOutput.MAX_LINE;
            while (line.length < expected) {
                Thread.sleep(1);
            }
            Thread.sleep(10);
            Assert.assertTrue("The process must wait, but it printed " + line.length + " characters",
                    line.length < expected + ProcessOutput.MAX_LINE);
            Assert.assertEquals("x".repeat(ProcessOutput.MAX_KEPT), output.take());
        }
        line.close();
        output.stopWaiting();
        reading.join();
    }

    @Test
    public void nothingIsLostWhenTheProcessHasToWait() throws Exception {
        StringBuilder text = new StringBuilder();
        for (int i = 0; text.length() < 5 * ProcessOutput.MAX_KEPT; i++) {
            text.append("Line ").append(i).append(" x".repeat(i % 100 == 0 ? 50_000 : i % 70)).append('\n');
        }
        ProcessOutput output = outputOf(text.toString(), A_LONG_TIME_MS);
        Thread reading = startToRead(output);
        StringBuilder passedOn = new StringBuilder();
        while (reading.isAlive()) {
            passedOn.append(output.take());
            Thread.sleep(1);
        }
        passedOn.append(output.take());
        Assert.assertTrue("The text must be the same", text.toString().contentEquals(passedOn));
    }

    @Test
    public void theProcessDoesNotWaitForGoodIfNobodyPassesItsOutputOn() throws Exception {
        String text = "A line of the output\n".repeat(3 * ProcessOutput.MAX_KEPT / 20);
        ProcessOutput output = outputOf(text, 20);
        output.read();
        String kept = output.take();
        Assert.assertTrue("The newest output is kept: " + kept.length() + " characters",
                !kept.isEmpty() && kept.length() <= ProcessOutput.MAX_KEPT && text.endsWith(kept));
    }

    @Test
    public void theWaitEndsWhenTheProcessIsClosed() throws Exception {
        EndlessLine line = new EndlessLine();
        ProcessOutput output = new ProcessOutput(line, 1L, A_LONG_TIME_MS);
        Thread reading = startToRead(output);
        while (reading.getState() != Thread.State.TIMED_WAITING) {
            Thread.sleep(1);
        }
        line.close();
        output.stopWaiting();
        reading.join(5_000);
        Assert.assertFalse("The thread that reads must end", reading.isAlive());
    }

    private static ProcessOutput outputOf(final String text, final long longestWaitMs) {
        return new ProcessOutput(new ByteArrayInputStream(text.getBytes(Charset.defaultCharset())), 1L, longestWaitMs);
    }

    private static String takeSome(final ProcessOutput output) throws InterruptedException {
        String text = output.take();
        while (text.isEmpty()) {
            Thread.sleep(1);
            text = output.take();
        }
        return text;
    }

    private static Thread startToRead(final ProcessOutput output) {
        Thread thread = new Thread(() -> {
            try {
                output.read();
            } catch (IOException ex) {
                // The output was closed
            }
        });
        thread.start();
        return thread;
    }

    /** A line without an end, which counts how much of it was read. */
    private static final class EndlessLine extends InputStream {

        private volatile long length = 0;
        private volatile boolean closed = false;

        @Override
        public int read() {
            throw new UnsupportedOperationException("Only read in blocks");
        }

        @Override
        public int read(final byte[] block, final int offset, final int size) throws IOException {
            if (closed) {
                throw new IOException("Closed");
            }
            Arrays.fill(block, offset, offset + size, (byte) 'x');
            length += size;
            return size;
        }

        @Override
        public void close() {
            closed = true;
        }
    }
}
