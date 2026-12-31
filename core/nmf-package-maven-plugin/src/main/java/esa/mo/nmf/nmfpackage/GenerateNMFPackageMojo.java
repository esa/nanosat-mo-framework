/* ----------------------------------------------------------------------------
 * Copyright (C) 2021      European Space Agency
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
package esa.mo.nmf.nmfpackage;

import esa.mo.helpertools.misc.Const;
import esa.mo.nmf.accesscontrol.Permissions;
import esa.mo.nmf.nmfpackage.metadata.MetadataApp;
import esa.mo.nmf.nmfpackage.metadata.MetadataDependency;
import esa.mo.nmf.nmfpackage.utils.ChecksumGenerator;
import esa.mo.nmf.nmfpackage.utils.HelperNMFPackage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.inject.Inject;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.plugins.annotations.ResolutionScope;
import org.apache.maven.project.MavenProject;
import org.apache.maven.project.MavenProjectHelper;

/**
 * Generates the NMF Package for the NMF App
 *
 * @author Cesar Coelho
 */
@Mojo(name = "generate-nmf-package", defaultPhase = LifecyclePhase.PROCESS_RESOURCES,
        requiresDependencyCollection = ResolutionScope.COMPILE_PLUS_RUNTIME,
        requiresDependencyResolution = ResolutionScope.COMPILE_PLUS_RUNTIME)
public class GenerateNMFPackageMojo extends AbstractMojo {

    /**
     * The project that the NMF Package is referring to
     */
    @Parameter(defaultValue = "${project}")
    private MavenProject project;

    /**
     * The time that a reproducible build stamps its output with, from the
     * Maven property {@code project.build.outputTimestamp}. When it is set, the
     * package is stamped with it, so that every build gives the same file.
     */
    @Parameter(defaultValue = "${project.build.outputTimestamp}")
    private String outputTimestamp;

    /** The group of the SDK, whose libraries are packaged with the App. */
    private static final String GROUP_ID_SDK = "int.esa.nmf.sdk";

    private final MavenProjectHelper projectHelper;

    /**
     * The App name of the NMF Package
     */
    @Parameter(property = "generate-nmf-package.name", defaultValue = "${project.artifactId}")
    private String name;

    /**
     * The version of the NMF Package
     */
    @Parameter(property = "generate-nmf-package.version", defaultValue = "${project.version}")
    private String version;

    /**
     * The App main class
     */
    @Parameter(property = "generate-nmf-package.mainClass", defaultValue = "${assembly.mainClass}")
    private String mainClass;

    /**
     * The version of the NMF that the App was developed against
     */
    @Parameter(property = "generate-nmf-package.nmfVersion", defaultValue = "${esa.nmf.version}")
    private String nmfVersion;

    /**
     * The App maximum heap size to be set on the JVM
     */
    @Parameter(property = "generate-nmf-package.maxHeap", defaultValue = "128m")
    private String maxHeap;

    /**
     * The App minimum heap size to be set on the JVM
     */
    @Parameter(property = "generate-nmf-package.minHeap", defaultValue = "16m")
    private String minHeap;

    /**
     * The set of libraries to be added to the .nmfpack
     */
    @Parameter(property = "generate-nmf-package.libs")
    private List<String> libs;

    /**
     * The permissions that the App declares: the services it needs beyond the
     * baseline that every App has, such as {@code Supervisor.Platform.Camera},
     * {@code App.<name>.*} or {@code App.*}. Ground acknowledges them when the
     * App is installed or updated.
     */
    @Parameter(property = "generate-nmf-package.permissions")
    private List<String> permissions;

    /**
     * The set of privileges that an App can have
     */
    public enum Privilege {
        /** Runs with normal, unprivileged user rights. */
        normal,
        /** Runs with administrator rights. */
        admin,
        /** Runs with root rights. */
        root
    }

    /**
     * The privilege that the App needs during runtime
     */
    @Parameter(property = "generate-nmf-package.privilege", defaultValue = "normal")
    private Privilege privilege;

    /**
     * Constructor, with which Maven injects the components that the mojo uses.
     *
     * @param projectHelper attaches the generated package to the project
     */
    @Inject
    public GenerateNMFPackageMojo(MavenProjectHelper projectHelper) {
        this.projectHelper = projectHelper;
    }

    @Override
    public void execute() throws MojoExecutionException {
        getLog().info("Generating NMF Package...");

        getLog().info("\n---------- NMF Package - Generator ----------\n");
        getLog().info("Input values:");
        getLog().info(">> name = " + name);
        getLog().info(">> version = " + version);
        getLog().info(">> mainClass = " + mainClass);
        getLog().info(">> privilege = " + privilege);
        getLog().info(">> nmfVersion = " + nmfVersion);
        getLog().info(">> maxHeap = " + maxHeap);
        getLog().info(">> minHeap = " + minHeap);
        getLog().info(">> permissions = " + permissions);

        if (permissions != null) {
            for (String permission : permissions) {
                if (!Permissions.isValid(permission)) {
                    throw new MojoExecutionException("The permission '" + permission + "' is not valid."
                            + " A permission is Supervisor.<Area>.<Service>, with the area and service as in"
                            + " the MO service definitions (for example Supervisor.Platform.Camera),"
                            + " App.<name>.* for all the services of another App, or App.* for every App.");
                }
            }
        }

        if (mainClass == null) {
            throw new MojoExecutionException("The mainClass tag is not defined!"
                    + " Please include in the <configuration> tag:\n"
                    + "-> \t\t<configuration>\n"
                    + "-> \t\t\t<mainClass>${assembly.mainClass}</mainClass>\n"
                    + "-> \t\t</configuration>\n\n\n"
                    + "-> Or add to the <properties> tag the mainclass. Example:\n"
                    + "-> \t\t<properties>\n"
                    + "-> \t\t\t<assembly.mainClass>esa.mo.nmf.apps.myapp.ExampleApp</assembly.mainClass>\n"
                    + "-> \t\t</properties>\n\n\n");
        }

        if ("null".equals(nmfVersion)) {
            throw new MojoExecutionException("The nmfVersion property needs to "
                    + "be defined!\nPlease use the <nmfVersion> tag inside the "
                    + "<configuration> tag!\n");
        }

        File targetFolder = new File(project.getBuild().getDirectory());

        File myAppFilename;
        String mainJar;

        try {
            myAppFilename = HelperNMFPackage.findAppJarInFolder(targetFolder);
            mainJar = myAppFilename.getName();
            getLog().info(">> mainJar = " + mainJar);
        } catch (IOException ex) {
            String error = "A problem occurred while trying to find the Jar file!";
            Logger.getLogger(GenerateNMFPackageMojo.class.getName()).log(
                    Level.SEVERE, error, ex);
            throw new MojoExecutionException(error, ex);
        }

        // Let's start by taking care of the project dependencies
        // They must also be packaged as NMF Packages that will be shared libraries
        getLog().info("------\nGenerating shared libraries...\n");
        ArrayList<String> dependencies = new ArrayList<>();
        List<String> checksums = new ArrayList<>();

        for (Object unresolvedArtifact : this.project.getArtifacts()) {
            Artifact artifact = (Artifact) unresolvedArtifact;
            String groupId = artifact.getGroupId();

            // The NMF that runs the App provides its own Jars, but not the
            // libraries of the SDK, such as orekit-resources
            boolean isKnown = groupId.contains("int.esa.nmf") && !groupId.equals(GROUP_ID_SDK);
            boolean fromConnector = false;
            List<String> trail = artifact.getDependencyTrail();
            if (trail != null && trail.size() > 2) {
                fromConnector = trail.get(1).contains(":nmf-core:");
            }

            if (isKnown || fromConnector) {
                StringBuilder str = new StringBuilder();
                str.append(artifact.getGroupId()).append(":");
                str.append(artifact.getArtifactId()).append(":");
                str.append(artifact.getVersion());
                getLog().info("  >> Ignoring artifactId: " + str.toString());
            } else {
                getLog().info("---\nFor dependency:");
                getLog().info("  >> GroupId = " + artifact.getGroupId());
                getLog().info("  >> ArtifactId = " + artifact.getArtifactId());
                getLog().info("  >> Version = " + artifact.getVersion());
                dependencies.add(packageJarDependency(artifact, targetFolder));
                checksums.add(sha256Of(artifact.getFile()));
            }
        }

        MetadataApp metadata = new MetadataApp(name, version,
                mainClass, mainJar, maxHeap, minHeap, dependencies, nmfVersion);
        metadata.setAppDependenciesSHA256(checksums);
        metadata.setAppPermissions(permissions);

        NMFPackageBuilder builder = new NMFPackageBuilder(metadata);
        builder.addFileOrDirectory(myAppFilename);

        // Add the external libs or files
        if (libs != null) {
            for (String lib : libs) {
                getLog().info(">> lib: " + lib);
                builder.addFileOrDirectory(lib, "");
            }
        }

        getLog().info("------\nGenerating project NMF Package...\n");
        builder.setTimestamp(NMFPackageBuilder.parseOutputTimestamp(outputTimestamp));
        builder.createPackage(targetFolder);

        File packageFile = new File(project.getBuild().getDirectory(),
                name + "-" + version + "." + Const.NMF_PACKAGE_SUFFIX);
        if (packageFile.exists()) {
            projectHelper.attachArtifact(project, Const.NMF_PACKAGE_SUFFIX, packageFile);
            getLog().info("Attached artifact: " + packageFile.getName());
        }
    }

    private static String sha256Of(File library) throws MojoExecutionException {
        try {
            return ChecksumGenerator.sha256Hex(library);
        } catch (IOException ex) {
            throw new MojoExecutionException("The library could not be read: " + library, ex);
        }
    }

    private String packageJarDependency(Artifact artifact, File targetFolder) {
        File file = artifact.getFile();
        String artifactId = artifact.getArtifactId();
        String ver = artifact.getVersion();
        MetadataDependency metadata = new MetadataDependency(artifactId, ver);
        NMFPackageBuilder builder = new NMFPackageBuilder(metadata);
        builder.addFileOrDirectory(file);
        builder.setTimestamp(NMFPackageBuilder.parseOutputTimestamp(outputTimestamp));
        builder.createPackage(targetFolder);
        return file.getName();
    }
}
