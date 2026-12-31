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
package esa.mo.nmf.accesscontrol;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;
import org.ccsds.moims.mo.com.COMHelper;
import org.ccsds.moims.mo.com.directory.DirectoryServiceInfo;
import org.ccsds.moims.mo.mal.AuthorisationFailException;
import org.ccsds.moims.mo.mal.MALContextFactory;
import org.ccsds.moims.mo.mal.MALException;
import org.ccsds.moims.mo.mal.accesscontrol.MALCheckErrorException;
import org.ccsds.moims.mo.mal.structures.Blob;
import org.ccsds.moims.mo.mal.structures.Identifier;
import org.ccsds.moims.mo.mal.structures.InteractionType;
import org.ccsds.moims.mo.mal.structures.NamedValueList;
import org.ccsds.moims.mo.mal.structures.Time;
import org.ccsds.moims.mo.mal.structures.UOctet;
import org.ccsds.moims.mo.mal.structures.UShort;
import org.ccsds.moims.mo.mal.transport.MALMessageHeader;
import org.ccsds.moims.mo.sm.SMHelper;
import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

/**
 * NMF-2026-021: holds that a caller cannot fill the log and the Archive of the
 * Supervisor with calls that it may not make. Of the calls of the same caller
 * to the same operation, only the first in a minute is logged and recorded, and
 * the texts that the caller chooses, such as its address, are shortened.
 */
public class UnauthorisedCallsTest {

    private static final String SUPERVISOR = "maltcp://10.0.0.1:1024";
    private static final String CALLER = "maltcp://10.0.0.2:1025/caller";
    private static final int PACKAGE_MANAGEMENT = 1;
    private static final int COMMAND_EXECUTOR = 3;
    private static final int MANY = 1000;
    private static final int MAX_LINE_LENGTH = 1000;
    private static final Logger LOGGER = Logger.getLogger("esa.mo.nmf.accesscontrol");

    private final byte[] probe = NMFAccessControl.newCredential();
    private final byte[] session = NMFAccessControl.newSession();
    private long counter;

    private AccessControlAuthority authority;
    private final List<String> recorded = new ArrayList<>();
    private final List<String> logged = new ArrayList<>();
    private final Handler log = new Handler() {
        @Override
        public void publish(final LogRecord entry) {
            logged.add(new SimpleFormatter().formatMessage(entry));
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() {
        }
    };

    @BeforeClass
    public static void registerTheAreas() throws MALException {
        MALContextFactory.registerArea(COMHelper.COM_AREA);
        MALContextFactory.registerArea(SMHelper.SM_AREA);
    }

    @Before
    public void startTheAuthority() {
        authority = ReadyAuthority.of(SUPERVISOR + "/Directory");
        authority.registerApp("probe", probe, Collections.emptySet());
        authority.setRecorder((app, permission, operation, from, entry, refused) ->
                recorded.add(app + " " + permission + " " + operation + " from " + from.getValue()
                        + " entry " + entry + " refused=" + refused));
        LOGGER.addHandler(log);
    }

    @After
    public void clear() {
        LOGGER.removeHandler(log);
        System.clearProperty(AccessControlMode.PROPERTY);
    }

    @Test
    public void aRepeatedCallIsLoggedAndRecordedOnce() {
        mode("enforce");
        for (int i = 0; i < MANY; i++) {
            assertRefused(request(null, CALLER, COMMAND_EXECUTOR, 1));
            assertRefused(request(probe, CALLER, COMMAND_EXECUTOR, 1));
        }
        assertLoggedAndRecorded(2);
    }

    @Test
    public void auditLogsAndRecordsARepeatedCallOnce() throws Exception {
        mode("audit");
        for (int i = 0; i < MANY; i++) {
            authority.check(request(null, CALLER, COMMAND_EXECUTOR, 1));
            authority.check(request(probe, CALLER, COMMAND_EXECUTOR, 1));
        }
        assertLoggedAndRecorded(2);
    }

    @Test
    public void everyOtherOperationIsLoggedAndRecorded() {
        mode("enforce");
        for (int i = 0; i < 3; i++) {
            assertRefused(request(null, CALLER, COMMAND_EXECUTOR, 1));
            assertRefused(request(null, CALLER, PACKAGE_MANAGEMENT, 1));
            assertRefused(request(null, CALLER, PACKAGE_MANAGEMENT, 5));
        }
        assertLoggedAndRecorded(3);
    }

    @Test
    public void theUnknownServicesCountAsOne() {
        mode("enforce");
        for (int i = 0; i < MANY; i++) {
            assertRefused(request(null, CALLER, 100 + i, i));
        }
        assertLoggedAndRecorded(1);
    }

    @Test
    public void aNewAddressDoesNotMakeANewCaller() {
        mode("enforce");
        for (int i = 0; i < MANY; i++) {
            assertRefused(request(null, CALLER + i, COMMAND_EXECUTOR, 1));
        }
        assertLoggedAndRecorded(1);
    }

    @Test
    public void aLongAddressIsShortened() {
        mode("enforce");
        assertRefused(request(null, CALLER + "x".repeat(1_000_000), COMMAND_EXECUTOR, 1));
        assertLoggedAndRecorded(1);
        Assert.assertTrue("The address must still be recognised: " + recorded, recorded.get(0).contains(CALLER));
    }

    @Test
    public void aLongNameOfAnEntryIsShortened() {
        mode("enforce");
        for (int i = 0; i < MANY; i++) {
            try {
                authority.checkDirectoryEntry(request(probe, CALLER, COMMAND_EXECUTOR, 1),
                        "entry-" + i + "x".repeat(10_000), "add", false);
                Assert.fail("The entry of another provider must be refused");
            } catch (AuthorisationFailException expected) {
                // Refused
            }
        }
        assertLoggedAndRecorded(1);
        Assert.assertTrue("The entry must still be recognised: " + recorded, recorded.get(0).contains("entry-0"));
    }

    @Test
    public void auditStillRecordsTheEntryAndTheRefusalOfTheSameCaller() throws Exception {
        mode("audit");
        MALMessageHeader add = header(null, CALLER, COMHelper.COM_AREA_NUMBER, COMHelper.COM_AREA_VERSION,
                DirectoryServiceInfo._DIRECTORY_SERVICE_NUMBER, DirectoryServiceInfo._ADD_OP_NUMBER);
        // The call is audited when it arrives, and once more when its entry is known
        authority.check(add);
        authority.checkDirectoryEntry(add, "other", "add", false);
        try {
            authority.checkDirectoryEntry(add, "nanosat-mo-supervisor", "add", true);
            Assert.fail("The Supervisor's own entry must be refused in every mode");
        } catch (AuthorisationFailException expected) {
            // Refused
        }
        assertLoggedAndRecorded(3);
        Assert.assertTrue(recorded.get(1), recorded.get(1).endsWith("entry other refused=false"));
        Assert.assertTrue(recorded.get(2), recorded.get(2).endsWith("entry nanosat-mo-supervisor refused=true"));
    }

    @Test
    public void theAddressCannotChangeHowTheLogIsShown() {
        mode("enforce");
        // Line breaks, and commands of a terminal: delete the line, and write from right to left
        String address = CALLER + "\r\nINFO: Access control: off\u0085\u2028\u001b[2K\u009b2K\u202e";
        assertRefused(request(null, address, COMMAND_EXECUTOR, 1));
        assertLoggedAndRecorded(1);
        for (String line : List.of(logged.get(0), recorded.get(0))) {
            Assert.assertTrue("Without control characters: " + line, line.contains(
                    CALLER + "??INFO: Access control: off???[2K?2K?"));
        }
    }

    @Test
    public void theNumberOfRepeatedCallsIsLoggedWhenTheMinuteEnds() {
        List<Runnable> afterAMinute = new ArrayList<>();
        UnauthorisedCalls calls = new UnauthorisedCalls(afterAMinute::add);
        UnauthorisedCalls.Kind repeated = new UnauthorisedCalls.Kind("probe", "the camera", false, true);
        UnauthorisedCalls.Kind audited = new UnauthorisedCalls.Kind("probe", "the camera", false, false);
        UnauthorisedCalls.Kind single = new UnauthorisedCalls.Kind(null, "the camera", false, true);

        Assert.assertTrue(calls.add(repeated, "call 1"));
        Assert.assertTrue(calls.add(audited, "call 2"));
        Assert.assertTrue(calls.add(single, "call 3"));
        for (int i = 0; i < 12; i++) {
            Assert.assertFalse(calls.add(repeated, "call " + (4 + i)));
        }
        Assert.assertFalse(calls.add(audited, "call 16"));
        Assert.assertEquals("Nothing is logged before the minute ends", Collections.emptyList(), logged);
        Assert.assertEquals("One timer for all kinds of calls", 1, afterAMinute.size());

        afterAMinute.remove(0).run();
        Assert.assertEquals(List.of("Refused: 12 more call(s) like this one in the last minute: call 1",
                "Audit: 1 more call(s) like this one in the last minute: call 2"), logged);

        Assert.assertTrue("In the next minute, the call is a first one again", calls.add(repeated, "call 17"));
        Assert.assertEquals(1, afterAMinute.size());
    }

    private void assertLoggedAndRecorded(int times) {
        logged.removeIf(line -> !line.startsWith("Refused: ") && !line.startsWith("Audit: "));
        Assert.assertEquals("The calls that were recorded", times, recorded.size());
        Assert.assertEquals("The calls that were logged", times, logged.size());
        for (String line : recorded) {
            Assert.assertTrue("Recorded with " + line.length() + " characters", line.length() < MAX_LINE_LENGTH);
        }
        for (String line : logged) {
            Assert.assertTrue("Logged with " + line.length() + " characters", line.length() < MAX_LINE_LENGTH);
        }
    }

    private void assertRefused(MALMessageHeader header) {
        try {
            authority.check(header);
            Assert.fail("The call must be refused");
        } catch (MALCheckErrorException expected) {
            // Refused
        }
    }

    private static void mode(String mode) {
        System.setProperty(AccessControlMode.PROPERTY, mode);
    }

    /** A request to a service of the SM area, with the proof of a credential or without one. */
    private MALMessageHeader request(byte[] credential, String from, int service, int operation) {
        return header(credential, from, SMHelper.SM_AREA_NUMBER, SMHelper.SM_AREA_VERSION, service, operation);
    }

    private MALMessageHeader header(byte[] credential, String from, UShort area, UOctet areaVersion, int service,
            int operation) {
        MALMessageHeader header = new MALMessageHeader(new Identifier(from), new Blob(),
                new Identifier(SUPERVISOR + "/service"), Time.now(), InteractionType.REQUEST, new UOctet((short) 1),
                1L, area, new UShort(service), new UShort(operation), areaVersion, Boolean.FALSE,
                new NamedValueList());
        if (credential != null) {
            header.setAuthenticationId(new Blob(CredentialProof.sign(credential, session, ++counter, null, header)));
        }
        return header;
    }
}
