/* ----------------------------------------------------------------------------
 * Copyright (C) 2025      European Space Agency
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

import esa.mo.helpertools.misc.Const;
import esa.mo.nmf.accesscontrol.AccessControlMode;
import esa.mo.nmf.accesscontrol.CredentialsMode;
import esa.mo.nmf.environment.Deployment;
import esa.mo.nmf.environment.AppsIsolationMode;
import esa.mo.nmf.nmfpackage.NMFPackageBuilder;
import esa.mo.nmf.nmfpackage.metadata.Metadata;
import esa.mo.nmf.nmfpackage.metadata.MetadataMission;
import esa.mo.nmf.nmfpackage.metadata.MetadataNMF;
import java.io.File;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import javax.inject.Inject;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.model.Dependency;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.plugins.annotations.ResolutionScope;
import org.apache.maven.project.MavenProject;
import org.eclipse.aether.RepositorySystem;
import org.eclipse.aether.artifact.DefaultArtifact;
import org.eclipse.aether.resolution.ArtifactRequest;
import org.eclipse.aether.resolution.ArtifactResolutionException;

/**
 * Generates the NanoSat MO Framework filesystem structure for a Linux system.
 *
 * <p>
 * The software baseline gets into the filesystem as two NMF Packages, one with
 * the NMF and one with the software of the mission, which are kept in the
 * packages folder and installed from there. The one with the NMF is the official
 * package of its version, unless the project has other JARs than that package.
 *
 * @author Cesar Coelho
 */
@Mojo(name = "generate-filesystem", defaultPhase = LifecyclePhase.PROCESS_RESOURCES,
        requiresDependencyCollection = ResolutionScope.COMPILE_PLUS_RUNTIME,
        requiresDependencyResolution = ResolutionScope.COMPILE_PLUS_RUNTIME)
public class GenerateFilesystemMojo extends AbstractMojo {

    /** The Maven coordinates of the official package with the NMF, without its version. */
    private static final String GROUP_ID_CORE = "int.esa.nmf.core";
    private static final String ARTIFACT_ID_CORE_PACKAGE = "nmf-core-package";

    /** The name of the package with the NMF. */
    private static final String PACKAGE_NAME_NMF = "nmf";

    /**
     * The project that the NMF Package is referring to.
     */
    @Parameter(defaultValue = "${project}")
    private MavenProject project;

    /**
     * The version of the mission.
     */
    @Parameter(property = "generate-filesystem.missionVersion", defaultValue = "${project.version}")
    private String missionVersion;

    /**
     * The name of the NMF Package with the software of the mission.
     */
    @Parameter(property = "generate-filesystem.missionPackageName", defaultValue = "${project.artifactId}")
    private String missionPackageName;

    /**
     * The main class for the Supervisor.
     */
    @Parameter(property = "generate-filesystem.supervisorMainClass", defaultValue = "${supervisorMainClass}")
    private String supervisorMainClass;

    /**
     * The version of the NMF that the Supervisor was developed against.
     */
    @Parameter(property = "generate-filesystem.nmfVersion", defaultValue = "${esa.nmf.version}")
    private String nmfVersion;

    /**
     * The isolation mode applied to all apps managed by this Supervisor.
     * Supported values are defined in {@link AppsIsolationMode}:
     * <ul>
     * <li>{@code none} (default) — apps run as the user that launched the
     * Supervisor.</li>
     * <li>{@code linux-userspace} — each app runs under a dedicated Linux user
     * account created at install time.</li>
     * <li>{@code bubblewrap} — each app runs inside a bubblewrap sandbox.</li>
     * <li>{@code docker-containers} — each app runs inside a dedicated Docker
     * container.</li>
     * </ul>
     */
    @Parameter(property = "generate-filesystem.appsIsolation", defaultValue = AppsIsolationMode.NONE)
    private String appsIsolation;

    /**
     * Whether the Supervisor refuses to install or update a package that comes
     * without the SHA-256 checksum that its package file is expected to have.
     * The checksum is computed on ground and sent with the install or update
     * request, so that only the exact package file approved on ground is used.
     * A checksum that is given is always checked; this decides whether one is
     * required. On by default; a filesystem for development or simulation may
     * turn it off.
     */
    @Parameter(property = "generate-filesystem.requirePackageChecksum", defaultValue = "true")
    private boolean requirePackageChecksum;

    /**
     * The access control mode, which decides what happens when an App uses a
     * service that it was not granted:
     * <ul>
     * <li>{@code off} — no checks.</li>
     * <li>{@code audit} — nothing is refused, but every call that enforce would
     * refuse is logged. For development.</li>
     * <li>{@code enforce} — the call is refused. For flight. The default.</li>
     * </ul>
     */
    @Parameter(property = "generate-filesystem.accessControl", defaultValue = "enforce")
    private String accessControl;

    /**
     * How callers prove their credentials to the Supervisor:
     * <ul>
     * <li>{@code signed} — each request is signed with the credential, which is
     * never sent, and a request cannot be sent again. The default.</li>
     * <li>{@code plain} — the credential is sent as it is. Only for a mission
     * whose Supervisor can be reached solely through the loopback.</li>
     * </ul>
     */
    @Parameter(property = "generate-filesystem.accessControlCredentials", defaultValue = "signed")
    private String accessControlCredentials;

    /**
     * Files of the mission to add to the root of the generated filesystem, each
     * given as a path. A directory is added under its own name, a file on its
     * own. They are added last, so a mission can also replace what the generator
     * wrote.
     */
    @Parameter(property = "generate-filesystem.additionalFiles")
    private List<File> additionalFiles;

    /**
     * The mission and spacecraft designation written into
     * {@code etc/mission.properties}. See {@link Mission}.
     */
    @Parameter
    private Mission mission;

    /**
     * The time that a reproducible build stamps its output with, from the
     * Maven property {@code project.build.outputTimestamp}. When it is set, the
     * packages are stamped with it, so that every build gives the same files.
     */
    @Parameter(defaultValue = "${project.build.outputTimestamp}")
    private String outputTimestamp;

    @Parameter(defaultValue = "${session}", readonly = true, required = true)
    private MavenSession session;

    private final RepositorySystem repositorySystem;

    /**
     * Constructor, with which Maven injects the components that the mojo uses.
     *
     * @param repositorySystem finds the official package with the NMF
     */
    @Inject
    public GenerateFilesystemMojo(RepositorySystem repositorySystem) {
        this.repositorySystem = repositorySystem;
    }

    @Override
    public void execute() throws MojoExecutionException {
        getLog().info("Generating Linux Filesystem...");

        getLog().info("\n--------- NMF Linux - Filesystem Generator ---------\n");
        getLog().info("Input values:");
        getLog().info(">> mainClass = " + supervisorMainClass);
        getLog().info(">> nmfVersion = " + nmfVersion);
        getLog().info(">> version = " + missionVersion);
        getLog().info(">> missionPackageName = " + missionPackageName);
        getLog().info(">> appsIsolation = " + appsIsolation);
        getLog().info(">> requirePackageChecksum = " + requirePackageChecksum);
        getLog().info(">> accessControl = " + accessControl);

        if (!AccessControlMode.parse(accessControl).configName().equalsIgnoreCase(accessControl.trim())) {
            throw new MojoExecutionException("The accessControl mode '" + accessControl
                    + "' is not valid. It must be off, audit or enforce.");
        }

        getLog().info(">> accessControlCredentials = " + accessControlCredentials);
        if (!CredentialsMode.parse(accessControlCredentials).configName()
                .equalsIgnoreCase(accessControlCredentials.trim())) {
            throw new MojoExecutionException("The accessControlCredentials mode '" + accessControlCredentials
                    + "' is not valid. It must be signed or plain.");
        }

        if (supervisorMainClass == null) {
            throw new MojoExecutionException("The supervisorMainClass tag is not defined!"
                    + " Please include in the <configuration> tag:\n"
                    + "-> \t\t<configuration>\n"
                    + "-> \t\t\t<supervisorMainClass>${assembly.mainClass}</supervisorMainClass>\n"
                    + "-> \t\t</configuration>\n\n\n"
                    + "-> Or add to the <properties> tag the mainclass. Example:\n"
                    + "-> \t\t<properties>\n"
                    + "-> \t\t\t<supervisorMainClass>esa.mo.nmf.mission.MissionSupervisor</supervisorMainClass>\n"
                    + "-> \t\t</properties>\n\n\n");
        }

        if ("${esa.nmf.version}".equals(nmfVersion)) {
            throw new MojoExecutionException("The nmfVersion property needs to "
                    + "be defined!\nPlease use the <nmfVersion> tag inside the "
                    + "<configuration> tag!\n");
        }

        if (!Metadata.isValidPackageName(missionPackageName) || PACKAGE_NAME_NMF.equals(missionPackageName)) {
            throw new MojoExecutionException("The missionPackageName '" + missionPackageName + "' is not valid. "
                    + "It may only contain letters, digits, '.', '_', '+' and '-', must start with a letter "
                    + "or a digit, and cannot be '" + PACKAGE_NAME_NMF + "'.");
        }

        File outputDir = new File(project.getBuild().getDirectory(), "space-filesystem");
        FilesystemGenerator filesystem = new FilesystemGenerator(outputDir);

        try {
            // Add the logging.properties file
            String file_logging = "logging.properties";
            getLog().info("  >> Adding DIR_ETC: " + file_logging);
            filesystem.addResource(Deployment.DIR_ETC, file_logging);
        } catch (IOException ex) {
            throw new MojoExecutionException(ex);
        }

        // Add the mission.properties file
        if (mission == null) {
            throw new MojoExecutionException("The <mission> configuration is not defined!"
                    + " Please include in the <configuration> tag:\n"
                    + "-> \t\t<mission>\n"
                    + "-> \t\t\t<missionName>...</missionName>\n"
                    + "-> \t\t\t<spacecraftName>...</spacecraftName>\n"
                    + "-> \t\t\t<organizationAbbreviation>...</organizationAbbreviation>\n"
                    + "-> \t\t</mission>\n\n\n");
        }
        try {
            mission.checkRequiredFields();
        } catch (IllegalArgumentException ex) {
            throw new MojoExecutionException("Invalid <mission> configuration: " + ex.getMessage());
        }
        try {
            getLog().info("  >> Adding DIR_ETC: " + Deployment.FILE_MISSION_PROPERTIES);
            filesystem.addGeneratedFile(Deployment.DIR_ETC, Deployment.FILE_MISSION_PROPERTIES,
                    mission.toPropertiesContent());
        } catch (IOException ex) {
            throw new MojoExecutionException(ex);
        }

        for (Object aaa : project.getDependencies()) {
            Dependency dependency = (Dependency) aaa;
            getLog().info(">> Dependency = " + dependency.toString());

            // Go inside each dependency and check if it is default!
        }

        // The JARs of the software baseline, by file name
        SortedMap<String, File> nmfJars = new TreeMap<>();
        SortedMap<String, File> missionJars = new TreeMap<>();

        for (Object unresolvedArtifact : this.project.getArtifacts()) {
            Artifact artifact = (Artifact) unresolvedArtifact;
            String artifactId = artifact.getGroupId();

            // Only jars belong on the classpath directories; other artifact
            // types (e.g. nmfpack, handled by install-packages) are skipped
            File artifactFile = artifact.getFile();
            if (artifactFile == null || !artifactFile.getName().endsWith(".jar")) {
                getLog().info("  >> Skipping non-jar artifact: " + artifact.toString());
                continue;
            }

            boolean isMO = artifactId.contains("int.esa.ccsds.mo");
            boolean isNMFCore = artifactId.contains("int.esa.nmf.core");

            // Resolves transitive dependencies like sqlite pulled in by nmf-core
            boolean fromNMFCore = false;
            List<String> trail = artifact.getDependencyTrail();
            if (trail != null) {
                for (String step : trail) {
                    if (step.contains(":nmf-core:")) {
                        fromNMFCore = true;
                        break;
                    }
                }
            }

            if (isMO || isNMFCore || fromNMFCore) {
                StringBuilder str = new StringBuilder();
                str.append(artifact.getGroupId()).append(":");
                str.append(artifact.getArtifactId()).append(":");
                str.append(artifact.getVersion());
                getLog().info("  >> Adding DIR_JARS_NMF: " + artifact.toString());
                nmfJars.put(artifactFile.getName(), artifactFile);
            } else {
                getLog().info("---\nFor dependency:");
                getLog().info("  >> GroupId = " + artifact.getGroupId());
                getLog().info("  >> ArtifactId = " + artifact.getArtifactId());
                getLog().info("  >> Version = " + artifact.getVersion());
                getLog().info("  >> Adding DIR_JARS_MISSION: " + artifact.toString());
                missionJars.put(artifactFile.getName(), artifactFile);
            }
        }

        File nmfRootDir = new File(outputDir, Deployment.DIR_NMF);
        addBaselinePackages(nmfRootDir, nmfJars, missionJars);

        // Generate the bootloader script and its domain (baseline files,
        // config, checksum manifests). Must run after the jars are in place,
        // because the checksum manifests cover the final directory contents.
        getLog().info("  >> Generating the bootloader: script, baselines, checksums");
        try {
            BootloaderGenerator bootloader = new BootloaderGenerator(nmfRootDir);
            bootloader.generate(nmfVersion, missionVersion, supervisorMainClass, appsIsolation,
                    requirePackageChecksum, AccessControlMode.parse(accessControl).configName(),
                    CredentialsMode.parse(accessControlCredentials).configName());
        } catch (IOException ex) {
            throw new MojoExecutionException(ex);
        }

        if (additionalFiles != null) {
            for (File file : additionalFiles) {
                if (!file.exists()) {
                    throw new MojoExecutionException("The additionalFiles entry does not exist: " + file);
                }
                getLog().info("  >> Adding to the filesystem root: " + file);
                filesystem.addFileOrDirectory(file);
            }
        }
    }

    /** Puts the NMF and the software of the mission in the filesystem, each from its package. */
    private void addBaselinePackages(File nmfRootDir, SortedMap<String, File> nmfJars,
            SortedMap<String, File> missionJars) throws MojoExecutionException {
        if (nmfJars.isEmpty() || missionJars.isEmpty()) {
            throw new MojoExecutionException("The project must have the Supervisor of the mission as a dependency: "
                    + nmfJars.size() + " JARs of the NMF and " + missionJars.size() + " JARs of the mission were found");
        }
        File buildDir = new File(project.getBuild().getDirectory());
        Instant timestamp = NMFPackageBuilder.parseOutputTimestamp(outputTimestamp);
        BaselinePackagesGenerator generator = new BaselinePackagesGenerator(nmfRootDir);
        try {
            File nmfPackage = findOfficialPackage(nmfJars);
            if (nmfPackage == null) {
                nmfPackage = BaselinePackagesGenerator.createPackage(
                        new MetadataNMF(PACKAGE_NAME_NMF, nmfVersion), nmfJars, timestamp, buildDir);
            }
            getLog().info("  >> Adding and installing the package with the NMF: " + nmfPackage);
            generator.add(nmfPackage);

            File missionPackage = BaselinePackagesGenerator.createPackage(
                    new MetadataMission(missionPackageName, missionVersion), missionJars, timestamp, buildDir);
            getLog().info("  >> Adding and installing the package with the mission: " + missionPackage);
            generator.add(missionPackage);
        } catch (IOException ex) {
            throw new MojoExecutionException("The software baseline could not be packaged and installed: "
                    + ex.getMessage(), ex);
        }
    }

    /**
     * Finds the official package with the NMF in the Maven repositories. Without
     * it, or if the project has other JARs, for example because it overrides the
     * version of a library, the caller has to make the package itself.
     */
    private File findOfficialPackage(SortedMap<String, File> nmfJars) throws IOException {
        DefaultArtifact coordinates = new DefaultArtifact(GROUP_ID_CORE, ARTIFACT_ID_CORE_PACKAGE,
                Const.NMF_PACKAGE_SUFFIX, nmfVersion);
        String reason;
        try {
            File official = repositorySystem.resolveArtifact(session.getRepositorySession(),
                    new ArtifactRequest(coordinates, project.getRemoteProjectRepositories(), null))
                    .getArtifact().getFile();
            SortedSet<String> different = BaselinePackagesGenerator.compareJars(official, nmfJars);
            if (different.isEmpty()) {
                return official;
            }
            reason = "the project does not have the same JARs as the official package " + coordinates + ": " + different;
        } catch (ArtifactResolutionException ex) {
            getLog().debug(ex);
            reason = "the official package was not found: " + coordinates;
        }
        getLog().warn("The package with the NMF is made from the JARs of this project, because " + reason
                + ". A delta for this spacecraft has to be made from this package, which is also in the packages"
                + " folder of the filesystem, and not from the official one.");
        return null;
    }
}
