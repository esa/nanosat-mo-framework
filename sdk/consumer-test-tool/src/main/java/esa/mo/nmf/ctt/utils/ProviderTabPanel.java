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
package esa.mo.nmf.ctt.utils;

import org.ccsds.moims.mo.mal.MOErrorException;
import esa.mo.com.impl.util.COMServicesConsumer;
import esa.mo.mc.impl.util.MCServicesConsumer;
import esa.mo.nmf.ctt.services.com.ArchiveConsumerManagerPanel;
import esa.mo.nmf.ctt.services.mc.*;
import esa.mo.nmf.ctt.services.sm.*;
import esa.mo.nmf.composites.GroundMOAdapterImpl;
import esa.mo.sm.impl.consumer.HeartbeatConsumerServiceImpl;
import esa.mo.sm.impl.util.SMServicesConsumer;
import java.awt.Color;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.JTabbedPane;
import org.ccsds.moims.mo.com.structures.Provider;
import org.ccsds.moims.mo.mal.MALException;
import org.ccsds.moims.mo.mal.MALInteractionException;
import org.ccsds.moims.mo.mal.structures.Blob;
import org.ccsds.moims.mo.mal.structures.Time;
import org.ccsds.moims.mo.mal.transport.MALMessageHeader;
import org.ccsds.moims.mo.sm.heartbeat.consumer.BeatSubscriptionKeys;
import org.ccsds.moims.mo.sm.heartbeat.consumer.HeartbeatAdapter;

/**
 * Tab panel for a single provider, holding one sub-tab per consumed service.
 *
 * @author Cesar Coelho
 */
public class ProviderTabPanel extends javax.swing.JPanel {

    private static final Logger LOGGER = Logger.getLogger(ProviderTabPanel.class.getName());
    /** The ground adapter connected to the provider. */
    protected final GroundMOAdapterImpl services;
    /** Checks the heartbeat of the provider. Once the tab is closed, it runs nothing more. */
    private final ScheduledExecutorService heartbeatTimer
            = new ScheduledThreadPoolExecutor(1, new ThreadPoolExecutor.DiscardPolicy());

    /**
     * Creates a new tab for a Provider and populates it.
     *
     * @param provider The provider summary.
     * @param authenticationId The authentication Id.
     * @param localNamePrefix The local name prefix.
     */
    public ProviderTabPanel(final Provider provider, Blob authenticationId, String localNamePrefix) {
        services = new GroundMOAdapterImpl(provider, authenticationId, localNamePrefix);
        initComponents();
    }

    /**
     * Returns the ground adapter connected to the provider.
     *
     * @return the ground adapter
     */
    public GroundMOAdapterImpl getServices() {
        return this.services;
    }

    private void insertServiceTab(String title, javax.swing.JComponent panel, String tooltip) {
        javax.swing.SwingUtilities.invokeLater(()
                -> serviceTabs.insertTab(title, null, panel, tooltip, serviceTabs.getTabCount()));
    }

    /**
     * Connects to the provider and inserts one sub-tab per available service.
     */
    public void insertServicesTabs() {
        try {
            startTabs();
        } catch (MOErrorException ex) {
            LOGGER.log(Level.SEVERE, "Could not connect to the provider.", ex);
        } catch (MALException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
        }
    }

    /**
     * Returns the tabbed pane holding the per-service sub-tabs.
     *
     * @return the service tabs
     */
    public JTabbedPane getTabs() {
        return serviceTabs;
    }

    private void startTabs() throws MOErrorException, MALException {
        // Software Management
        if (services.getSMServices() != null) {
            SMServicesConsumer sm = services.getSMServices();

            if (sm.getHeartbeatService() != null) {
                HeartbeatConsumerServiceImpl heartbeat = sm.getHeartbeatService();
                ProviderStatusAdapter providerStatusAdapter = new ProviderStatusAdapter(heartbeat);
                heartbeat.startListening(providerStatusAdapter);
            } else {
                javax.swing.SwingUtilities.invokeLater(() -> status.setText("Heartbeat service not available."));
            }

            if (sm.getAppsLauncherService() != null) {
                AppsLauncherConsumerPanel panel = new AppsLauncherConsumerPanel(sm.getAppsLauncherService());
                insertServiceTab("Apps Launcher service", panel, "Apps Launcher Tab");
                panel.init();
            }

            if (sm.getCommandExecutorService() != null) {
                CommandExecutorConsumerPanel panel = new CommandExecutorConsumerPanel(sm.getCommandExecutorService());
                insertServiceTab("Command Executor service", panel, "Command Executor Tab");
                panel.init();
            }

            if (sm.getPackageManagementService() != null) {
                PackageManagementConsumerPanel panel = new PackageManagementConsumerPanel(sm.getPackageManagementService());
                insertServiceTab("Package Management service", panel, "Package Management Tab");
                panel.init();
            }
        }

        // COM
        if (services.getCOMServices() != null) {
            COMServicesConsumer com = services.getCOMServices();

            if (com.getArchiveService() != null) {
                ArchiveConsumerManagerPanel panel = new ArchiveConsumerManagerPanel(com.getArchiveService());
                javax.swing.SwingUtilities.invokeLater(() -> {
                    int count = serviceTabs.getTabCount();
                    serviceTabs.insertTab("Archive Manager", null, panel, "Archive Tab", count);
                    panel.setArchiveSyncConfigs(count + 1, serviceTabs, services);
                });
            }

            /*
            if (services.getCOMServices().getArchiveSyncService() != null) {
                ArchiveSyncConsumerManagerPanel panel = new ArchiveSyncConsumerManagerPanel(com.getArchiveService(), com.getArchiveSyncService());
                int count = serviceTabs.getTabCount();
                serviceTabs.insertTab("ArchiveSync service", null, panel, "ArchiveSync Tab", count);
            }
             */
        }

        // MC
        if (services.getMCServices() != null) {
            MCServicesConsumer mc = services.getMCServices();

            if (mc.getActionService() != null) {
                ActionConsumerPanel panel = new ActionConsumerPanel(services);
                insertServiceTab("Action service", panel, "Action Tab");
                panel.init();
            }

            if (mc.getParameterService() != null) {
                ParameterConsumerPanel panel1 = new ParameterConsumerPanel(mc.getParameterService());
                ParameterPublishedValues panel2 = new ParameterPublishedValues(mc.getParameterService());
                javax.swing.SwingUtilities.invokeLater(() -> {
                    int count = serviceTabs.getTabCount();
                    serviceTabs.insertTab("Parameter service", null, panel1, "Parameter Tab", count);
                    serviceTabs.insertTab("Published Parameter Values", null, panel2, "Published Parameters Tab",
                            count + 1);
                });
                panel1.init();
                panel2.subscribeToParameters();
            }

            if (mc.getAggregationService() != null) {
                AggregationConsumerPanel panel = new AggregationConsumerPanel(mc.getAggregationService());
                insertServiceTab("Aggregation service", panel, "Aggregation Tab");
                panel.init();
            }

            if (mc.getAlertService() != null) {
                AlertConsumerPanel panel = new AlertConsumerPanel(mc.getAlertService());
                insertServiceTab("Alert service", panel, "Alert Tab");
                panel.init();
            }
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

        serviceTabs = new javax.swing.JTabbedPane();
        providerStatus = new javax.swing.JToolBar();
        jLabel3 = new javax.swing.JLabel();
        status = new javax.swing.JLabel();
        lastReceived = new javax.swing.JLabel();

        setLayout(new java.awt.BorderLayout());

        serviceTabs.setToolTipText("");
        serviceTabs.setCursor(new java.awt.Cursor(java.awt.Cursor.DEFAULT_CURSOR));
        serviceTabs.setMaximumSize(new java.awt.Dimension(800, 600));
        serviceTabs.setMinimumSize(new java.awt.Dimension(800, 600));
        serviceTabs.setPreferredSize(new java.awt.Dimension(800, 600));
        serviceTabs.setRequestFocusEnabled(false);
        add(serviceTabs, java.awt.BorderLayout.CENTER);

        providerStatus.setBorder(javax.swing.BorderFactory.createEtchedBorder(javax.swing.border.EtchedBorder.RAISED));
        providerStatus.setFloatable(false);
        providerStatus.setRollover(true);

        jLabel3.setText("Provider Status: ");
        providerStatus.add(jLabel3);

        status.setText("Unknown");
        providerStatus.add(status);
        providerStatus.add(lastReceived);

        add(providerStatus, java.awt.BorderLayout.NORTH);
    }// </editor-fold>//GEN-END:initComponents

    // Variables declaration - do not modify//GEN-BEGIN:variables
    private javax.swing.JLabel jLabel3;
    private javax.swing.JLabel lastReceived;
    private javax.swing.JToolBar providerStatus;
    private javax.swing.JTabbedPane serviceTabs;
    private javax.swing.JLabel status;
    // End of variables declaration//GEN-END:variables

    private class ProviderStatusAdapter extends HeartbeatAdapter {

        private static final long DELTA_ERROR = 2 * 1000; // 2 seconds = 2000 milliseconds
        private final long period; // In seconds
        private long lag; // In milliseconds
        private Time lastBeatAt = Time.now();

        public ProviderStatusAdapter(final HeartbeatConsumerServiceImpl heartbeat)
                throws MOErrorException, MALException {
            long timestamp = System.currentTimeMillis();
            double value = heartbeat.getHeartbeatStub().getPeriod().getInSeconds();
            lag = System.currentTimeMillis() - timestamp;
            period = (long) (value * 1000);
            status.setText("The provider is reachable! Beat period: " + value + " seconds");

            heartbeatTimer.scheduleAtFixedRate(new Thread() {
                int tryNumber = 0;

                @Override
                public void run() {
                    this.setPriority(MAX_PRIORITY);
                    final Time currentTime = Time.now();

                    // If the current time has passed the last beat + the beat period + a delta error
                    long threshold = lastBeatAt.getValue() + period + DELTA_ERROR;

                    if (currentTime.getValue() > threshold) {
                        // Then the provider is unresponsive
                        status.setText("Unresponsive! ");
                        status.setForeground(Color.RED);
                        // Next time the heartbeat comes, trigger the lag measurement
                        tryNumber = 3;
                    } else {
                        if (tryNumber >= 3) {
                            // Every three tries...
                            try {
                                long timestamp = System.currentTimeMillis();
                                heartbeat.getHeartbeatStub().getPeriod();
                                lag = System.currentTimeMillis() - timestamp; // Calculate the lag
                            } catch (MOErrorException | MALException ex) {
                                LOGGER.log(Level.SEVERE, null, ex);
                            }
                            tryNumber = 0;
                        }
                        tryNumber++;
                    }
                }
            }, period, period, TimeUnit.MILLISECONDS);
        }

        @Override
        public synchronized void beatNotifyReceived(MALMessageHeader msgHeader,
                org.ccsds.moims.mo.mal.structures.Identifier subscriptionId,
                org.ccsds.moims.mo.mal.structures.UpdateHeader updateHeader,
                BeatSubscriptionKeys keys,
                java.util.Map qosProperties) {
            lastBeatAt = Time.now();
            final Time onboardTime = msgHeader.getTimestamp();
            final long iDiff = lastBeatAt.getValue() - onboardTime.getValue();

            status.setText("Alive! ");
            status.setForeground(Color.BLUE);

            StringBuilder buf = new StringBuilder();
            buf.append("(Clocks diff: ");
            buf.append(iDiff);
            buf.append(" ms | Round-Trip Delay time: ");
            buf.append(lag);
            buf.append(" ms | Last beat received at: ");
            buf.append(lastBeatAt.toReadableString());
            buf.append(")");
            lastReceived.setText(buf.toString());
        }
    }

    @Override
    public void removeNotify() {
        super.removeNotify();
        heartbeatTimer.shutdown();
        if (getServices().getAuthenticationId() != null) {
            try {
                getServices().getCOMServices().getLoginService().getLoginStub().logout();
                getServices().setAuthenticationId(null);
                LOGGER.log(Level.INFO, "Logged out successfully");
            } catch (MOErrorException | MALException e) {
                LOGGER.log(Level.SEVERE, "Unexpected exception during logout!", e);
            }
        }
        getServices().closeConnections();
    }
}
