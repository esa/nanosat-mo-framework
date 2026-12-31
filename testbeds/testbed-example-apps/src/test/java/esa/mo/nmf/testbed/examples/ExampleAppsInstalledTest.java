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
package esa.mo.nmf.testbed.examples;

import esa.mo.nmf.environment.Deployment;
import esa.mo.nmf.nmfpackage.NMFPackage;
import esa.mo.nmf.nmfpackage.metadata.MetadataApp;
import esa.mo.nmf.nmfpackage.utils.ChecksumGenerator;
import esa.mo.nmf.testbed.e2e.SupervisorHarness;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Assert;
import org.junit.Test;

/**
 * Every example App of the SDK that is packaged must be a dependency of this
 * testbed, so that a new one cannot be left untested.
 */
public class ExampleAppsInstalledTest {

    private static final Pattern ARTIFACT_ID = Pattern.compile("<artifactId>([^<]+)</artifactId>");

    @Test
    public void everyExampleAppIsTested() throws IOException {
        File[] dirs = new File(System.getProperty("nmf.examples.dir")).listFiles(
                dir -> new File(dir, "pom.xml").isFile());
        Assert.assertNotNull("The example Apps must be found", dirs);

        Set<String> packaged = new TreeSet<>();
        for (File dir : dirs) {
            String pom = Files.readString(new File(dir, "pom.xml").toPath());
            if (pom.contains("<artifactId>nmf-package-maven-plugin</artifactId>")) {
                // The first artifactId after the parent is the one of the App
                Matcher matcher = ARTIFACT_ID.matcher(pom);
                Assert.assertTrue(matcher.find(pom.indexOf("</parent>")));
                packaged.add(matcher.group(1));
            }
        }
        Assert.assertFalse("The example Apps must be found", packaged.isEmpty());
        Assert.assertEquals("Every packaged example App must be in the pom.xml of this testbed",
                packaged, new TreeSet<>(ExampleAppsTest.installedApps()));
    }

    @Test
    public void theLibrariesOfAnAppAreTheOnesThatItsPackageLists() throws IOException {
        File filesystem = new File(System.getProperty(SupervisorHarness.PROP_FILESYSTEM));
        File[] packages = new File(filesystem, Deployment.DIR_PACKAGES).listFiles();
        Assert.assertNotNull("The packages of the Apps must be found", packages);

        int libraries = 0;
        for (File file : packages) {
            try (NMFPackage pack = new NMFPackage(file.getPath())) {
                MetadataApp app = pack.getMetadata().castToApp();
                if (app == null) {
                    continue;
                }
                List<String> checksums = app.getAppDependenciesSHA256();
                Assert.assertEquals("The package of " + app.getPackageName() + " must list the SHA-256 of each library",
                        app.getAppDependencies().size(), checksums.size());
                for (String library : app.getAppDependencies()) {
                    File installed = new File(new File(filesystem, Deployment.DIR_JARS_SHARED), library);
                    Assert.assertEquals("The library of " + app.getPackageName() + " that is installed: " + library,
                            checksums.get(app.getAppDependencies().indexOf(library)), ChecksumGenerator.sha256Hex(installed));
                    libraries++;
                }
            }
        }
        Assert.assertTrue("At least one example App must have libraries", libraries > 0);
    }
}
