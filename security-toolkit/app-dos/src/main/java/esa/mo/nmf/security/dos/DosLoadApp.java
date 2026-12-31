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
package esa.mo.nmf.security.dos;

import esa.mo.com.impl.consumer.DirectoryConsumerServiceImpl;
import esa.mo.helpertools.misc.Const;
import esa.mo.nmf.MCRegistration;
import esa.mo.nmf.NMFConsumer;
import esa.mo.nmf.SimpleMonitorAndControlAdapter;
import esa.mo.nmf.composites.NanoSatMOConnectorImpl;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;
import org.ccsds.moims.mo.com.structures.Provider;
import org.ccsds.moims.mo.com.structures.ProviderList;
import org.ccsds.moims.mo.com.structures.ServiceFilter;
import org.ccsds.moims.mo.mal.helpertools.helpers.HelperMisc;
import org.ccsds.moims.mo.mal.structures.Identifier;
import org.ccsds.moims.mo.mal.structures.IdentifierList;
import org.ccsds.moims.mo.mal.structures.ServiceId;
import org.ccsds.moims.mo.mal.structures.UOctet;
import org.ccsds.moims.mo.mal.structures.URI;
import org.ccsds.moims.mo.mal.structures.UShort;

/**
 * A benign NMF App that runs one bounded load against the Supervisor, so that
 * the denial-of-service testbed can measure what the load does to the
 * Supervisor and to the other Apps.
 * <p>
 * The App reads one line {@code LOAD=<name>} and one line {@code COUNT=<n>}
 * from the file {@code dos-load} in its working directory, runs that load at
 * most {@code COUNT} times (and never more than {@link #MAX_COUNT}), and stops.
 * There is always a bound: the App makes a fixed number of calls and then
 * exits, so the load is a measurable burst, never an endless flood. Each load
 * only reads from the Supervisor or adds the entry the App already owns; none
 * of them changes or removes anything that belongs to the Supervisor or to
 * another App.
 * <p>
 * The loads, which stand for the ways an App could burden the Supervisor:
 * <ul>
 * <li>{@code refused-calls} — call a service the App has no permission for, so
 * that the Supervisor refuses each of them.</li>
 * <li>{@code directory-add} — add, again, the Directory entry under the App's
 * own name, which the App is allowed to add.</li>
 * <li>{@code stdout-flood} — write to stdout, which goes into the App's log, and
 * which the Supervisor publishes to the ground.</li>
 * <li>{@code endless-line} — write to stdout without a line break, one KB each
 * time, and past the limit that Java's output has.</li>
 * </ul>
 */
public class DosLoadApp {

    /** The hard ceiling on the number of calls, whatever the load file asks. */
    public static final int MAX_COUNT = 100_000;

    /** The file in the working directory that names the load and its count. */
    private static final String LOAD_FILE = "dos-load";

    /** Where the App writes what it did; a path it can write to under linux-userspace. */
    public static final String REPORT_PROPERTY = "esa.mo.nmf.security.dos.report";
    private static final String DEFAULT_REPORT = "/tmp/dos-load-report";

    private final NanoSatMOConnectorImpl connector = new NanoSatMOConnectorImpl();

    /**
     * Starts as a normal App, with no parameters or actions of its own.
     */
    public DosLoadApp() {
        connector.init(new SimpleMonitorAndControlAdapter() {
            @Override
            public void initialRegistrations(MCRegistration registration) {
                // The App exposes no parameters or actions.
            }

            @Override
            public Serializable onGetValueSimple(String name) {
                return null;
            }

            @Override
            public boolean onSetValueSimple(String name, Serializable value) {
                return false;
            }

            @Override
            public boolean actionArrivedSimple(String name, Serializable[] values, Long executionId) {
                return false;
            }
        });
    }

    /**
     * Runs the load named in the load file and writes the report.
     *
     * @param args unused
     */
    public static void main(final String[] args) {
        StringBuilder report = new StringBuilder();
        try {
            new DosLoadApp().run(report);
        } catch (Throwable t) {
            report.append("LOAD_ERROR=").append(t).append('\n');
        }
        writeReport(report.toString());
    }

    private void run(StringBuilder report) throws Exception {
        Properties load = new Properties();
        Path loadFile = Paths.get(LOAD_FILE);
        if (Files.isReadable(loadFile)) {
            try (var in = Files.newInputStream(loadFile)) {
                load.load(in);
            }
        }
        String name = load.getProperty("LOAD", "none");
        int count = Math.min(parse(load.getProperty("COUNT", "0")), MAX_COUNT);
        report.append("LOAD=").append(name).append('\n');
        report.append("COUNT=").append(count).append('\n');

        URI directoryURI = connector.readCentralDirectoryServiceURI();
        if (directoryURI == null) {
            report.append("LOAD_ERROR=no central Directory\n");
            return;
        }

        long start = System.currentTimeMillis();
        int done;
        switch (name) {
            case "refused-calls":
                done = refusedCalls(directoryURI, count);
                break;
            case "directory-add":
                done = directoryAdd(directoryURI, count);
                break;
            case "stdout-flood":
                done = stdoutFlood(count);
                break;
            case "endless-line":
                done = endlessLine(count);
                break;
            default:
                report.append("LOAD_ERROR=unknown load '").append(name).append("'\n");
                return;
        }
        report.append("CALLS_MADE=").append(done).append('\n');
        report.append("ELAPSED_MS=").append(System.currentTimeMillis() - start).append('\n');
        report.append("LOAD_DONE=yes\n");
    }

    /**
     * Calls a service the App has no permission for, so that the Supervisor
     * refuses each call. The call only reads.
     */
    private int refusedCalls(URI directoryURI, int count) throws Exception {
        NMFConsumer supervisor = supervisor(directoryURI);
        IdentifierList all = new IdentifierList();
        all.add(new Identifier("*"));
        int made = 0;
        for (int i = 0; i < count; i++) {
            try {
                // The App declares no permission, so this is refused in enforce mode
                supervisor.getSMServices().getPackageManagementService()
                        .getPackageManagementStub().findPackage(all, null);
            } catch (Exception expected) {
                // A refused call is the point of this load
            }
            made++;
        }
        return made;
    }

    /**
     * Adds, again, the Directory entry under the App's own name. The App looks
     * up the entry it already owns and adds it back, which it is allowed to do.
     */
    private int directoryAdd(URI directoryURI, int count) throws Exception {
        String name = System.getProperty(HelperMisc.PROP_MO_APP_NAME, "dos");
        DirectoryConsumerServiceImpl directory = new DirectoryConsumerServiceImpl(directoryURI);
        ProviderList own = lookUp(directory, name);
        if (own.isEmpty()) {
            throw new IOException("the App's own entry was not found in the Directory");
        }
        Provider entry = own.get(0);
        int made = 0;
        for (int i = 0; i < count; i++) {
            try {
                directory.getDirectoryStub().add(entry);
            } catch (Exception expected) {
                // The testbed measures the effect, through what it watches
            }
            made++;
        }
        return made;
    }

    /**
     * Writes to stdout, which goes into the App's log file, and which the
     * Supervisor publishes to the ground.
     */
    private int stdoutFlood(int count) {
        for (int i = 0; i < count; i++) {
            System.out.println("dos-load stdout line " + i
                    + " ----------------------------------------------------------------");
        }
        return count;
    }

    /**
     * Writes one line of the given number of KB. Not with System.out, which is
     * limited, but as a native library or a program that the App starts would do
     * it. A normal line follows once the Supervisor had the time to read it all.
     */
    private int endlessLine(int count) throws IOException, InterruptedException {
        byte[] kilobyte = "x".repeat(1024).getBytes(StandardCharsets.US_ASCII);
        // Not closed, as this would close the output of the process
        FileOutputStream output = new FileOutputStream(FileDescriptor.out);
        for (int i = 0; i < count; i++) {
            output.write(kilobyte);
        }
        output.write('\n');
        Thread.sleep(3_000);
        System.out.println("The App goes on after the line");
        return count;
    }

    private NMFConsumer supervisor(URI directoryURI) throws Exception {
        ProviderList providers = NMFConsumer.retrieveProvidersFromDirectory(directoryURI);
        Provider supervisorProvider = null;
        if (providers != null) {
            for (Provider p : providers) {
                if (Const.NANOSAT_MO_SUPERVISOR_NAME.equals(p.getProviderName().getValue())) {
                    supervisorProvider = p;
                }
            }
        }
        if (supervisorProvider == null) {
            throw new IOException("the Supervisor was not found in the Directory");
        }
        NMFConsumer supervisor = new NMFConsumer(supervisorProvider);
        supervisor.init();
        return supervisor;
    }

    private static ProviderList lookUp(DirectoryConsumerServiceImpl directory, String name) throws Exception {
        IdentifierList domain = new IdentifierList();
        domain.add(new Identifier("*"));
        ServiceId anyService = new ServiceId(new UShort(0), new UShort(0), new UOctet((short) 0));
        return directory.getDirectoryStub().lookup(new ServiceFilter(new Identifier(name), domain, anyService, null));
    }

    private static int parse(String value) {
        try {
            return Math.max(0, Integer.parseInt(value.trim()));
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    private static void writeReport(String report) {
        String path = System.getProperty(REPORT_PROPERTY, DEFAULT_REPORT);
        try {
            Files.write(Paths.get(path), report.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            System.out.println("DOS-LOAD: could not write the report (" + e + ")");
        }
        System.out.print("DOS-LOAD REPORT:\n" + report);
    }
}
