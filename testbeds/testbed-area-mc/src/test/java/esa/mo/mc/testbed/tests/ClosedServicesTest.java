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
import java.util.logging.Logger;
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

    private static LongList addParameter(SetUpProvidersAndConsumers harness, String name) throws Exception {
        ParameterDefinitionList definitions = new ParameterDefinitionList();
        definitions.add(new ParameterDefinition(new Identifier(name), "A test parameter",
                AttributeType.INTEGER, true, new Duration(60), true));
        return harness.getParameterProvider().addParameters(definitions, null);
    }
}
