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
package esa.mo.nmf.mcadapters;

import esa.mo.nmf.environment.Deployment;
import esa.mo.nmf.nmfpackage.NMFPackageBuilder;
import esa.mo.nmf.nmfpackage.NMFPackageDelta;
import esa.mo.nmf.nmfpackage.delta.DeltaOptions;
import esa.mo.nmf.nmfpackage.delta.Effort;
import esa.mo.nmf.nmfpackage.delta.GenerationMethod;
import esa.mo.nmf.nmfpackage.metadata.MetadataNMF;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Random;
import org.ccsds.moims.mo.mal.structures.Attribute;
import org.ccsds.moims.mo.mal.structures.Identifier;
import org.ccsds.moims.mo.mc.ExecutionFailedException;
import org.ccsds.moims.mo.mc.structures.AttributeValue;
import org.ccsds.moims.mo.mc.structures.AttributeValueList;
import org.junit.Assert;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * Runs the action {@code package.generate-from-delta} in a Java process with
 * less memory than a delta of the effort high needs. The action has to fail with
 * a reason, as ground would wait for its end otherwise.
 */
public class TooLittleMemoryTest {

    private static final String HEAP_LIMIT = "-Xmx14m";

    @Rule
    public final TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void theActionFailsWithAReason() throws Exception {
        File root = tmp.newFolder("nanosat-mo-framework");
        File packages = new File(root, Deployment.DIR_PACKAGES);
        Files.createDirectories(packages.toPath());
        File oldPackage = createPackage("1.0", packages);
        File newPackage = createPackage("2.0", tmp.newFolder("ground"));
        File delta = NMFPackageDelta.create(oldPackage, newPackage, packages,
                new DeltaOptions(Effort.HIGH.encoding(), GenerationMethod.SMALLEST, true, 8), null);
        String[] before = sortedNames(packages);

        String java = new File(System.getProperty("java.home"), "bin/java").getPath();
        Process process = new ProcessBuilder(java, "-XX:+UseSerialGC", HEAP_LIMIT,
                "-cp", System.getProperty("java.class.path"), TooLittleMemoryTest.class.getName(), delta.getName())
                .directory(root).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        process.waitFor();

        Assert.assertTrue(output, output.contains("The action failed: There is not enough memory"));
        Assert.assertArrayEquals("The packages folder must stay as it is", before, sortedNames(packages));
    }

    /**
     * Runs the action, in the process with little memory.
     *
     * @param args the file name of the delta
     * @throws Exception if the action fails in another way than it should
     */
    public static void main(String[] args) throws Exception {
        AttributeValueList arguments = new AttributeValueList();
        arguments.add(new AttributeValue((Attribute) Attribute.javaType2Attribute(args[0])));
        try {
            new PackageMCAdapter(null).actionArrived(new Identifier("package.generate-from-delta"), arguments,
                    null, null);
            System.out.println("The action succeeded");
        } catch (ExecutionFailedException ex) {
            System.out.println("The action failed: " + ex.getExtraInformation());
        }
    }

    private File createPackage(String version, File folder) throws IOException {
        byte[] content = new byte[100_000];
        new Random(1).nextBytes(content);
        if (version.equals("2.0")) {
            for (int n = 0; n < content.length; n += 500) {
                content[n]++;
            }
        }
        File file = new File(tmp.newFolder(), "content.bin");
        Files.write(file.toPath(), content);
        NMFPackageBuilder builder = new NMFPackageBuilder(new MetadataNMF("nmf", version));
        builder.addFileOrDirectory(file);
        return builder.createPackage(folder);
    }

    private static String[] sortedNames(File folder) {
        String[] names = folder.list();
        Arrays.sort(names);
        return names;
    }
}
