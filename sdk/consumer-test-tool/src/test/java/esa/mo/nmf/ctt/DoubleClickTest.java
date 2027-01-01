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

import esa.mo.nmf.ctt.services.sm.AppsLauncherTablePanel;
import esa.mo.nmf.ctt.services.sm.PackageManagementTablePanel;
import esa.mo.nmf.ctt.utils.SharedTablePanel;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import javax.swing.JTable;
import org.ccsds.moims.mo.mal.structures.Identifier;
import org.ccsds.moims.mo.sm.structures.AppDetails;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;

/**
 * Double-clicks on the rows of the tables of the CTT.
 */
public class DoubleClickTest {

    private static final int NAME_COLUMN = 1;

    /**
     * The tables are never shown, so the tests do not need a display.
     */
    @BeforeClass
    public static void setUp() {
        System.setProperty("java.awt.headless", "true");
    }

    /**
     * The double click shows the COM object of the row, also if the table is sorted.
     */
    @Test
    public void testShowsTheObjectOfTheRow() throws Exception {
        SortTablesTest.onSwingThread(() -> {
            List<String> shown = new ArrayList<>();
            JTable table = apps(shown).getTable();
            doubleClick(table, 0);
            Assert.assertEquals(Collections.singletonList("b"), shown);

            table.getRowSorter().toggleSortOrder(NAME_COLUMN);
            doubleClick(table, 0);
            Assert.assertEquals(Arrays.asList("b", "a"), shown);
        });
    }

    /**
     * With the Ctrl key, the second click removes the selection of the first one.
     */
    @Test
    public void testNoRowSelected() throws Exception {
        SortTablesTest.onSwingThread(() -> {
            List<String> shown = new ArrayList<>();
            JTable table = apps(shown).getTable();
            table.clearSelection();
            click(table, 2);
            Assert.assertEquals(Collections.emptyList(), shown);
        });
    }

    /**
     * The double click on a package shows its content, also after the list was received again.
     */
    @Test
    public void testShowsTheContentOfThePackage() throws Exception {
        SortTablesTest.onSwingThread(() -> {
            List<String> shown = new ArrayList<>();
            PackageManagementTablePanel panel = new PackageManagementTablePanel() {
                @Override
                protected void showSelectedRow() {
                    shown.add(getSelectedContent().getName().getValue());
                }
            };
            SortTablesTest.addPackages(panel);
            panel.removeAllEntries();
            SortTablesTest.addPackages(panel);
            doubleClick(panel.getTable(), 2);
            Assert.assertEquals(Collections.singletonList("hello-world"), shown);

            panel.getTable().getRowSorter().toggleSortOrder(0); // By the name of the file
            doubleClick(panel.getTable(), 1);
            Assert.assertEquals(Arrays.asList("hello-world", "nmf"), shown);
        });
    }

    /**
     * Nothing is shown for a package file that the Supervisor could not read.
     */
    @Test
    public void testUnreadablePackage() throws Exception {
        SortTablesTest.onSwingThread(() -> {
            PackageManagementTablePanel panel = SortTablesTest.packages();
            doubleClick(panel.getTable(), 1);
            Assert.assertEquals("unreadable.nmfpack", panel.getSelectedPackage().getValue());
            Assert.assertNull(panel.getSelectedContent());
        });
    }

    private static SharedTablePanel apps(final List<String> shown) {
        return SortTablesTest.fill(new AppsLauncherTablePanel(null) {
            @Override
            protected void showSelectedRow() {
                shown.add(((AppDetails) getSelectedCOMObject().getObject()).getName().getValue());
            }
        },
                new AppDetails(new Identifier("b"), "text", "1.0", new Identifier("x"), true, false),
                new AppDetails(new Identifier("a"), "text", "1.1", new Identifier("y"), false, true));
    }

    private static void doubleClick(final JTable table, final int row) {
        table.setRowSelectionInterval(row, row); // Swing does this only with a display
        click(table, 1);
        click(table, 2);
    }

    static void click(final JTable table, final int count) {
        table.dispatchEvent(new MouseEvent(table, MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(),
                0, 1, 1, count, false, MouseEvent.BUTTON1));
    }
}
