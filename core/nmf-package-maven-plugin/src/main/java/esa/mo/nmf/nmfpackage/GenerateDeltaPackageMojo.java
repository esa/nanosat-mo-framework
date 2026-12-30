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
package esa.mo.nmf.nmfpackage;

import esa.mo.helpertools.misc.Const;
import esa.mo.nmf.nmfpackage.delta.DeltaOptions;
import esa.mo.nmf.nmfpackage.delta.Effort;
import esa.mo.nmf.nmfpackage.delta.GenerationMethod;
import java.io.File;
import java.io.IOException;
import javax.inject.Inject;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.eclipse.aether.RepositorySystem;
import org.eclipse.aether.artifact.DefaultArtifact;
import org.eclipse.aether.resolution.ArtifactRequest;
import org.eclipse.aether.resolution.ArtifactResolutionException;

/**
 * Generates a delta package from two versions of an NMF Package (beta).
 *
 * <p>
 * The delta is what has to be uploaded to a spacecraft that has the old package,
 * to generate the new package on board with the action
 * {@code package.generate-from-delta} of the Supervisor. The goal verifies the
 * delta: it generates the new package from it, and compares every byte.
 *
 * <p>
 * Each package is given as a file, or as the Maven coordinates of an artifact,
 * such as {@code int.esa.nmf.core:nmf-core-package:nmfpack:6.0}. The goal can
 * also be used from the command line, without a project.
 *
 * <p>
 * The options {@code method}, {@code corrections} and {@code shortestCopy} are
 * experimental: they exist to compare the mechanisms during the beta, and a later
 * version may remove them.
 *
 * @author Cesar Coelho
 */
@Mojo(name = "generate-delta-package", defaultPhase = LifecyclePhase.PACKAGE, requiresProject = false)
public class GenerateDeltaPackageMojo extends AbstractMojo {

    /**
     * The package that is on board: a file, or Maven coordinates.
     */
    @Parameter(property = "generate-delta-package.oldPackage", required = true)
    private String oldPackage;

    /**
     * The package to be generated on board: a file, or Maven coordinates.
     */
    @Parameter(property = "generate-delta-package.newPackage", required = true)
    private String newPackage;

    /**
     * The folder where the delta is written.
     */
    @Parameter(property = "generate-delta-package.outputDirectory", defaultValue = "${project.build.directory}")
    private File outputDirectory;

    /**
     * How much effort goes into making the delta small: {@code normal} or
     * {@code high}. With {@code high}, the delta is smaller, but generating the
     * package from it takes more time and memory on board.
     */
    @Parameter(property = "generate-delta-package.effort", defaultValue = "normal")
    private String effort;

    /**
     * How a file that changed in part is generated on board: {@code COPY} copies
     * its bytes as they are stored in the package (method A), {@code REBUILD}
     * rebuilds its content and compresses it again (method B), and
     * {@code SMALLEST} takes the smaller of the two for each file.
     */
    @Parameter(property = "generate-delta-package.method", defaultValue = "SMALLEST")
    private GenerationMethod method;

    /**
     * Whether a copy can have bytes that differ from the old ones, which are then
     * corrected.
     */
    @Parameter(property = "generate-delta-package.corrections", defaultValue = "true")
    private boolean corrections;

    /**
     * The length of the shortest copy to look for, in bytes.
     */
    @Parameter(property = "generate-delta-package.shortestCopy", defaultValue = "8")
    private int shortestCopy;

    /**
     * The time that a reproducible build stamps its output with, from the
     * Maven property {@code project.build.outputTimestamp}. When it is set, the
     * package is stamped with it, so that every build gives the same file.
     */
    @Parameter(defaultValue = "${project.build.outputTimestamp}")
    private String outputTimestamp;

    @Parameter(defaultValue = "${session}", readonly = true, required = true)
    private MavenSession session;

    private final RepositorySystem repositorySystem;

    /**
     * Constructor, with which Maven injects the components that the mojo uses.
     *
     * @param repositorySystem finds the packages that are given as Maven
     * coordinates
     */
    @Inject
    public GenerateDeltaPackageMojo(RepositorySystem repositorySystem) {
        this.repositorySystem = repositorySystem;
    }

    @Override
    public void execute() throws MojoExecutionException {
        DeltaOptions options;
        try {
            options = new DeltaOptions(Effort.parse(effort).encoding(), method, corrections, shortestCopy);
        } catch (IllegalArgumentException ex) {
            throw new MojoExecutionException(ex.getMessage(), ex);
        }
        File oldFile = locate(oldPackage);
        File newFile = locate(newPackage);
        getLog().info("Generating a delta package...");
        getLog().info(">> old package = " + oldFile + " (" + oldFile.length() + " bytes)");
        getLog().info(">> new package = " + newFile + " (" + newFile.length() + " bytes)");

        try {
            getLog().info(">> options = " + options);
            File delta = NMFPackageDelta.create(oldFile, newFile, outputDirectory, options,
                    NMFPackageBuilder.parseOutputTimestamp(outputTimestamp));
            getLog().info("Generated and verified: " + delta + " (" + delta.length() + " bytes)");
        } catch (IllegalArgumentException ex) {
            throw new MojoExecutionException(ex.getMessage(), ex);
        } catch (IOException ex) {
            throw new MojoExecutionException("The delta package could not be generated: " + ex.getMessage(), ex);
        }
    }

    /** Finds a package that is given as a file or as Maven coordinates. */
    private File locate(String fileOrCoordinates) throws MojoExecutionException {
        File file = new File(fileOrCoordinates);
        if (file.isFile()) {
            return file;
        }
        if (fileOrCoordinates.endsWith("." + Const.NMF_PACKAGE_SUFFIX) || !fileOrCoordinates.contains(":")) {
            throw new MojoExecutionException("The package does not exist: " + file.getAbsolutePath());
        }
        try {
            ArtifactRequest request = new ArtifactRequest(new DefaultArtifact(fileOrCoordinates),
                    session.getCurrentProject().getRemoteProjectRepositories(), null);
            return repositorySystem.resolveArtifact(session.getRepositorySession(), request)
                    .getArtifact().getFile();
        } catch (IllegalArgumentException ex) {
            throw new MojoExecutionException("Neither a file nor Maven coordinates: " + fileOrCoordinates, ex);
        } catch (ArtifactResolutionException ex) {
            throw new MojoExecutionException("The package could not be found: " + fileOrCoordinates, ex);
        }
    }
}
