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

import esa.mo.com.impl.consumer.ArchiveConsumerServiceImpl;
import esa.mo.nmf.NMFConsumer;
import esa.mo.nmf.ctt.services.com.ArchiveConsumerManagerPanel;
import esa.mo.nmf.ctt.services.com.ArchiveTablePanel;
import java.awt.Component;
import java.awt.Container;
import java.io.IOException;
import java.net.MalformedURLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.JButton;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import org.ccsds.moims.mo.com.archive.consumer.ArchiveAdapter;
import org.ccsds.moims.mo.com.archive.consumer.ArchiveStub;
import org.ccsds.moims.mo.com.structures.ArchiveDetails;
import org.ccsds.moims.mo.com.structures.ArchiveDetailsList;
import org.ccsds.moims.mo.com.structures.ArchiveQuery;
import org.ccsds.moims.mo.com.structures.ObjectType;
import org.ccsds.moims.mo.com.structures.QueryFilter;
import org.ccsds.moims.mo.mal.MALException;
import org.ccsds.moims.mo.mal.UnknownException;
import org.ccsds.moims.mo.mal.helpertools.connections.SingleConnectionDetails;
import org.ccsds.moims.mo.mal.helpertools.helpers.HelperMisc;
import org.ccsds.moims.mo.mal.structures.Identifier;
import org.ccsds.moims.mo.mal.structures.IdentifierList;
import org.ccsds.moims.mo.mal.structures.LongList;
import org.ccsds.moims.mo.mal.structures.Time;
import org.ccsds.moims.mo.mal.structures.URI;
import org.ccsds.moims.mo.mc.parameter.ParameterServiceInfo;
import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

/**
 * Presses the buttons of the Archive tab. The Archive holds the objects 1 to 4, and the tab shows
 * the newest object first.
 */
public class ArchiveTabTest {

    private static final int OBJECT_ID_COLUMN = 3;

    private static final Logger LOGGER = Logger.getLogger(ArchiveTablePanel.class.getName());

    private FakeArchive archive;
    private ArchiveConsumerManagerPanel tab;

    /**
     * The tab is never shown, so the tests do not need a display.
     */
    @BeforeClass
    public static void setUp() throws IOException {
        System.setProperty("java.awt.headless", "true");
        HelperMisc.loadConsumerProperties();
        System.setProperty("org.ccsds.moims.mo.mal.transport.tcpip.autohost", "false"); // Opens no port
        NMFConsumer.initHelpers();
    }

    @Before
    public void openTab() throws Exception {
        archive = new FakeArchive();
        SortTablesTest.onSwingThread(() -> tab = new ArchiveConsumerManagerPanel(archive));
        press("Get All");
        Assert.assertEquals(Arrays.asList(4L, 3L, 2L, 1L), shownObjects());
    }

    @After
    public void logAgain() {
        LOGGER.setLevel(null);
    }

    /**
     * The button deletes the object that the selected row shows, also after an earlier deletion.
     */
    @Test
    public void testDeletesTheSelectedObjects() throws Exception {
        select(1L);
        press("Delete Object");
        select(3L);
        press("Delete Object");
        Assert.assertEquals(Arrays.asList(1L, 3L), archive.deleted);
        Assert.assertEquals(Arrays.asList(4L, 2L), shownObjects());

        select(2L);
        press("Delete Object");
        select(4L);
        press("Delete Object");
        Assert.assertEquals(Arrays.asList(1L, 3L, 2L, 4L), archive.deleted);
        Assert.assertEquals(Collections.emptyList(), shownObjects());
    }

    /**
     * An object that the provider did not delete stays in the table.
     */
    @Test
    public void testRefusedDeletion() throws Exception {
        LOGGER.setLevel(Level.OFF); // The refused deletion is logged
        archive.refuses = true;
        select(3L);
        press("Delete Object");
        Assert.assertEquals(Arrays.asList(4L, 3L, 2L, 1L), shownObjects());
    }

    /**
     * Without a selected object, the button does nothing. The Home tab never has one.
     */
    @Test
    public void testNothingSelected() throws Exception {
        press("Delete Object");
        SortTablesTest.onSwingThread(() -> find(tab, JTabbedPane.class, null).setSelectedIndex(0));
        press("Delete Object");
        Assert.assertEquals(Collections.emptyList(), archive.deleted);
    }

    /**
     * A double click shows the object of the selected row. Without one, there is nothing to show.
     */
    @Test
    public void testDoubleClickWithoutSelection() throws Exception {
        SortTablesTest.onSwingThread(() -> DoubleClickTest.click(find(tab, JTable.class, null), 2));
    }

    private void press(final String button) throws Exception {
        SortTablesTest.onSwingThread(() -> find(tab, JButton.class, button).doClick(0));
    }

    private void select(final long objectId) throws Exception {
        int row = shownObjects().indexOf(objectId);
        SortTablesTest.onSwingThread(() -> find(tab, JTable.class, null).setRowSelectionInterval(row, row));
    }

    private List<Long> shownObjects() throws Exception {
        List<Long> ids = new ArrayList<>();
        SortTablesTest.onSwingThread(() -> {
            JTable table = find(tab, JTable.class, null);
            for (int row = 0; row < table.getRowCount(); row++) {
                ids.add((Long) table.getValueAt(row, OBJECT_ID_COLUMN));
            }
        });
        return ids;
    }

    /**
     * Finds a component of a class and, if it is a button, with a text.
     */
    private static <T extends Component> T find(final Container container, final Class<T> type, final String text) {
        for (Component component : container.getComponents()) {
            if (type.isInstance(component) && (text == null || text.equals(((JButton) component).getText()))) {
                return type.cast(component);
            }
            T found = (component instanceof Container) ? find((Container) component, type, text) : null;
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /**
     * Answers a query with the objects 1 to 4, and records which objects are deleted.
     */
    private static class FakeArchive extends ArchiveConsumerServiceImpl {

        private final List<Long> deleted = new ArrayList<>();
        private boolean refuses = false;

        // The address is never contacted
        FakeArchive() throws MALException, MalformedURLException {
            super(new SingleConnectionDetails(new URI("maltcp://127.0.0.1:1/Archive"), null, domain()));
        }

        private static IdentifierList domain() {
            IdentifierList domain = new IdentifierList();
            domain.add(new Identifier("esa"));
            return domain;
        }

        @Override
        public ArchiveStub getArchiveStub() {
            return new ArchiveStub(null) {
                @Override
                public void query(Boolean returnBody, ObjectType objType, ArchiveQuery archiveQuery,
                        QueryFilter queryFilter, ArchiveAdapter adapter) {
                    ArchiveDetailsList details = new ArchiveDetailsList();
                    for (long id = 1; id <= 4; id++) {
                        details.add(new ArchiveDetails(id, null, new Time(id * 1000), null));
                    }
                    adapter.queryUpdateReceived(null, ParameterServiceInfo.PARAMETERDEFINITION_OBJECT_TYPE,
                            domain(), details, null, null);
                    adapter.queryResponseReceived(null, null);
                }

                @Override
                public LongList delete(ObjectType objType, IdentifierList domain, LongList ids) throws UnknownException {
                    if (refuses) {
                        throw new UnknownException("Refused by the test");
                    }
                    deleted.addAll(ids);
                    return ids;
                }
            };
        }
    }
}
