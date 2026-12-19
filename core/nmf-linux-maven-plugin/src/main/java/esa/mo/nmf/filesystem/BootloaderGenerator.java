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
package esa.mo.nmf.filesystem;

import esa.mo.nmf.accesscontrol.NMFAccessControl;
import esa.mo.nmf.environment.AppsIsolationMode;
import esa.mo.nmf.environment.Deployment;
import esa.mo.nmf.environment.SoftwareBaseline;
import esa.mo.nmf.mcadapters.ClockMCAdapter;
import esa.mo.nmf.nmfpackage.utils.ChecksumGenerator;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Generates everything the NMF Bootloader consumes: the bootloader script
 * itself, the software baseline files, the bootloader configuration, the
 * checksum manifests of the baseline directories, and the Boot Report
 * directory. See the NMF Bootloader Specification in the documentation.
 *
 * <p>
 * The bootloader script is a static resource copied verbatim: all
 * variability lives in the generated {@code bootloader/} properties files.
 *
 * @author Cesar Coelho
 */
public class BootloaderGenerator {

    /**
     * The script is the single entry point for starting the Supervisor. The
     * historical name is kept so mission tooling and procedures stay valid.
     */
    public static final String BOOTLOADER_SCRIPT = "start_supervisor.sh";

    /**
     * Makes the mission designation of a spacecraft say which of a fleet it is,
     * from what it is told when it is started. A spacecraft started with
     * nothing to say keeps the designation it was built with, so it costs a
     * mission of one spacecraft nothing.
     */
    public static final String MISSION_SCRIPT = "configure_mission.sh";

    /**
     * The provisioning and hardening script for the linux-userspace apps
     * isolation mode. Only generated when that mode is selected.
     */
    public static final String SETUP_LINUX_USERSPACE_SCRIPT = "setup_linux_userspace.sh";

    /**
     * The root-owned clock helper that the linux-userspace setup script
     * installs, and that the Supervisor may run through sudo.
     */
    public static final String CLOCK_HELPER_PATH = "/usr/local/sbin/nmf-set-clock";

    /**
     * The version of the script-to-baseline-files interface contract.
     */
    public static final String SCHEMA_VERSION = SoftwareBaseline.SCHEMA_VERSION;

    private static final String DEFAULT_MAX_REPORT_FILE_SIZE_KB = "100";
    private static final String DEFAULT_MIN_FREE_DISK_KB = "10240";
    private static final String DEFAULT_BOOT_CONFIRM_TIMEOUT_S = "60";
    private static final String DEFAULT_BOOT_MAX_ATTEMPTS = "2";
    private static final String DEFAULT_PROMOTION_SOAK_S = "60";

    private final File nmfRootDir;

    /**
     * The Constructor.
     *
     * @param nmfRootDir The NMF root directory of the generated filesystem.
     */
    public BootloaderGenerator(File nmfRootDir) {
        this.nmfRootDir = nmfRootDir;
    }

    /**
     * Generates the bootloader files, with a checksum required for install
     * and update, and access control enforced.
     *
     * @param nmfVersion The version of the NMF baseline.
     * @param missionVersion The version of the mission baseline.
     * @param supervisorMainClass The main class of the Supervisor.
     * @param appsIsolation The apps isolation mode.
     * @throws IOException if a file could not be generated.
     */
    public void generate(String nmfVersion, String missionVersion,
            String supervisorMainClass, String appsIsolation) throws IOException {
        generate(nmfVersion, missionVersion, supervisorMainClass, appsIsolation, true);
    }

    /**
     * Generates the bootloader script and its domain. Must be called after
     * the baseline jar directories have been populated, because the checksum
     * manifests cover their final contents.
     *
     * @param nmfVersion The NMF framework version of the deployed baseline.
     * @param missionVersion The mission software version of the deployed
     * baseline.
     * @param supervisorMainClass The main class of the Supervisor.
     * @param appsIsolation The apps isolation mode.
     * @param requirePackageChecksum Whether install and update refuse a package
     * that comes without its expected checksum.
     * @throws IOException if a file could not be generated.
     */
    public void generate(String nmfVersion, String missionVersion,
            String supervisorMainClass, String appsIsolation,
            boolean requirePackageChecksum) throws IOException {
        generate(nmfVersion, missionVersion, supervisorMainClass, appsIsolation, requirePackageChecksum, "enforce");
    }

    /**
     * Generates the bootloader script and its domain. Must be called after
     * the baseline jar directories have been populated, because the checksum
     * manifests cover their final contents.
     *
     * @param nmfVersion The NMF framework version of the deployed baseline.
     * @param missionVersion The mission software version of the deployed
     * baseline.
     * @param supervisorMainClass The main class of the Supervisor.
     * @param appsIsolation The apps isolation mode.
     * @param requirePackageChecksum Whether install and update refuse a package
     * that comes without its expected checksum.
     * @param accessControl The access control mode: off, audit or enforce.
     * @throws IOException if a file could not be generated.
     */
    public void generate(String nmfVersion, String missionVersion,
            String supervisorMainClass, String appsIsolation,
            boolean requirePackageChecksum, String accessControl) throws IOException {
        generate(nmfVersion, missionVersion, supervisorMainClass, appsIsolation, requirePackageChecksum,
                accessControl, "signed");
    }

    /**
     * Generates the bootloader script and its domain. Must be called after
     * the baseline jar directories have been populated, because the checksum
     * manifests cover their final contents.
     *
     * @param nmfVersion The NMF framework version of the deployed baseline.
     * @param missionVersion The mission software version of the deployed
     * baseline.
     * @param supervisorMainClass The main class of the Supervisor.
     * @param appsIsolation The apps isolation mode.
     * @param requirePackageChecksum Whether install and update refuse a package
     * that comes without its expected checksum.
     * @param accessControl The access control mode: off, audit or enforce.
     * @param accessControlCredentials How callers prove their credentials:
     * signed or plain.
     * @throws IOException if a file could not be generated.
     */
    public void generate(String nmfVersion, String missionVersion,
            String supervisorMainClass, String appsIsolation,
            boolean requirePackageChecksum, String accessControl,
            String accessControlCredentials) throws IOException {
        // The bootloader script: a static resource, copied verbatim
        copyResource(BOOTLOADER_SCRIPT);

        // The designation script, likewise: it reads the environment at start
        // and writes what it says into etc/mission.properties.
        copyResource(MISSION_SCRIPT);

        // The bootloader domain: the three baseline files and the config
        File bootloaderDir = new File(nmfRootDir, Deployment.DIR_BOOTLOADER);
        bootloaderDir.mkdirs();

        // Right after deployment the three roles point at the same baseline
        // and the fallback ladder degenerates gracefully
        String baseline = baselineContent(nmfVersion, missionVersion, supervisorMainClass);
        writeFile(new File(bootloaderDir, Deployment.FILE_BASELINE_PRIMARY), baseline);
        writeFile(new File(bootloaderDir, Deployment.FILE_BASELINE_SECONDARY), baseline);
        writeFile(new File(bootloaderDir, Deployment.FILE_BASELINE_FACTORY), baseline);

        String config = "# NMF Bootloader configuration\n"
                + "apps-isolation=" + appsIsolation + "\n"
                + "require-package-checksum=" + requirePackageChecksum + "\n"
                + "access-control=" + accessControl + "\n"
                + "# signed: callers prove their credentials and never send them. plain: they send\n"
                + "# them as they are, which is safe only if the Supervisor is reachable solely\n"
                + "# through the loopback.\n"
                + "access-control-credentials=" + accessControlCredentials + "\n"
                + "max-report-file-size-kb=" + DEFAULT_MAX_REPORT_FILE_SIZE_KB + "\n"
                + "min-free-disk-kb=" + DEFAULT_MIN_FREE_DISK_KB + "\n"
                + "boot-confirm-timeout-s=" + DEFAULT_BOOT_CONFIRM_TIMEOUT_S + "\n"
                + "boot-max-attempts=" + DEFAULT_BOOT_MAX_ATTEMPTS + "\n"
                + "promotion-soak-s=" + DEFAULT_PROMOTION_SOAK_S + "\n";
        writeFile(new File(bootloaderDir, Deployment.FILE_BOOTLOADER_CONFIG), config);

        // The security posture the filesystem was generated with, kept apart from
        // the editable config.properties so that the bootloader and the Supervisor
        // can warn when the running configuration differs from it. Under
        // linux-userspace isolation this file is locked to root.
        String securityBaseline = "# NMF security baseline: the posture this filesystem was generated with.\n"
                + "# The bootloader and the Supervisor warn when the running configuration differs from it.\n"
                + "access-control=" + accessControl + "\n"
                + "access-control-credentials=" + accessControlCredentials + "\n"
                + "require-package-checksum=" + requirePackageChecksum + "\n";
        writeFile(new File(bootloaderDir, Deployment.FILE_SECURITY_BASELINE), securityBaseline);

        // The supervisor secret, new for each filesystem: requests that present
        // it may call every service. It stays in the bootloader directory, which
        // only the Supervisor can read under linux-userspace isolation.
        writeFile(new File(bootloaderDir, Deployment.FILE_SUPERVISOR_SECRET),
                NMFAccessControl.toText(NMFAccessControl.newCredential()) + "\n");

        // The Boot Report directory
        new File(new File(nmfRootDir, Deployment.DIR_LOGS), Deployment.DIR_BOOTLOADER).mkdirs();

        // The checksum manifests of the baseline jar directories
        ChecksumGenerator.writeChecksumsFile(
                new File(new File(nmfRootDir, Deployment.DIR_JARS_NMF), nmfVersion));
        ChecksumGenerator.writeChecksumsFile(
                new File(new File(nmfRootDir, Deployment.DIR_JARS_MISSION), missionVersion));

        // The provisioning/hardening script, only for linux-userspace mode
        if (AppsIsolationMode.LINUX_USERSPACE.equals(appsIsolation)) {
            copyResource(SETUP_LINUX_USERSPACE_SCRIPT);
            writeSetClockDriver();
        }
    }

    private static String baselineContent(String nmfVersion, String missionVersion,
            String supervisorMainClass) {
        return "# NMF Software Baseline\n"
                + "schema-version=" + SCHEMA_VERSION + "\n"
                + "nmf-version=" + nmfVersion + "\n"
                + "mission-version=" + missionVersion + "\n"
                + "java=system\n"
                + "main-class=" + supervisorMainClass + "\n";
    }

    /**
     * Writes drivers/set-clock, which the clock action of the Supervisor runs.
     * Setting the clock needs root, so it calls the clock helper through sudo.
     * The helper itself lives outside the NMF directory, which the Supervisor
     * owns. A mission may replace this file, or delete it to remove the action.
     */
    private void writeSetClockDriver() throws IOException {
        File driversDir = new File(nmfRootDir, Deployment.DIR_DRIVERS);
        driversDir.mkdirs();
        File setClock = new File(driversDir, ClockMCAdapter.SET_CLOCK_EXECUTABLE);
        writeFile(setClock, "#!/bin/sh\n"
                + "# Shifts the clock by the delta in milliseconds given as the only argument.\n"
                + "# Generated by the nmf-linux-maven-plugin: setting the clock needs root, so this\n"
                + "# calls the root-owned helper that setup_linux_userspace.sh installs.\n"
                + "exec sudo -n " + CLOCK_HELPER_PATH + " \"$@\"\n");
        setClock.setExecutable(true, false);
    }

    private void copyResource(String filename) throws IOException {
        File destination = new File(nmfRootDir, filename);

        try (java.io.InputStream inputStream
                = BootloaderGenerator.class.getClassLoader().getResourceAsStream(filename)) {
            if (inputStream == null) {
                throw new IOException("Resource not found: " + filename);
            }
            Files.copy(inputStream, destination.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
        destination.setExecutable(true, false);
    }

    private static void writeFile(File file, String content) throws IOException {
        Files.write(file.toPath(), content.getBytes(StandardCharsets.UTF_8));
    }
}
