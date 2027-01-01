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
package esa.mo.nmf.ctt.services.com;

import esa.mo.com.impl.consumer.ArchiveConsumerServiceImpl;
import esa.mo.com.impl.provider.ArchivePersistenceObject;
import esa.mo.com.impl.util.ArchiveCOMObjectsOutput;
import esa.mo.com.impl.util.HelperCOM;
import esa.mo.nmf.ctt.utils.COMObjectWindow;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Semaphore;
import javax.swing.RowSorter;
import javax.swing.SortOrder;
import javax.swing.SwingUtilities;
import java.util.logging.Level;
import java.util.logging.Logger;
import esa.mo.nmf.ctt.utils.TableUtils;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableModel;
import javax.swing.table.TableRowSorter;
import org.ccsds.moims.mo.mal.MALException;
import org.ccsds.moims.mo.mal.MOErrorException;
import org.ccsds.moims.mo.mal.helpertools.helpers.HelperDomain;
import org.ccsds.moims.mo.mal.structures.Attribute;
import org.ccsds.moims.mo.mal.structures.Element;
import org.ccsds.moims.mo.mal.structures.LongList;

/**
 * Table panel showing the raw COM objects returned by a COM Archive query.
 *
 * @author Cesar Coelho
 */
public final class ArchiveTablePanel extends javax.swing.JPanel {

    private final ArchiveConsumerServiceImpl archiveService;
    private final DefaultTableModel archiveTableData;
    private List<ArchivePersistenceObject> comObjects;
    private Semaphore semaphore = new Semaphore(1);

    /**
     * Constructor.
     *
     * @param archiveObjectOutput The output list with Archive data.
     * @param archiveService The Archive service.
     */
    public ArchiveTablePanel(ArchiveCOMObjectsOutput archiveObjectOutput,
            final ArchiveConsumerServiceImpl archiveService) {
        initComponents();

        this.archiveService = archiveService;
        comObjects = new ArrayList<>();

        String[] archiveTableCol = new String[]{"Timestamp", "Domain", "Object Type",
            "Object Instance Identifier", "Related"};

        archiveTableData = new javax.swing.table.DefaultTableModel(new Object[][]{}, archiveTableCol) {
            Class[] types = new Class[]{
                java.lang.String.class, java.lang.String.class,
                java.lang.String.class, java.lang.Integer.class,
                java.lang.String.class, java.lang.String.class};

            @Override               //all cells false
            public boolean isCellEditable(int row, int column) {
                return false;
            }

            @Override
            public Class getColumnClass(int columnIndex) {
                return types[columnIndex];
            }
        };

        archiveTable.setModel(archiveTableData);

        archiveTable.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && getSelectedRow() != -1) {
                    // Get from the list of objects the one we want and display
                    ArchivePersistenceObject comObject = getSelectedCOMObject();
                    try {
                        new COMObjectWindow(
                                comObject, false, archiveService.getArchiveStub());
                    } catch (IOException ex) {
                        Logger.getLogger(ArchiveTablePanel.class.getName()).log(Level.SEVERE, null, ex);
                    }
                }
            }
        });

        TableRowSorter<TableModel> sorter = new TableRowSorter<>(archiveTable.getModel());
        archiveTable.setRowSorter(sorter);
        archiveTableData.addTableModelListener(
                e -> TableUtils.packColumnsLater(archiveTable));
        this.addEntries(archiveObjectOutput);
    }

    /**
     * Returns the selected view row index.
     *
     * @return the selected row index, or {@code -1} if none is selected
     */
    public int getSelectedRow() {
        return archiveTable.getSelectedRow();
    }

    /**
     * Returns the COM object in the selected row.
     *
     * @return the selected COM object
     */
    public ArchivePersistenceObject getSelectedCOMObject() {
        int modelRow = archiveTable.convertRowIndexToModel(this.getSelectedRow());
        return this.comObjects.get(modelRow);
    }

    /**
     * Returns all the COM objects shown in the table.
     *
     * @return the COM objects, in row order
     */
    public List<ArchivePersistenceObject> getAllCOMObjects() {
        return this.comObjects;
    }

    /**
     * Adds a row for each COM object contained in the given archive query output.
     *
     * @param archiveObjectOutput the archive query output to add, may be {@code null}
     */
    protected void addEntries(ArchiveCOMObjectsOutput archiveObjectOutput) {
        if (archiveObjectOutput == null) {
            return;
        }

        if (archiveObjectOutput.getArchiveDetailsList() == null) {
            return;
        }

        for (int i = 0; i < archiveObjectOutput.getArchiveDetailsList().size(); i++) {
            Element objects = (archiveObjectOutput.getObjectBodies() == null) ? null
                    : (Element) Attribute.javaType2Attribute(archiveObjectOutput.getObjectBodies().get(i));
            ArchivePersistenceObject comObject = new ArchivePersistenceObject(
                    archiveObjectOutput.getObjectType(),
                    archiveObjectOutput.getDomain(),
                    archiveObjectOutput.getArchiveDetailsList().get(i).getId(),
                    archiveObjectOutput.getArchiveDetailsList().get(i),
                    objects);

            addEntry(comObject);
        }
    }

    private Object[] buildRow(final ArchivePersistenceObject comObject) {
        String domain = "";
        String objType = "";
        String timestamp = "";
        String related = "null";

        if (comObject.getDomain() != null) {
            domain = HelperDomain.domain2domainId(comObject.getDomain());
        }

        if (comObject.getObjectType() != null) {
            objType = HelperCOM.objType2string(comObject.getObjectType());
        }

        if (comObject.getArchiveDetails().getRelatedLink() != null) {
            related = comObject.getArchiveDetails().getRelatedLink().toString();
        }

        if (comObject.getArchiveDetails().getTimestamp() != null) {
            timestamp = comObject.getArchiveDetails().getTimestamp().toReadableString();
        }

        return new Object[]{timestamp, domain, objType,
            comObject.getArchiveDetails().getId(), related};
    }

    private void addEntry(final ArchivePersistenceObject comObject) {
        try {
            semaphore.acquire();
        } catch (InterruptedException ex) {
            Logger.getLogger(ArchiveTablePanel.class.getName()).log(Level.SEVERE, null, ex);
        }

        archiveTableData.addRow(buildRow(comObject));
        comObjects.add(comObject);
        semaphore.release();
    }

    /**
     * Sorts the table by the timestamp column, most recent first.
     */
    public void sortByTimestamp() {
        javax.swing.SwingUtilities.invokeLater(() ->
                archiveTable.getRowSorter().setSortKeys(
                        Arrays.asList(new RowSorter.SortKey(0, SortOrder.DESCENDING))));
    }

    /**
     * Deletes the COM object in the selected row from the Archive. The row is removed only if the
     * Archive deleted the object. Without a selected row, nothing is deleted.
     */
    public void deleteSelectedObject() {
        if (getSelectedRow() == -1) {
            return;
        }

        ArchivePersistenceObject comObject = getSelectedCOMObject();
        LongList objIds = new LongList();
        objIds.add(comObject.getObjectId());

        try {
            archiveService.getArchiveStub().delete(comObject.getObjectType(), comObject.getDomain(), objIds);
            removeSelectedEntry();
        } catch (MOErrorException ex) {
            Logger.getLogger(ArchiveTablePanel.class.getName()).log(Level.SEVERE,
                    "The Archive refused to delete the object " + comObject.getObjectId(), ex);
        } catch (MALException ex) {
            Logger.getLogger(ArchiveTablePanel.class.getName()).log(Level.SEVERE,
                    "The object could not be deleted: " + comObject.getObjectId(), ex);
        }
    }

    /**
     * Removes the selected row and its COM object from the table.
     */
    public void removeSelectedEntry() {
        int modelRow = archiveTable.convertRowIndexToModel(this.getSelectedRow());
        comObjects.remove(modelRow);
        archiveTableData.removeRow(modelRow);
    }

    /**
     * Removes all rows and their COM objects.
     */
    public void removeAllEntries() {
        comObjects.clear();
        while (archiveTableData.getRowCount() != 0) {
            archiveTableData.removeRow(archiveTableData.getRowCount() - 1);
        }
    }

    /**
     * This method is called from within the constructor to initialize the form.
     * WARNING: Do NOT modify this code. The content of this method is always
     * regenerated by the Form Editor.
     */
    @SuppressWarnings("unchecked")
    // <editor-fold defaultstate="collapsed" desc="Generated Code">//GEN-BEGIN:initComponents
    private void initComponents() {

        jScrollPane3 = new javax.swing.JScrollPane();
        archiveTable = new javax.swing.JTable();

        jScrollPane3.setCursor(new java.awt.Cursor(java.awt.Cursor.DEFAULT_CURSOR));
        jScrollPane3.setHorizontalScrollBar(null);
        jScrollPane3.setPreferredSize(new java.awt.Dimension(796, 380));
        jScrollPane3.setRequestFocusEnabled(false);

        archiveTable.setModel(new javax.swing.table.DefaultTableModel(new Object[][]{
            {null, null, null, null, null},
            {null, null, null, null, null}},
            new String[]{"Domain", "Object Type", "Obj Instance Id", "Timestamp", "Related"}) {
            Class[] types = new Class[]{java.lang.String.class, java.lang.String.class, java.lang.String.class,
                                        java.lang.String.class, java.lang.String.class};

            public Class getColumnClass(int columnIndex) {
                return types[columnIndex];
            }
        });
        archiveTable.setAlignmentX(0.0F);
        archiveTable.setAutoResizeMode(javax.swing.JTable.AUTO_RESIZE_ALL_COLUMNS);
        archiveTable.setAutoscrolls(false);
        archiveTable.setCursor(new java.awt.Cursor(java.awt.Cursor.DEFAULT_CURSOR));
        archiveTable.setMaximumSize(null);
        archiveTable.addContainerListener(new java.awt.event.ContainerAdapter() {
            public void componentAdded(java.awt.event.ContainerEvent evt) {
                archiveTableComponentAdded(evt);
            }
        });
        jScrollPane3.setViewportView(archiveTable);

        javax.swing.GroupLayout layout = new javax.swing.GroupLayout(this);
        this.setLayout(layout);
        layout.setHorizontalGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING).addComponent(
            jScrollPane3, javax.swing.GroupLayout.DEFAULT_SIZE, 617, Short.MAX_VALUE));
        layout.setVerticalGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING).addComponent(
            jScrollPane3, javax.swing.GroupLayout.DEFAULT_SIZE, 204, Short.MAX_VALUE));
    }// </editor-fold>//GEN-END:initComponents

    private void archiveTableComponentAdded(java.awt.event.ContainerEvent evt) {//GEN-FIRST:event_archiveTableComponentAdded
    }//GEN-LAST:event_archiveTableComponentAdded

    // Variables declaration - do not modify//GEN-BEGIN:variables
    private javax.swing.JTable archiveTable;
    private javax.swing.JScrollPane jScrollPane3;
    // End of variables declaration//GEN-END:variables
}
