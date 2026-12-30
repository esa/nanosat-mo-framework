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
import esa.mo.nmf.environment.DeploymentTooling;
import esa.mo.nmf.nmfpackage.NMFPackageBuilder;
import esa.mo.nmf.nmfpackage.NMFPackageDelta;
import esa.mo.nmf.nmfpackage.delta.DeltaOptions;
import esa.mo.nmf.nmfpackage.delta.Effort;
import esa.mo.nmf.nmfpackage.delta.Encoding;
import esa.mo.nmf.nmfpackage.delta.GenerationMethod;
import esa.mo.nmf.nmfpackage.metadata.MetadataNMF;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Random;
import org.ccsds.moims.mo.mal.structures.Attribute;
import org.ccsds.moims.mo.mal.structures.Identifier;
import org.ccsds.moims.mo.mc.ExecutionFailedException;
import org.ccsds.moims.mo.mc.structures.AttributeValue;
import org.ccsds.moims.mo.mc.structures.AttributeValueList;
import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * Tests which deltas the action {@code package.generate-from-delta} accepts.
 */
public class PackageMCAdapterTest {

    @Rule
    public final TemporaryFolder tmp = new TemporaryFolder();

    /** The packages folder of a spacecraft that has the old package. */
    private File packages;
    private File oldPackage;
    private File newPackage;

    @Before
    public void createPackages() throws Exception {
        File root = tmp.newFolder(Deployment.DIR_NMF);
        DeploymentTooling.initialize(root);
        packages = new File(root, Deployment.DIR_PACKAGES);
        Files.createDirectories(packages.toPath());
        oldPackage = createPackage("1.0", packages);
        newPackage = createPackage("2.0", tmp.newFolder("ground"));
    }

    @After
    public void resetTheNMFRoot() {
        DeploymentTooling.reset();
    }

    @Test
    public void aDeltaOfEachEffortIsAccepted() throws Exception {
        for (Effort effort : Effort.values()) {
            File delta = createDelta(new DeltaOptions(effort.encoding(), GenerationMethod.SMALLEST, true, 8));
            generate(delta);

            File generated = new File(packages, newPackage.getName());
            Assert.assertEquals(effort.toString(), -1, Files.mismatch(newPackage.toPath(), generated.toPath()));
            Files.delete(generated.toPath());
        }
    }

    /** The code of this encoding is only there to compare others with it. It is not supported in flight. */
    @Test
    public void aDeltaWithTheEncodingVCDIFFIsRefused() throws Exception {
        File delta = createDelta(new DeltaOptions(Encoding.VCDIFF, GenerationMethod.SMALLEST, false, 8));
        String[] before = sortedNames();

        ExecutionFailedException ex = Assert.assertThrows(ExecutionFailedException.class, () -> generate(delta));

        Assert.assertEquals("The package could not be generated: The encoding VCDIFF of the delta is not "
                + "supported on board. The delta must be generated with one of the efforts: normal, high",
                ex.getExtraInformation());
        Assert.assertArrayEquals("The packages folder must stay as it is", before, sortedNames());
    }

    private File createDelta(DeltaOptions options) throws IOException {
        return NMFPackageDelta.create(oldPackage, newPackage, packages, options, null);
    }

    private static void generate(File delta) throws Exception {
        AttributeValueList arguments = new AttributeValueList();
        arguments.add(new AttributeValue((Attribute) Attribute.javaType2Attribute(delta.getName())));
        new PackageMCAdapter(null).actionArrived(new Identifier("package.generate-from-delta"), arguments, 1L, null);
    }

    private File createPackage(String version, File folder) throws IOException {
        byte[] content = new byte[20_000];
        new Random(1).nextBytes(content);
        content[10_000] = (byte) version.charAt(0);
        File file = new File(tmp.newFolder(), "content.bin");
        Files.write(file.toPath(), content);
        NMFPackageBuilder builder = new NMFPackageBuilder(new MetadataNMF("nmf", version));
        builder.addFileOrDirectory(file);
        return builder.createPackage(folder);
    }

    private String[] sortedNames() {
        String[] names = packages.list();
        Arrays.sort(names);
        return names;
    }
}
