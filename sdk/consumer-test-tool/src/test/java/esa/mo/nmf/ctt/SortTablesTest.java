/* ----------------------------------------------------------------------------
 * Copyright (C) 2027      European Space Agency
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
package esa.mo.nmf.ctt;

import esa.mo.com.impl.provider.ArchivePersistenceObject;
import esa.mo.com.impl.util.ArchiveCOMObjectsOutput;
import esa.mo.nmf.NMFConsumer;
import esa.mo.nmf.ctt.services.com.ArchiveTablePanel;
import esa.mo.nmf.ctt.services.mc.ActionTablePanel;
import esa.mo.nmf.ctt.services.mc.AggregationTablePanel;
import esa.mo.nmf.ctt.services.mc.AlertTablePanel;
import esa.mo.nmf.ctt.services.mc.ParameterTablePanel;
import esa.mo.nmf.ctt.services.sm.AppsLauncherTablePanel;
import esa.mo.nmf.ctt.services.sm.CommandExecutorTablePanel;
import esa.mo.nmf.ctt.services.sm.PackageManagementTablePanel;
import esa.mo.nmf.ctt.utils.SharedTablePanel;
import java.awt.Component;
import java.awt.Container;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import org.ccsds.moims.mo.com.structures.ArchiveDetails;
import org.ccsds.moims.mo.com.structures.ArchiveDetailsList;
import org.ccsds.moims.mo.com.structures.ObjectType;
import org.ccsds.moims.mo.mal.structures.AttributeType;
import org.ccsds.moims.mo.mal.structures.Duration;
import org.ccsds.moims.mo.mal.structures.Element;
import org.ccsds.moims.mo.mal.structures.Identifier;
import org.ccsds.moims.mo.mal.structures.IdentifierList;
import org.ccsds.moims.mo.mal.structures.Time;
import org.ccsds.moims.mo.mal.structures.UShort;
import org.ccsds.moims.mo.mc.parameter.ParameterServiceInfo;
import org.ccsds.moims.mo.mc.structures.ActionDefinition;
import org.ccsds.moims.mo.mc.structures.AggregationCategory;
import org.ccsds.moims.mo.mc.structures.AggregationDefinition;
import org.ccsds.moims.mo.mc.structures.AggregationParameterSetList;
import org.ccsds.moims.mo.mc.structures.AlertDefinition;
import org.ccsds.moims.mo.mc.structures.ParameterDefinition;
import org.ccsds.moims.mo.mc.structures.Severity;
import org.ccsds.moims.mo.sm.structures.AppDetails;
import org.ccsds.moims.mo.sm.structures.Command;
import org.ccsds.moims.mo.sm.structures.PackageContent;
import org.ccsds.moims.mo.sm.structures.PackageType;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;

/**
 * Sorts each table of the CTT by each of its columns, as a click on the header does. The values
 * of a column must be of the class that the table gives for it, or sorting throws an exception.
 */
public class SortTablesTest {

    private static final ObjectType OBJECT_TYPE = ParameterServiceInfo.PARAMETERDEFINITION_OBJECT_TYPE;

    private static final int TYPE_COLUMN = 4;

    /**
     * The tables are never shown, so the tests do not need a display.
     */
    @BeforeClass
    public static void setUp() {
        System.setProperty("java.awt.headless", "true");
        NMFConsumer.initHelpers(); // The Archive table shows the names of the services
    }

    /**
     * The packages are sorted by the name of their type. Packages without a known type are first.
     */
    @Test
    public void testPackagesByType() throws Exception {
        onSwingThread(() -> {
            PackageManagementTablePanel panel = packages();
            panel.getTable().getRowSorter().toggleSortOrder(TYPE_COLUMN);
            Assert.assertEquals(Arrays.asList("", "", "APP", "NMF"), shownIn(panel.getTable(), TYPE_COLUMN));

            // The list is received again while it is sorted
            panel.removeAllEntries();
            addPackages(panel);
            Assert.assertEquals(Arrays.asList("", "", "APP", "NMF"), shownIn(panel.getTable(), TYPE_COLUMN));
        });
    }

    @Test
    public void testPackages() throws Exception {
        onSwingThread(() -> sortByEachColumn(packages()));
    }

    @Test
    public void testApps() throws Exception {
        onSwingThread(() -> sortByEachColumn(fill(new AppsLauncherTablePanel(null),
                new AppDetails(new Identifier("b"), "text", "1.0", new Identifier("x"), true, false),
                new AppDetails(new Identifier("a"), "text", "1.1", new Identifier("y"), false, true))));
    }

    @Test
    public void testCommands() throws Exception {
        onSwingThread(() -> sortByEachColumn(fill(new CommandExecutorTablePanel(null),
                new Command("ls", 10L, 0),
                new Command("df"))));
    }

    @Test
    public void testParameters() throws Exception {
        onSwingThread(() -> sortByEachColumn(fill(new ParameterTablePanel(null),
                new ParameterDefinition(new Identifier("b"), "text", AttributeType.DOUBLE, "degrees",
                        true, new Duration(1), null, false),
                new ParameterDefinition(new Identifier("a"), "text", AttributeType.BOOLEAN,
                        false, new Duration(0.5), true))));
    }

    @Test
    public void testActions() throws Exception {
        onSwingThread(() -> sortByEachColumn(fill(new ActionTablePanel(null),
                new ActionDefinition(new Identifier("b"), "text", new UShort(0)),
                new ActionDefinition(new Identifier("a"), "text", new UShort(3)))));
    }

    @Test
    public void testAlerts() throws Exception {
        onSwingThread(() -> sortByEachColumn(fill(new AlertTablePanel(null),
                new AlertDefinition(new Identifier("b"), "text", Severity.WARNING, true, null),
                new AlertDefinition(new Identifier("a"), "text", Severity.ALARM, false, null))));
    }

    @Test
    public void testAggregations() throws Exception {
        onSwingThread(() -> sortByEachColumn(fill(new AggregationTablePanel(null),
                new AggregationDefinition(new Identifier("b"), "text", AggregationCategory.GENERAL, new Duration(1),
                        false, true, new Duration(10), true, new AggregationParameterSetList()),
                new AggregationDefinition(new Identifier("a"), "text", AggregationCategory.DIAGNOSTIC, new Duration(2),
                        false, false, new Duration(20), false, new AggregationParameterSetList()))));
    }

    @Test
    public void testArchive() throws Exception {
        ArchiveDetailsList details = new ArchiveDetailsList();
        details.add(new ArchiveDetails(2L, 1L, Time.now(), null));
        details.add(new ArchiveDetails(1L));
        IdentifierList domain = new IdentifierList();
        domain.add(new Identifier("esa"));

        onSwingThread(() -> sortByEachColumn(new ArchiveTablePanel(
                new ArchiveCOMObjectsOutput(domain, OBJECT_TYPE, details, null), null)));
    }

    private static PackageManagementTablePanel packages() {
        PackageManagementTablePanel panel = new PackageManagementTablePanel();
        addPackages(panel);
        return panel;
    }

    private static void addPackages(final PackageManagementTablePanel panel) {
        panel.addEntry(new Identifier("nmf-6.1.nmfpack"), true,
                new PackageContent(new Identifier("nmf"), "6.1", PackageType.NMF, null));
        panel.addEntry(new Identifier("unreadable.nmfpack"), false, null);
        panel.addEntry(new Identifier("hello-world-6.1.nmfpack"), true,
                new PackageContent(new Identifier("hello-world"), "6.1", PackageType.APP, null));
        panel.addEntry(new Identifier("without-type.nmfpack"), false,
                new PackageContent(new Identifier("without-type"), "1.0", null, null));
    }

    private static SharedTablePanel fill(final SharedTablePanel panel, final Element... objects) {
        for (int i = 0; i < objects.length; i++) {
            long id = objects.length - i;
            panel.addEntry(new ArchivePersistenceObject(OBJECT_TYPE, new IdentifierList(), id,
                    new ArchiveDetails(id), objects[i]));
        }
        return panel;
    }

    private static void sortByEachColumn(final Container panel) {
        JTable table = findTable(panel);
        Assert.assertTrue("The table needs rows to compare", table.getRowCount() > 1);

        for (int column = 0; column < table.getColumnCount(); column++) {
            try {
                table.getRowSorter().toggleSortOrder(column); // Ascending
                table.getRowSorter().toggleSortOrder(column); // Descending
            } catch (ClassCastException ex) {
                throw new AssertionError("The table cannot be sorted by " + table.getColumnName(column), ex);
            }
        }
    }

    private static List<String> shownIn(final JTable table, final int column) {
        List<String> values = new ArrayList<>();
        for (int row = 0; row < table.getRowCount(); row++) {
            values.add(String.valueOf(table.getValueAt(row, column)));
        }
        return values;
    }

    private static JTable findTable(final Container container) {
        for (Component component : container.getComponents()) {
            if (component instanceof JTable) {
                return (JTable) component;
            }
            JTable table = (component instanceof Container) ? findTable((Container) component) : null;
            if (table != null) {
                return table;
            }
        }
        return null;
    }

    private static void onSwingThread(final Runnable test) throws Exception {
        try {
            SwingUtilities.invokeAndWait(test);
        } catch (InvocationTargetException ex) {
            if (ex.getCause() instanceof AssertionError) {
                throw (AssertionError) ex.getCause();
            }
            throw ex;
        }
    }
}
