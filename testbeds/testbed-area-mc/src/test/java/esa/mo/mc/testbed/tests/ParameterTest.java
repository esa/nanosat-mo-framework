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
package esa.mo.mc.testbed.tests;

import esa.mo.com.impl.util.HelperArchive;
import esa.mo.mc.testbed.PeriodicThreads;
import esa.mo.mc.testbed.SetUpProvidersAndConsumers;
import esa.mo.mc.testbed.backends.SimpleParameterBackend;
import java.io.IOException;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.logging.Logger;
import org.ccsds.moims.mo.mal.MALException;
import org.ccsds.moims.mo.mal.MOErrorException;
import org.ccsds.moims.mo.com.InvalidArgumentException;
import org.ccsds.moims.mo.mc.ReadOnlyException;
import org.ccsds.moims.mo.mal.helpertools.connections.ConfigurationProviderSingleton;
import org.ccsds.moims.mo.mal.helpertools.connections.ConnectionConsumer;
import org.ccsds.moims.mo.mal.structures.AttributeType;
import org.ccsds.moims.mo.mal.structures.Duration;
import org.ccsds.moims.mo.mal.structures.Identifier;
import org.ccsds.moims.mo.mal.structures.IdentifierList;
import org.ccsds.moims.mo.mal.structures.LongList;
import org.ccsds.moims.mo.mal.structures.Subscription;
import org.ccsds.moims.mo.mal.structures.Time;
import org.ccsds.moims.mo.mal.structures.UIntegerList;
import org.ccsds.moims.mo.mal.structures.Union;
import org.ccsds.moims.mo.mal.structures.UpdateHeader;
import org.ccsds.moims.mo.mal.transport.MALMessageHeader;
import org.ccsds.moims.mo.mc.MCHelper;
import org.ccsds.moims.mo.mc.parameter.ParameterServiceInfo;
import org.ccsds.moims.mo.mc.parameter.consumer.MonitorValueSubscriptionKeys;
import org.ccsds.moims.mo.mc.parameter.consumer.ParameterAdapter;
import org.ccsds.moims.mo.mc.parameter.consumer.ParameterStub;
import org.ccsds.moims.mo.mc.structures.ParameterDefinition;
import org.ccsds.moims.mo.mc.structures.ParameterDefinitionList;
import org.ccsds.moims.mo.mc.structures.ParameterRawValue;
import org.ccsds.moims.mo.mc.structures.ParameterRawValueList;
import org.ccsds.moims.mo.mc.structures.ParameterValue;
import org.ccsds.moims.mo.mc.structures.ParameterValueList;
import org.junit.AfterClass;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;

/**
 * Tests for the MC Parameter service getValue operation.
 */
public class ParameterTest {

    private static final Logger LOGGER = Logger.getLogger(ParameterTest.class.getName());
    private static final SetUpProvidersAndConsumers harness = new SetUpProvidersAndConsumers();

    private static final SimpleParameterBackend BACKEND = new SimpleParameterBackend(42);

    @BeforeClass
    public static void setUpClass() throws IOException {
        harness.setUp(false, false, true, false, BACKEND);
    }

    @AfterClass
    public static void tearDownClass() throws IOException {
        harness.tearDown();
    }

    @Test
    public void testGetValue() throws MOErrorException, MALException {
        LOGGER.info("Running: testGetValue()");
        ParameterDefinition def = new ParameterDefinition(
                new Identifier("TestParam"),
                "A simple integer test parameter",
                AttributeType.INTEGER,
                false,
                new Duration(0), false);

        ParameterDefinitionList defs = new ParameterDefinitionList();
        defs.add(def);
        LongList ids = harness.getParameterProvider().addParameters(defs, null);

        Assert.assertNotNull("addParameters must return a non-null ID list", ids);
        Assert.assertEquals("One ID must be returned", 1, ids.size());
        LOGGER.info("Number of parameters added: " + ids.size());

        ParameterStub stub = harness.getParameterConsumerStub().getParameterStub();
        Time before = Time.now();
        ParameterValueList result = stub.getValue(ids);
        Time after = Time.now();

        Assert.assertNotNull("getValue must return a non-null list", result);
        Assert.assertEquals("One value must be returned", 1, result.size());

        ParameterValue value = result.get(0);
        Assert.assertNotNull("The ParameterValue must not be null", value);
        Assert.assertEquals("The definitionId must be the one asked for", ids.get(0), value.getDefinitionId());

        Time sampleTime = value.getSampleTime();
        Assert.assertNotNull("The sampleTime must be set", sampleTime);
        Assert.assertTrue("The sampleTime must be the time of the request",
                sampleTime.getValue() >= before.getValue() && sampleTime.getValue() <= after.getValue());

        Union rawValue = (Union) value.getRawValue();
        LOGGER.info("The raw value returned is: " + rawValue.getIntegerValue());
        Assert.assertEquals("Raw value must match the listener's fixed return value",
                Integer.valueOf(42), rawValue.getIntegerValue());
    }

    /**
     * Registers a single parameter and returns its id.
     */
    private static Long addParameter(String name, boolean readOnly) throws Exception {
        return addParameter(name, readOnly, 0);
    }

    private static Long addParameter(String name, boolean readOnly, double reportIntervalSeconds) throws Exception {
        ParameterDefinition def = new ParameterDefinition(new Identifier(name),
                "A test parameter", AttributeType.INTEGER, true, new Duration(reportIntervalSeconds), readOnly);
        ParameterDefinitionList defs = new ParameterDefinitionList();
        defs.add(def);
        LongList ids = harness.getParameterProvider().addParameters(defs, null);
        Assert.assertEquals("One id must be returned", 1, ids.size());
        return ids.get(0);
    }

    private static ParameterRawValueList rawValue(Long id, int value) {
        ParameterRawValueList list = new ParameterRawValueList();
        list.add(new ParameterRawValue(id, new Union(value)));
        return list;
    }

    // Test — Setting a read-write parameter succeeds

    @Test
    public void testSetReadWriteParameterSucceeds() throws Exception {
        LOGGER.info("Running: testSetReadWriteParameterSucceeds()");
        Long id = addParameter("WritableParam", false);
        ParameterStub stub = harness.getParameterConsumerStub().getParameterStub();

        stub.setValue(rawValue(id, 7)); // Must not throw
    }

    // Test — Setting a read-only parameter is rejected with a Read Only error

    @Test
    public void testSetReadOnlyParameterReturnsError() throws Exception {
        LOGGER.info("Running: testSetReadOnlyParameterReturnsError()");
        Long id = addParameter("ReadOnlyParam", true);
        ParameterStub stub = harness.getParameterConsumerStub().getParameterStub();

        try {
            stub.setValue(rawValue(id, 7));
            Assert.fail("setValue on a read-only parameter must throw");
        } catch (MOErrorException ex) {
            Assert.assertTrue("The stub must throw the error as its own class, got " + ex.getClass(),
                    ex instanceof ReadOnlyException);
            Assert.assertEquals("The error must be a Read Only error",
                    MCHelper.READ_ONLY_ERROR_NUMBER,
                    ex.getErrorNumber());
        }
    }

    // Test — A value that the App refuses is reported to the consumer

    @Test
    public void testValueRefusedByTheAppReturnsError() throws Exception {
        LOGGER.info("Running: testValueRefusedByTheAppReturnsError()");
        Long accepted = addParameter("AcceptedInBatch", false);
        Long refused = addParameter("RefusedByTheApp", false);
        BACKEND.refuse("RefusedByTheApp");
        ParameterStub stub = harness.getParameterConsumerStub().getParameterStub();

        ParameterRawValueList values = new ParameterRawValueList();
        values.add(new ParameterRawValue(accepted, new Union(1)));
        values.add(new ParameterRawValue(refused, new Union(2)));

        try {
            stub.setValue(values);
            Assert.fail("A value that the App refuses must be reported");
        } catch (InvalidArgumentException ex) {
            UIntegerList indexes = (UIntegerList) ex.getExtraInformation();
            Assert.assertEquals("The error must give the indexes of all the values",
                    2, indexes.size());
        }
    }

    // Test — In a mixed batch, one read-only parameter rejects the whole set

    @Test
    public void testSetMixedBatchRejectedWhenOneIsReadOnly() throws Exception {
        LOGGER.info("Running: testSetMixedBatchRejectedWhenOneIsReadOnly()");
        Long writable = addParameter("WritableInBatch", false);
        Long readOnly = addParameter("ReadOnlyInBatch", true);
        ParameterStub stub = harness.getParameterConsumerStub().getParameterStub();

        ParameterRawValueList values = new ParameterRawValueList();
        values.add(new ParameterRawValue(writable, new Union(1)));
        values.add(new ParameterRawValue(readOnly, new Union(2)));

        try {
            stub.setValue(values);
            Assert.fail("A batch containing a read-only parameter must be rejected");
        } catch (MOErrorException ex) {
            Assert.assertTrue("The stub must throw the error as its own class, got " + ex.getClass(),
                    ex instanceof ReadOnlyException);
            Assert.assertEquals("The error must be a Read Only error",
                    MCHelper.READ_ONLY_ERROR_NUMBER,
                    ex.getErrorNumber());
        }
    }

    // Test — Nothing is left of a report that was switched off, and no value of it is lost

    @Test
    public void testReportSwitchedOnAndOffManyTimes() throws Exception {
        LOGGER.info("Running: testReportSwitchedOnAndOffManyTimes()");
        long threads = PeriodicThreads.count();
        LongList ids = new LongList();
        ids.add(addParameter("SwitchedParam", false, 60));
        ParameterStub stub = harness.getParameterConsumerStub().getParameterStub();
        stub.enableReporting(false, ids);

        Queue<Long> reportedValues = new ConcurrentLinkedQueue<>();
        Subscription subscription = subscribe(stub, reportedValues);
        for (int i = 0; i < 50; i++) {
            stub.enableReporting(true, ids);
            stub.enableReporting(false, ids);
        }
        Assert.assertEquals("The thread of each report must end with it",
                0, PeriodicThreads.countLeft(threads));

        unsubscribe(stub, subscription);
        Assert.assertTrue("A value must be reported each time, not " + reportedValues.size() + " times",
                reportedValues.size() >= 50);
        for (Long id : reportedValues) {
            Assert.assertNotNull("The reported value " + id + " must be in the Archive",
                    HelperArchive.getArchiveCOMObject(harness.getCOMServicesProvider().getArchiveService(),
                            ParameterServiceInfo.PARAMETERVALUE_OBJECT_TYPE,
                            ConfigurationProviderSingleton.getDomain(), id));
        }
    }

    // Test — The report of a parameter ends with it, also if it has not started yet

    @Test
    public void testReportOfARemovedParameterEnds() throws Exception {
        LOGGER.info("Running: testReportOfARemovedParameterEnds()");
        long threads = PeriodicThreads.count();
        for (int i = 0; i < 20; i++) {
            LongList ids = new LongList();
            ids.add(addParameter("RemovedParam", false, 60));
            Thread.sleep(i % 2 * 30); // Its report starts a moment later
            harness.getParameterProvider().removeParameter(ids, null);
        }
        Assert.assertEquals("The thread of the report must end with its parameter",
                0, PeriodicThreads.countLeft(threads));
    }

    // Test — A report that is switched off while it starts does not go on

    @Test
    public void testReportSwitchedOffWhileItStarts() throws Exception {
        LOGGER.info("Running: testReportSwitchedOffWhileItStarts()");
        BACKEND.delay("SlowParam", 300);
        long threads = PeriodicThreads.count();
        LongList ids = new LongList();
        ids.add(addParameter("SlowParam", false, 60)); // Starts to read its first value
        Thread.sleep(100);
        harness.getParameterProvider().enableReporting(false, ids, null);
        Thread.sleep(400);
        Assert.assertEquals("The report must not go on once it is switched off",
                0, PeriodicThreads.countLeft(threads));
    }

    // Test — A report that is switched on again while it starts sends each value once

    @Test
    public void testReportSwitchedOnTwiceRunsOnce() throws Exception {
        LOGGER.info("Running: testReportSwitchedOnTwiceRunsOnce()");
        BACKEND.delay("TwiceParam", 50);
        Queue<Long> reportedValues = new ConcurrentLinkedQueue<>();
        ParameterStub stub = harness.getParameterConsumerStub().getParameterStub();
        Subscription subscription = subscribe(stub, reportedValues);
        LongList ids = new LongList();
        ids.add(addParameter("TwiceParam", false, 0.5)); // Starts to read its first value
        Thread.sleep(20);
        harness.getParameterProvider().enableReporting(true, ids, null);
        Thread.sleep(200);

        reportedValues.clear();
        Thread.sleep(2000);
        int reports = reportedValues.size();
        harness.getParameterProvider().enableReporting(false, ids, null);
        unsubscribe(stub, subscription);
        Assert.assertTrue("In 2 seconds, there must be 4 reports, with one every 0.5 seconds, not " + reports,
                reports >= 3 && reports <= 5);
    }

    private static Subscription subscribe(ParameterStub stub, Queue<Long> valueIds) throws Exception {
        Subscription subscription = ConnectionConsumer.subscriptionWildcardRandom();
        stub.monitorValueRegister(subscription, new ParameterAdapter() {
            @Override
            public void monitorValueNotifyReceived(MALMessageHeader msgHeader,
                    Identifier subscriptionId, UpdateHeader updateHeader,
                    MonitorValueSubscriptionKeys keys, ParameterValue newValue, Map qosProperties) {
                valueIds.add(keys.getParameterValueId());
            }
        });
        return subscription;
    }

    private static void unsubscribe(ParameterStub stub, Subscription subscription) throws Exception {
        IdentifierList ids = new IdentifierList();
        ids.add(subscription.getSubscriptionId());
        stub.monitorValueDeregister(ids);
    }

}
