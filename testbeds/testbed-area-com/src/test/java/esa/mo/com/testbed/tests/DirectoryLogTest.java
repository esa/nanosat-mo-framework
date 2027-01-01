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
package esa.mo.com.testbed.tests;

import esa.mo.com.impl.consumer.DirectoryConsumerServiceImpl;
import esa.mo.com.impl.provider.DirectoryProviderServiceImpl;
import esa.mo.com.testbed.SetUpCOMServices;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.ccsds.moims.mo.com.structures.AddressDetailsList;
import org.ccsds.moims.mo.com.structures.Provider;
import org.ccsds.moims.mo.com.structures.ServiceCapabilityList;
import org.ccsds.moims.mo.mal.AuthorisationFailException;
import org.ccsds.moims.mo.mal.structures.Identifier;
import org.ccsds.moims.mo.mal.structures.IdentifierList;
import org.ccsds.moims.mo.mal.structures.URI;
import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

/**
 * Tests that a consumer cannot fill the log of a provider by adding the same
 * entry to its Directory service again and again. The size of the log of a day
 * is limited, so nothing else would be logged until the next day.
 */
public class DirectoryLogTest {

    private static final int MANY = 200;

    private final SetUpCOMServices harness = new SetUpCOMServices();
    private final List<String> logged = Collections.synchronizedList(new ArrayList<>());
    private final Logger directoryLogger = Logger.getLogger(DirectoryProviderServiceImpl.class.getName());
    private final Handler handler = new Handler() {
        @Override
        public void publish(final LogRecord entry) {
            logged.add(entry.getLevel() + ": " + entry.getMessage());
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() {
        }
    };
    private DirectoryProviderServiceImpl directory;
    private DirectoryConsumerServiceImpl consumer;

    @Before
    public void setUp() throws Exception {
        System.setProperty("esa.nmf.archive.persistence.jdbc.url", "jdbc:sqlite::memory:");
        harness.setUp();
        directory = harness.getCOMServicesProvider().getDirectoryService();
        URI uri = directory.getConnection().getConnectionDetails().getProviderURI();
        consumer = new DirectoryConsumerServiceImpl(uri, null, null);
        directoryLogger.addHandler(handler);
    }

    @After
    public void tearDown() {
        directoryLogger.removeHandler(handler);
        if (consumer != null) {
            consumer.closeConnection();
        }
        harness.tearDown();
    }

    @Test
    public void testRepeatedEntry() throws Exception {
        for (int i = 0; i < MANY; i++) {
            consumer.getDirectoryStub().add(provider("repeated"));
        }
        assertLoggedOnce();
    }

    /** The consumer chooses the names, so the entry of another provider must not be logged at once either. */
    @Test
    public void testRepeatedEntriesOfManyProviders() throws Exception {
        for (int i = 0; i < MANY; i++) {
            consumer.getDirectoryStub().add(provider("repeated-" + i % 20));
        }
        assertLoggedOnce();
    }

    @Test
    public void testLongName() throws Exception {
        for (int i = 0; i < 2; i++) {
            consumer.getDirectoryStub().add(provider("n".repeat(100_000)));
        }
        assertLoggedOnce();
        Assert.assertTrue("The line in the log has " + logged.get(0).length() + " characters",
                logged.get(0).length() < 500);
    }

    /** A Directory without access control, such as the one of an App, refuses the entry of its own provider. */
    @Test
    public void testRefusedEntry() throws Exception {
        Assert.assertNotNull(directory.loadURIs("own-entry"));
        // A consumer chooses its address too, so that of a second one must not be logged at once
        URI uri = directory.getConnection().getConnectionDetails().getProviderURI();
        DirectoryConsumerServiceImpl another = new DirectoryConsumerServiceImpl(uri, null, null);

        for (int i = 0; i < MANY; i++) {
            try {
                (i % 2 == 0 ? consumer : another).getDirectoryStub().add(provider("own-entry"));
                Assert.fail("The provider itself added this entry, so nobody else may replace it");
            } catch (AuthorisationFailException expected) {
                // Refused
            }
        }
        another.closeConnection();
        assertLoggedOnce();
    }

    private void assertLoggedOnce() {
        Assert.assertEquals("The repeated calls must leave one line in the log: "
                + logged.stream().distinct().toList(), 1, logged.size());
    }

    private static Provider provider(final String name) {
        IdentifierList domain = new IdentifierList();
        domain.add(new Identifier("test"));
        return new Provider(null, new Identifier(name), domain, new ServiceCapabilityList(),
                new AddressDetailsList(), null);
    }
}
