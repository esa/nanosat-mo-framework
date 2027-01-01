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
package esa.mo.nmf.ctt.services.sm;

import esa.mo.com.impl.provider.ArchivePersistenceObject;
import esa.mo.nmf.ctt.utils.SharedTablePanel;
import esa.mo.nmf.ctt.windows.element.MOWindow;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.table.DefaultTableModel;
import org.ccsds.moims.mo.mal.structures.Identifier;
import org.ccsds.moims.mo.sm.structures.PackageContent;

/**
 * Table panel listing the packages known to the PackageManagement service and whether each is
 * installed.
 *
 * @author Cesar Coelho
 */
public class PackageManagementTablePanel extends SharedTablePanel {

    /** What the metadata of each package file holds, in row order, or null if it is unknown. */
    private final List<PackageContent> contents = new ArrayList<>();

    /**
     * Creates the package-management table panel.
     */
    public PackageManagementTablePanel() {
        super(null);
    }

    @Override
    public void addEntry(final ArchivePersistenceObject comObject) {
        Logger.getLogger(SharedTablePanel.class.getName()).log(Level.SEVERE, "This method cannot be used!");
    }

    @Override
    protected void showSelectedRow() {
        PackageContent content = getSelectedContent();
        if (content != null) {
            new MOWindow(content, false);
        }
    }

    @Override
    public synchronized void removeAllEntries() {
        // Synchronized as the method it overrides is: the rest of the table is
        // guarded on this panel, and an override that is not takes the rows
        // away while another thread is reading them.
        contents.clear();
        while (tableData.getRowCount() != 0) {
            tableData.removeRow(tableData.getRowCount() - 1);
        }
    }

    /**
     * Returns the name of the package in the selected row.
     *
     * @return the selected package name
     */
    public Identifier getSelectedPackage() {
        int index = this.getSelectedRow();
        // The name is on column 0
        return (Identifier) tableData.getValueAt(index, 0);
    }

    /**
     * Returns what the metadata of the package in the selected row holds.
     *
     * @return the content of the selected package, or {@code null} if it is unknown
     */
    public PackageContent getSelectedContent() {
        return contents.get(this.getSelectedRow());
    }

    /**
     * Adds a package row to the table.
     *
     * @param name the name of the package file
     * @param isInstalled whether the package is installed
     * @param content what the metadata of the package file holds, or null if unknown
     */
    public void addEntry(final Identifier name, final boolean isInstalled, final PackageContent content) {
        try {
            semaphore.acquire();
        } catch (InterruptedException ex) {
            Logger.getLogger(SharedTablePanel.class.getName()).log(Level.SEVERE, null, ex);
        }

        boolean known = content != null && content.getName() != null;
        contents.add(known ? content : null);
        // As a String, because the column is sorted as Strings
        String type = (known && content.getType() != null) ? content.getType().toString() : "";
        tableData.addRow(new Object[]{name, isInstalled,
            known ? content.getName().getValue() : "", known ? content.getVersion() : "", type});

        semaphore.release();
    }

    /**
     * Updates the installed status shown for the selected package.
     *
     * @param status {@code true} if the package is installed
     */
    public void switchEnabledstatus(boolean status) {
        try {
            semaphore.acquire();
        } catch (InterruptedException ex) {
            Logger.getLogger(SharedTablePanel.class.getName()).log(Level.SEVERE, null, ex);
        }

        // 1 because it is where isInstalled is!
        tableData.setValueAt(status, this.getSelectedRow(), 1);

        semaphore.release();
    }

    @Override
    public void defineTableContent() {

        String[] tableCol = new String[]{"Package file", "isInstalled", "Name", "Version", "Type"};

        tableData = new javax.swing.table.DefaultTableModel(new Object[][]{}, tableCol) {
            // Column 0 holds an Identifier object (see getSelectedPackage), not a
            // String. Declaring it Object makes the row sorter compare via
            // toString() instead of casting the value to String, which threw a
            // ClassCastException when the table was sorted or rows were removed.
            Class[] types = new Class[]{java.lang.Object.class, java.lang.Boolean.class,
                java.lang.String.class, java.lang.String.class, java.lang.String.class};

            @Override               //all cells false
            public boolean isCellEditable(int row, int column) {
                return false;
            }

            @Override
            public Class getColumnClass(int columnIndex) {
                return types[columnIndex];
            }
        };

        super.getTable().setModel(tableData);
    }

    /**
     * Returns the table model backing this panel.
     *
     * @return the table model
     */
    public DefaultTableModel getTableData() {
        return tableData;
    }

}
