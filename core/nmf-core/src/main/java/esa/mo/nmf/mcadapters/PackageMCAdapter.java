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

import esa.mo.mc.impl.interfaces.ActionNotFoundException;
import esa.mo.nmf.MCRegistration;
import esa.mo.nmf.MonitorAndControlNMFAdapter;
import esa.mo.nmf.NMFException;
import esa.mo.nmf.NMFProvider;
import esa.mo.nmf.environment.Deployment;
import esa.mo.nmf.nmfpackage.NMFPackageDelta;
import esa.mo.nmf.nmfpackage.delta.PackageGenerationOptions;
import java.io.File;
import java.io.IOException;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.ccsds.moims.mo.mal.provider.MALInteraction;
import org.ccsds.moims.mo.mal.structures.*;
import org.ccsds.moims.mo.mc.ExecutionFailedException;
import org.ccsds.moims.mo.mc.structures.*;

/**
 * A default Supervisor MC adapter for the NMF Packages (beta). Its action
 * {@code package.generate-from-delta} generates a new package from a delta and
 * the old package that is already on board. The generated package is then in the
 * packages folder, and is installed with the Package Management service as any
 * other package.
 *
 * <p>
 * The action has three reported stages: the delta is checked, the old package is
 * found, and the new package is generated. A failure leaves the packages folder
 * as it was.
 *
 * <p>
 * How the package is generated can be chosen with Java system properties, to
 * compare the options on the computer of a spacecraft. The generated package is
 * the same with all of them. They are experimental, and a later version may
 * remove them.
 *
 * @author Cesar Coelho
 */
public class PackageMCAdapter extends MonitorAndControlNMFAdapter {

    /**
     * The property for what compresses the rebuilt content: {@code nmf} (the
     * default) or {@code java}.
     */
    public static final String PROPERTY_COMPRESSION = "esa.mo.nmf.packagemanager.delta.compression";

    /**
     * The property for how the old content is kept while a package is generated:
     * {@code file} (the default), {@code mapped-file} or {@code memory}.
     */
    public static final String PROPERTY_OLD_CONTENT = "esa.mo.nmf.packagemanager.delta.oldContent";

    /**
     * The property for what is used as the old package: the {@code package}
     * itself, the {@code installed-files}, or {@code auto} (the default), which
     * takes the installed files only when the package is not on board.
     */
    public static final String PROPERTY_OLD_PACKAGE = "esa.mo.nmf.packagemanager.delta.oldPackage";

    private static final Logger LOGGER = Logger.getLogger(PackageMCAdapter.class.getName());

    private static final String ACTION_GENERATE = "package.generate-from-delta";
    private static final String ARGUMENT_DELTA = "delta";
    private static final int STAGES = 3;

    private final NMFProvider provider;
    private final AtomicBoolean isGenerating = new AtomicBoolean(false);

    /** What is used as the old package. */
    private enum OldPackageSource {
        AUTO, PACKAGE, INSTALLED_FILES
    }

    /**
     * Constructor.
     *
     * @param provider The provider used to report action execution progress.
     * May be {@code null}, in which case progress is not reported.
     */
    public PackageMCAdapter(NMFProvider provider) {
        this.provider = provider;
    }

    @Override
    public void initialRegistrations(MCRegistration registration) {
        registration.setMode(MCRegistration.RegistrationMode.DONT_UPDATE_IF_EXISTS);

        ArgumentDefinitionList args = new ArgumentDefinitionList();
        args.add(new ArgumentDefinition(new Identifier(ARGUMENT_DELTA), null, AttributeType.STRING, ""));

        ActionDefinitionList actionDefs = new ActionDefinitionList();
        actionDefs.add(new ActionDefinition(new Identifier(ACTION_GENERATE),
                "Generates a new NMF Package from a delta and the old package that is on board (beta). "
                + "The argument is the file name of the delta in the packages folder. The new package "
                + "is written to the same folder, and is not installed.",
                new UShort(STAGES), args));
        registration.registerActions(actionDefs);
    }

    @Override
    public void actionArrived(Identifier name, AttributeValueList attributeValues,
            Long executionId, MALInteraction interaction)
            throws ExecutionFailedException, ActionNotFoundException {
        if (name == null || !ACTION_GENERATE.equals(name.getValue())) {
            throw new ActionNotFoundException(name == null ? null : name.getValue());
        }
        if (!isGenerating.compareAndSet(false, true)) {
            throw fail(executionId, 1, "Another package is being generated. Only one is generated at a time.");
        }
        try {
            generate(readFileName(attributeValues), executionId);
        } finally {
            isGenerating.set(false);
        }
    }

    private void generate(String fileName, Long executionId) throws ExecutionFailedException {
        // Stage 1: the delta is one, is complete, and can be read by this version,
        // and there is room for the new package
        if (fileName == null || fileName.isBlank() || !fileName.equals(new File(fileName).getName())
                || fileName.equals("..") || fileName.equals(".")) {
            throw fail(executionId, 1, "The argument must be the file name of a delta in the packages folder.");
        }
        File folder = new File(Deployment.getNMFRootDir(), Deployment.DIR_PACKAGES);
        File file = new File(folder, fileName);
        if (!file.isFile()) {
            throw fail(executionId, 1, "The delta is not in the packages folder: " + fileName);
        }
        int stage = 1;
        try (NMFPackageDelta delta = new NMFPackageDelta(file)) {
            delta.checkEncoding();
            delta.checkFolder(folder);
            report(true, stage, executionId);

            stage = 2;
            OldPackageSource source = readOption(PROPERTY_OLD_PACKAGE, OldPackageSource.AUTO);
            File oldPackage = (source == OldPackageSource.INSTALLED_FILES) ? null : delta.findOldPackage(folder);
            if (oldPackage == null && source == OldPackageSource.PACKAGE) {
                throw new IOException("The packages folder does not have the version "
                        + delta.getMetadata().getOldVersion() + " of the package that the delta was made from");
            }
            report(true, stage, executionId);

            stage = 3;
            PackageGenerationOptions options = new PackageGenerationOptions(
                    readOption(PROPERTY_COMPRESSION, PackageGenerationOptions.DEFAULT.compression()),
                    readOption(PROPERTY_OLD_CONTENT, PackageGenerationOptions.DEFAULT.oldContent()));
            LOGGER.log(Level.INFO, "Generating the version {0} of the package {1} from {2} with {3}",
                    new Object[]{delta.getMetadata().getNewVersion(), delta.getMetadata().getPackageName(),
                        (oldPackage == null) ? "the installed files" : oldPackage.getName(), options});
            long start = System.currentTimeMillis();
            File generated = (oldPackage == null)
                    ? delta.generateFromInstalledFiles(Deployment.getNMFRootDir(), folder, options)
                    : delta.generateFromPackage(oldPackage, folder, options);
            LOGGER.log(Level.INFO, "The package {0} was generated in {1} ms",
                    new Object[]{generated.getName(), String.valueOf(System.currentTimeMillis() - start)});
            report(true, stage, executionId);
        } catch (IOException ex) {
            LOGGER.log(Level.WARNING, "The package could not be generated from the delta " + fileName, ex);
            throw fail(executionId, stage, "The package could not be generated: " + ex.getMessage());
        } catch (OutOfMemoryError ex) {
            // What was allocated for the generation is free again, so the Supervisor can go on
            LOGGER.log(Level.WARNING, "There was not enough memory for the delta " + fileName, ex);
            throw fail(executionId, stage, "There is not enough memory to generate the package. "
                    + "A delta of the effort normal needs the least.");
        }
    }

    private static String readFileName(AttributeValueList values) {
        if (values == null || values.isEmpty() || values.get(0) == null) {
            return null;
        }
        Object value = Attribute.attribute2JavaType(values.get(0).getValue());
        return (value == null) ? null : value.toString();
    }

    /** Reads an option from a system property, where the values are in lower case, with hyphens. */
    private static <E extends Enum<E>> E readOption(String property, E defaultValue) {
        String value = System.getProperty(property);
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        try {
            return Enum.valueOf(defaultValue.getDeclaringClass(),
                    value.trim().toUpperCase(Locale.ROOT).replace('-', '_'));
        } catch (IllegalArgumentException ex) {
            LOGGER.log(Level.WARNING, "The property {0} has a value that is not known: {1}. The default is used.",
                    new Object[]{property, value});
            return defaultValue;
        }
    }

    private void report(boolean success, int stage, Long executionId) {
        if (provider == null || executionId == null) {
            return;
        }
        try {
            provider.reportExecutionProgress(success, 0, stage, STAGES, executionId);
        } catch (NMFException ex) {
            LOGGER.log(Level.WARNING, "The action execution progress could not be reported.", ex);
        }
    }

    private ExecutionFailedException fail(Long executionId, int stage, String message) {
        report(false, stage, executionId);
        return new ExecutionFailedException(message);
    }
}
