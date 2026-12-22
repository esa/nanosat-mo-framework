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

import org.ccsds.moims.mo.mal.DestinationTransientException;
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
import org.junit.BeforeClass;
import org.junit.Test;

/**
 * NMF-2026-017: the services of the Supervisor can receive calls as soon as
 * each of them starts, well before the Supervisor is ready. Holds that, until
 * it is set ready, the authority refuses every call that is not the
 * Supervisor's own, in every mode and with an error that says that the
 * Supervisor is still starting, and that the Supervisor's own requests, and
 * the replies to them, still go through.
 */
public class RequestsWhileTheSupervisorStartsTest {

    private static final String SUPERVISOR = "maltcp://10.0.0.1:1024";
    private static final String GROUND = "maltcp://10.0.0.9:1024";
    private static final String COMMAND_EXECUTOR = "/nanosat-mo-supervisor-CommandExecutor";
    private static final int COMMAND_EXECUTOR_SERVICE = 3;
    private static final int RUN_COMMAND = 1;

    @BeforeClass
    public static void registerTheSMArea() throws MALException {
        MALContextFactory.registerArea(SMHelper.SM_AREA);
    }

    @After
    public void clearMode() {
        System.clearProperty(AccessControlMode.PROPERTY);
    }

    @Test
    public void aCallIsRefusedWhileTheSupervisorStartsInEveryMode() {
        for (String mode : new String[]{"enforce", "audit", "off"}) {
            System.setProperty(AccessControlMode.PROPERTY, mode);
            AccessControlAuthority starting = new AccessControlAuthority(SUPERVISOR + "/Directory");
            try {
                starting.check(request(GROUND, SUPERVISOR + COMMAND_EXECUTOR, InteractionType.REQUEST, 1));
                Assert.fail("In " + mode + " mode, a call must be refused while the Supervisor starts");
            } catch (MALCheckErrorException expected) {
                Assert.assertTrue("The error must say that the Supervisor is still starting",
                        expected.getStandardError() instanceof DestinationTransientException);
            }
        }
    }

    @Test
    public void theSupervisorsOwnRequestGoesThroughWhileItStarts() throws Exception {
        System.setProperty(AccessControlMode.PROPERTY, "enforce");
        // The Supervisor learns its address once its first service has opened the transport
        AccessControlAuthority starting = new AccessControlAuthority();
        starting.addSupervisorURI(SUPERVISOR + "/nanosat-mo-supervisor-Archive");
        MALMessageHeader own = request(SUPERVISOR, SUPERVISOR + COMMAND_EXECUTOR, InteractionType.REQUEST, 1);

        starting.markOwnMessage(own);
        starting.check(own);
    }

    @Test
    public void aReplyToTheSupervisorGoesThroughWhileItStarts() throws Exception {
        System.setProperty(AccessControlMode.PROPERTY, "enforce");
        AccessControlAuthority starting = new AccessControlAuthority(SUPERVISOR + "/Directory");

        starting.check(request(GROUND, SUPERVISOR + "/nanosat-mo-supervisor-consumer",
                InteractionType.REQUEST, 2));
    }

    @Test
    public void onceReadyTheModeDecides() throws Exception {
        System.setProperty(AccessControlMode.PROPERTY, "audit");
        AccessControlAuthority authority = new AccessControlAuthority(SUPERVISOR + "/Directory");
        authority.setReady();

        // Audit mode lets a call without credentials through, and only logs it
        authority.check(request(GROUND, SUPERVISOR + COMMAND_EXECUTOR, InteractionType.REQUEST, 1));
    }

    private static MALMessageHeader request(String from, String to, InteractionType type, int stage) {
        return new MALMessageHeader(new Identifier(from + "/consumer"), new Blob(), new Identifier(to),
                Time.now(), type, new UOctet((short) stage), 1L, SMHelper.SM_AREA_NUMBER,
                new UShort(COMMAND_EXECUTOR_SERVICE), new UShort(RUN_COMMAND), SMHelper.SM_AREA_VERSION,
                Boolean.FALSE, new NamedValueList());
    }
}
