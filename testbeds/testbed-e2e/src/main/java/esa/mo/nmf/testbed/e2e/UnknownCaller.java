/*
 *  ----------------------------------------------------------------------------
 *  Copyright (C) 2026      European Space Agency
 *                          European Space Operations Centre
 *                          Darmstadt
 *                          Germany
 *  ----------------------------------------------------------------------------
 *  System                : ESA NanoSat MO Framework
 *  ----------------------------------------------------------------------------
 *  Licensed under European Space Agency Public License (ESA-PL) Weak Copyleft – v2.4
 *  You may not use this file except in compliance with the License.
 *
 *  Except as expressly set forth in this License, the Software is provided to
 *  You on an "as is" basis and without warranties of any kind, including without
 *  limitation merchantability, fitness for a particular purpose, absence of
 *  defects or errors, accuracy or non-infringement of intellectual property rights.
 *
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 *  ----------------------------------------------------------------------------
 */
package esa.mo.nmf.testbed.e2e;

import esa.mo.sm.impl.consumer.AppsLauncherConsumerServiceImpl;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import org.ccsds.moims.mo.mal.AuthenticationFailedException;
import org.ccsds.moims.mo.mal.AuthorisationFailException;
import org.ccsds.moims.mo.mal.DestinationTransientException;
import org.ccsds.moims.mo.mal.MALException;
import org.ccsds.moims.mo.mal.MOErrorException;
import org.ccsds.moims.mo.mal.helpertools.connections.SingleConnectionDetails;
import org.ccsds.moims.mo.mal.structures.Identifier;
import org.ccsds.moims.mo.mal.structures.IdentifierList;

/**
 * A caller of the Supervisor that holds no credential: it runs in a process
 * of its own, which has none of the credentials of the testbed. It reads the
 * URI of the Supervisor's Apps Launcher service from its standard input, then
 * asks it for the list of Apps every 20 ms, until its standard input ends.
 * Listing the Apps needs a permission that a caller without credential does
 * not have.
 * <p>
 * It prints one line for each request: {@code ACCEPTED} if the Supervisor
 * answered it, {@code REFUSED} if the Supervisor refused it as unauthorised,
 * {@code ERROR} for another error, and {@code UNREACHABLE} if the request did
 * not reach the service, as before the Supervisor opens its port.
 */
public final class UnknownCaller {

    private static final long PERIOD_MS = 20;

    private static volatile boolean stopped;

    private UnknownCaller() {
    }

    /**
     * Runs the caller.
     *
     * @param args not used
     * @throws Exception if the standard input cannot be read
     */
    public static void main(final String[] args) throws Exception {
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        System.out.println("WAITING");
        String uri = in.readLine();
        if (uri == null) {
            return;
        }
        Thread stopper = new Thread(() -> {
            try {
                while (in.readLine() != null) {
                    // Only the end of the standard input matters
                }
            } catch (IOException ex) {
                // Taken as the end
            }
            stopped = true;
        }, "UnknownCaller-stop");
        stopper.setDaemon(true);
        stopper.start();

        AppsLauncherConsumerServiceImpl appsLauncher = new AppsLauncherConsumerServiceImpl(
                new SingleConnectionDetails(uri, uri, new IdentifierList(), null), null);
        IdentifierList allApps = new IdentifierList();
        allApps.add(new Identifier("*"));
        while (!stopped) {
            System.out.println(call(appsLauncher, allApps));
            Thread.sleep(PERIOD_MS);
        }
        System.exit(0);
    }

    private static String call(final AppsLauncherConsumerServiceImpl appsLauncher, final IdentifierList apps) {
        try {
            appsLauncher.getAppsLauncherStub().listApp(apps, new Identifier("*"));
            return "ACCEPTED";
        } catch (AuthenticationFailedException ex) {
            return "REFUSED " + ex.getClass().getSimpleName();
        } catch (AuthorisationFailException ex) {
            return "REFUSED " + ex.getClass().getSimpleName();
        } catch (DestinationTransientException ex) {
            // The Supervisor refuses every call while it starts
            return "REFUSED " + ex.getClass().getSimpleName();
        } catch (MOErrorException ex) {
            return "ERROR " + ex.getClass().getSimpleName() + ": " + ex.getMessage();
        } catch (MALException ex) {
            return "UNREACHABLE " + ex.getClass().getSimpleName() + ": " + ex.getMessage();
        }
    }
}
