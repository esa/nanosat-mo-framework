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
import esa.mo.nmf.environment.Deployment;
import esa.mo.nmf.nmfpackage.metadata.Metadata;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.project.MavenProject;

/**
 * The packages in the filesystem that the {@code generate-filesystem} goal of
 * the {@code nmf-linux-maven-plugin} generated for a project.
 */
final class FilesystemPackages {

    private FilesystemPackages() {
    }

    /**
     * Finds the package that a part of the software baseline was installed from.
     *
     * @param project The project.
     * @param type The type of the package.
     * @param version The version of the package.
     * @return The package, or null if the project has no filesystem with it.
     */
    static File find(MavenProject project, String type, String version) {
        File packagesDir = new File(project.getBuild().getDirectory(), "space-filesystem"
                + File.separator + Deployment.DIR_NMF
                + File.separator + Deployment.DIR_PACKAGES);
        File[] files = packagesDir.listFiles((dir, name) -> name.endsWith("." + Const.NMF_PACKAGE_SUFFIX));
        if (files == null) {
            return null;
        }
        for (File file : files) {
            try (NMFPackage nmfPackage = new NMFPackage(file.getPath())) {
                Metadata metadata = nmfPackage.getMetadata();
                if (type.equals(metadata.getPackageType()) && version.equals(metadata.getPackageVersion())) {
                    return file;
                }
            } catch (IOException ex) {
                // Not a package, so it is not the one either
            }
        }
        return null;
    }

    /**
     * Copies a package of the filesystem to the build directory, to be published
     * from there.
     *
     * @param project The project.
     * @param inFilesystem The package in the filesystem.
     * @return The copy.
     * @throws MojoExecutionException If the package cannot be copied.
     */
    static File copyToBuildDirectory(MavenProject project, File inFilesystem) throws MojoExecutionException {
        File copy = new File(project.getBuild().getDirectory(), inFilesystem.getName());
        try {
            Files.copy(inFilesystem.toPath(), copy.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ex) {
            throw new MojoExecutionException("The package could not be copied: " + inFilesystem, ex);
        }
        return copy;
    }
}
