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
package esa.mo.mc.testbed.tests;

import esa.mo.mc.testbed.PeriodicThreads;
import esa.mo.mc.testbed.SetUpProvidersAndConsumers;
import esa.mo.mc.testbed.backends.SimpleParameterBackend;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;
import org.ccsds.moims.mo.mal.structures.Attribute;
import org.ccsds.moims.mo.mal.structures.AttributeType;
import org.ccsds.moims.mo.mal.structures.Duration;
import org.ccsds.moims.mo.mal.structures.Identifier;
import org.ccsds.moims.mo.mal.structures.LongList;
import org.ccsds.moims.mo.mal.structures.Union;
import org.ccsds.moims.mo.mc.structures.AggregationCategory;
import org.ccsds.moims.mo.mc.structures.AggregationDefinition;
import org.ccsds.moims.mo.mc.structures.AggregationDefinitionList;
import org.ccsds.moims.mo.mc.structures.AggregationParameterSet;
import org.ccsds.moims.mo.mc.structures.AggregationParameterSetList;
import org.ccsds.moims.mo.mc.structures.ParameterDefinition;
import org.ccsds.moims.mo.mc.structures.ParameterDefinitionList;
import org.ccsds.moims.mo.mc.structures.ThresholdFilter;
import org.ccsds.moims.mo.mc.structures.ThresholdType;
import org.junit.Assert;
import org.junit.Test;

/**
 * Tests that a closed MC service does nothing more.
 */
public class ClosedServicesTest {

    private static final Logger LOGGER = Logger.getLogger(ClosedServicesTest.class.getName());

    // Test — The periodic reports end when their service is closed

    @Test
    public void testReportsEndWithTheirService() throws Exception {
        LOGGER.info("Running: testReportsEndWithTheirService()");
        SetUpProvidersAndConsumers harness = new SetUpProvidersAndConsumers();
        harness.setUp(false, false, true, true, new SimpleParameterBackend(42));
        long threads = PeriodicThreads.count();

        LongList paramIds = addParameter(harness, "ClosedParam");
        AggregationParameterSetList sets = new AggregationParameterSetList();
        sets.add(new AggregationParameterSet(null, paramIds, new Duration(30),
                new ThresholdFilter(ThresholdType.DELTA, new Union(5))));
        AggregationDefinitionList aggregations = new AggregationDefinitionList();
        aggregations.add(new AggregationDefinition(new Identifier("ClosedAggregation"), "A test aggregation",
                AggregationCategory.GENERAL, new Duration(60), true, true, new Duration(60), true, sets));
        harness.getAggregationProvider().addAggregation(aggregations, null);
        for (int i = 0; i < 100 && PeriodicThreads.count() < threads + 4; i++) {
            Thread.sleep(20); // The report of the parameter starts a moment later
        }
        Assert.assertEquals("The report of the parameter, and the report, the sample and the timeout of the aggregation",
                threads + 4, PeriodicThreads.count());

        harness.getParameterProvider().close();
        harness.getAggregationProvider().close();
        Assert.assertEquals("The reports must end with their service",
                0, PeriodicThreads.countLeft(threads));
        harness.tearDown();
    }

    // Test — A periodic report that is just starting does not go on either

    @Test
    public void testAReportThatStartsEndsWithItsService() throws Exception {
        LOGGER.info("Running: testAReportThatStartsEndsWithItsService()");
        SimpleParameterBackend backend = new SimpleParameterBackend(42);
        backend.delay("ClosedSlowParam", 300);
        SetUpProvidersAndConsumers harness = new SetUpProvidersAndConsumers();
        harness.setUp(false, false, true, false, backend);
        long threads = PeriodicThreads.count();

        addParameter(harness, "ClosedSlowParam"); // Starts to read its first value
        Thread.sleep(100);
        harness.getParameterProvider().close();
        Thread.sleep(400);
        Assert.assertEquals("The report must not go on once its service is closed",
                0, PeriodicThreads.countLeft(threads));
        harness.tearDown();
    }

    // Test — Once the reports are held, a provider can close what its values come from

    @Test
    public void testNoValueIsReadOnceTheReportsAreHeld() throws Exception {
        LOGGER.info("Running: testNoValueIsReadOnceTheReportsAreHeld()");
        ReadCounter backend = new ReadCounter();
        SetUpProvidersAndConsumers harness = new SetUpProvidersAndConsumers();
        harness.setUp(false, false, true, false, backend);

        addParameter(harness, ReadCounter.PARAMETER, 0.2);
        backend.waitForAPeriodicRead();
        harness.getParameterProvider().holdPeriodicReporting();
        backend.assertNothingIsRead();
        harness.tearDown();
    }

    @Test
    public void testNoSampleIsTakenOnceTheReportsAreHeld() throws Exception {
        LOGGER.info("Running: testNoSampleIsTakenOnceTheReportsAreHeld()");
        ReadCounter backend = new ReadCounter();
        SetUpProvidersAndConsumers harness = new SetUpProvidersAndConsumers();
        harness.setUp(false, false, true, true, backend);

        AggregationParameterSetList sets = new AggregationParameterSetList();
        sets.add(new AggregationParameterSet(null, addParameter(harness, ReadCounter.PARAMETER, 0),
                new Duration(0.2), null));
        AggregationDefinitionList aggregations = new AggregationDefinitionList();
        aggregations.add(new AggregationDefinition(new Identifier("HeldAggregation"), "A test aggregation",
                AggregationCategory.GENERAL, new Duration(0.4), true, false, new Duration(0), true, sets));
        harness.getAggregationProvider().addAggregation(aggregations, null);
        backend.waitForAPeriodicRead();
        harness.getAggregationProvider().holdPeriodicReporting();
        backend.assertNothingIsRead();
        harness.tearDown();
    }

    // Test — The samples are stopped too while the provider still waits for a report

    @Test(timeout = 30_000)
    public void testNoSampleBeginsWhileAReportIsWaitedFor() throws Exception {
        LOGGER.info("Running: testNoSampleBeginsWhileAReportIsWaitedFor()");
        HangingReads backend = new HangingReads();
        SetUpProvidersAndConsumers harness = new SetUpProvidersAndConsumers();
        harness.setUp(false, false, true, true, backend);
        long threads = PeriodicThreads.count();

        addAggregation(harness, "WaitingAggregation", new Duration(0.2), new Duration(0));
        backend.hang(1); // The sample
        PeriodicThreads.waitUntilBlocked("AggregationReport"); // It needs the lock that the sample has
        int reads = backend.reads.get();
        Thread closing = new Thread(harness.getAggregationProvider()::holdPeriodicReporting);
        closing.start();
        while (closing.getState() != Thread.State.TIMED_WAITING) {
            Thread.sleep(5);
        }
        backend.release();
        closing.join();
        Assert.assertEquals("The threads must end", 0, PeriodicThreads.countLeft(threads));
        Assert.assertEquals("No other sample must begin", reads, backend.reads.get());
        harness.tearDown();
    }

    // Test — A device that does not answer cannot keep a provider from closing

    @Test
    public void testTheWaitForReadsThatHangIsLimited() throws Exception {
        LOGGER.info("Running: testTheWaitForReadsThatHangIsLimited()");
        HangingReads backend = new HangingReads();
        SetUpProvidersAndConsumers harness = new SetUpProvidersAndConsumers();
        harness.setUp(false, false, true, true, backend);
        long threads = PeriodicThreads.count();

        addAggregation(harness, "SampledAggregation", new Duration(0.2), new Duration(0));
        addAggregation(harness, "FilteredAggregation", new Duration(0), new Duration(0.4));
        backend.hang(3); // The sample of the first one, and the report and the filter timeout of the second one
        long start = System.nanoTime();
        harness.getAggregationProvider().holdPeriodicReporting();
        long waited = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        backend.release();
        Assert.assertTrue("It must wait for one second, not for one second per thread, but it waited for "
                + waited + " ms", waited < 2_000);
        Assert.assertEquals("The threads must end once the device answers",
                0, PeriodicThreads.countLeft(threads));
        harness.tearDown();
    }

    private static void addAggregation(SetUpProvidersAndConsumers harness, String name,
            Duration sampleInterval, Duration filterTimeout) throws Exception {
        AggregationParameterSetList sets = new AggregationParameterSetList();
        sets.add(new AggregationParameterSet(null, addParameter(harness, "ParamOf" + name, 0),
                sampleInterval, new ThresholdFilter(ThresholdType.DELTA, new Union(5))));
        AggregationDefinitionList aggregations = new AggregationDefinitionList();
        aggregations.add(new AggregationDefinition(new Identifier(name), "A test aggregation",
                AggregationCategory.GENERAL, new Duration(0.4), true,
                filterTimeout.getInSeconds() != 0, filterTimeout, true, sets));
        harness.getAggregationProvider().addAggregation(aggregations, null);
    }

    private static LongList addParameter(SetUpProvidersAndConsumers harness, String name) throws Exception {
        return addParameter(harness, name, 60);
    }

    private static LongList addParameter(SetUpProvidersAndConsumers harness, String name,
            double reportInterval) throws Exception {
        ParameterDefinitionList definitions = new ParameterDefinitionList();
        definitions.add(new ParameterDefinition(new Identifier(name), "A test parameter",
                AttributeType.INTEGER, true, new Duration(reportInterval), true));
        return harness.getParameterProvider().addParameters(definitions, null);
    }

    /**
     * A backend whose reads hang, as if a device did not answer any more.
     */
    private static class HangingReads extends SimpleParameterBackend {

        private final Set<String> threads = ConcurrentHashMap.newKeySet();
        private final AtomicInteger reads = new AtomicInteger();
        private final CountDownLatch released = new CountDownLatch(1);
        private volatile boolean hanging = false;

        private HangingReads() {
            super(42);
        }

        @Override
        public Attribute onGetValue(Identifier identifier) {
            reads.incrementAndGet();
            if (hanging) {
                threads.add(Thread.currentThread().getName());
                try {
                    released.await();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
            return super.onGetValue(identifier);
        }

        private void hang(final int expected) throws InterruptedException {
            hanging = true;
            for (int i = 0; i < 500 && threads.size() < expected; i++) {
                Thread.sleep(10);
            }
            Assert.assertEquals("The threads whose reads hang: " + threads, expected, threads.size());
        }

        private void release() {
            released.countDown();
        }
    }

    /**
     * Counts the reads of a parameter, which take 300 ms each.
     */
    private static class ReadCounter extends SimpleParameterBackend {

        private static final String PARAMETER = "HeldParam";

        private final AtomicInteger begun = new AtomicInteger();
        private final AtomicInteger ended = new AtomicInteger();

        private ReadCounter() {
            super(42);
            this.delay(PARAMETER, 300);
        }

        @Override
        public Attribute onGetValue(Identifier identifier) {
            begun.incrementAndGet();
            Attribute value = super.onGetValue(identifier);
            ended.incrementAndGet();
            return value;
        }

        private void waitForAPeriodicRead() throws InterruptedException {
            // The first reads come from the request that starts the reports
            for (int i = 0; i < 1000 && (begun.get() < 4 || begun.get() == ended.get()); i++) {
                Thread.sleep(5);
            }
            Assert.assertTrue("A value must be being read", begun.get() > ended.get());
        }

        private void assertNothingIsRead() throws InterruptedException {
            int reads = begun.get();
            Assert.assertEquals("No value must be being read any more", reads, ended.get());
            Thread.sleep(600);
            Assert.assertEquals("No other value must be read", reads, begun.get());
        }
    }
}
