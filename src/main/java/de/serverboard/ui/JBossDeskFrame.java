package de.serverboard.ui;

import de.serverboard.model.Deployment;
import de.serverboard.model.Server;
import de.serverboard.persistence.ServerRepository;
import de.serverboard.service.JbossCliLauncher;
import de.serverboard.service.JbossManagementService;
import de.serverboard.service.LocalServerController;
import de.serverboard.service.ServerReachabilityMonitor;
import de.serverboard.service.ServerDeploymentMonitor;

import javax.swing.*;
import javax.swing.border.*;
import javax.swing.plaf.basic.BasicButtonUI;
import javax.swing.plaf.basic.BasicScrollBarUI;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.time.Duration;
import java.util.prefs.Preferences;

public final class JBossDeskFrame extends JFrame {
    private enum Availability { CHECKING, ONLINE, DEGRADED, OFFLINE, STARTING, STOPPING }

    private Color BG, SURFACE, INK, MUTED, BLUE, LINE, GREEN, AMBER;
    private Color ICON_BG, DEPLOYED_BG, DEPLOYED_LINE, UNDEPLOYED_BG, UNDEPLOYED_LINE;

    // The reachability monitor reads this collection off the Swing thread while
    // edits happen on the EDT. A copy-on-write list gives the monitor safe snapshots.
    private final List<Server> servers = new CopyOnWriteArrayList<>();
    private final JPanel cards = new JPanel(new GridBagLayout());
    private final JLabel total = new JLabel("0"), deployedCount = new JLabel("0"), undeployedCount = new JLabel("0");
    private final Preferences preferences = Preferences.userNodeForPackage(JBossDeskFrame.class);
    private final ServerRepository repository = new ServerRepository(
            Path.of(System.getProperty("user.home"), ".jboss-desk", "servers.json"));
    private final JbossCliLauncher cliLauncher = new JbossCliLauncher();
    private final JbossManagementService managementService = new JbossManagementService();
    private final LocalServerController localServerController = new LocalServerController();
    private final Map<Server, Availability> availability = new IdentityHashMap<>();
    private final Map<Server, ServerReachabilityMonitor.CheckResult> healthResults = new IdentityHashMap<>();
    private final Map<Server, Boolean> localServerCache = new IdentityHashMap<>();
    private final Map<Server, JLabel> availabilityBadges = new IdentityHashMap<>();
    private final Map<Server, JButton> powerButtons = new IdentityHashMap<>();
    private final Map<Server, Boolean> pendingPowerState = new IdentityHashMap<>();
    private final Map<Server, Long> pendingPowerDeadline = new IdentityHashMap<>();
    private final ServerReachabilityMonitor reachabilityMonitor = new ServerReachabilityMonitor(
            () -> List.copyOf(servers), this::onReachabilityChanged);
    private final ServerDeploymentMonitor deploymentMonitor = new ServerDeploymentMonitor(
            () -> List.copyOf(servers), managementService, this::onDeploymentsChanged);
    private JScrollPane cardsScroll;
    private boolean darkMode = preferences.getBoolean("darkMode", false);
    private String filter = "Alle";
    private String searchQuery = "";

    public JBossDeskFrame() {
        super("JBoss Desk");
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setMinimumSize(new Dimension(990, 680));
        setSize(1160, 780);
        setLocationRelativeTo(null);
        applyPalette();
        getContentPane().setBackground(BG);
        try {
            servers.addAll(repository.load());
        } catch (IOException ex) {
            showError("Die Serverliste konnte nicht geladen werden: " + ex.getMessage());
        }
        build();
        refresh();
        reachabilityMonitor.start();
        deploymentMonitor.start();
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosed(java.awt.event.WindowEvent e) {
                reachabilityMonitor.close();
                deploymentMonitor.close();
            }
        });
    }

    private void build() {
        JPanel root = new JPanel(new BorderLayout(24, 22));
        root.setBorder(new EmptyBorder(26, 30, 26, 30));
        root.setBackground(BG);
        root.setOpaque(true);
        setContentPane(root);

        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);
        JPanel brand = new JPanel(new GridLayout(2, 1));
        brand.setOpaque(false);
        JLabel title = new JLabel("JBoss Desk");
        title.setFont(new Font("Segoe UI", Font.BOLD, 29));
        title.setForeground(INK);
        JLabel subtitle = new JLabel("Serverübersicht · Verbindungen · Deployments");
        subtitle.setFont(new Font("Segoe UI", Font.PLAIN, 14));
        subtitle.setForeground(MUTED);
        brand.add(title);
        brand.add(subtitle);
        header.add(brand, BorderLayout.WEST);
        JPanel headerActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        headerActions.setOpaque(false);
        JPanel themeControl = new JPanel(new FlowLayout(FlowLayout.CENTER, 8, 0));
        themeControl.setOpaque(false);
        JLabel themeLabel = new JLabel("Dunkelmodus");
        themeLabel.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        themeLabel.setForeground(MUTED);
        JToggleButton themeToggle = new ThemeToggle(darkMode);
        themeToggle.setToolTipText("Dunkelmodus umschalten");
        themeToggle.getAccessibleContext().setAccessibleName("Dunkelmodus");
        themeToggle.addActionListener(e -> setDarkMode(themeToggle.isSelected()));
        themeControl.add(themeLabel);
        themeControl.add(themeToggle);
        headerActions.add(themeControl);
        JButton about = button("Info", false);
        about.addActionListener(e -> showAbout());
        headerActions.add(about);
        JButton add = button("+  Server hinzufügen", true);
        add.addActionListener(e -> addServer());
        headerActions.add(add);
        header.add(headerActions, BorderLayout.EAST);
        root.add(header, BorderLayout.NORTH);

        JPanel center = new JPanel(new BorderLayout(0, 18));
        center.setOpaque(false);
        JPanel stats = new JPanel(new GridLayout(1, 3, 14, 0));
        stats.setOpaque(false);
        stats.add(statCard("GESPEICHERTE SERVER", total));
        stats.add(statCard("DEPLOYED", deployedCount));
        stats.add(statCard("UNDEPLOYED", undeployedCount));
        center.add(stats, BorderLayout.NORTH);

        JPanel listPanel = new JPanel(new BorderLayout(0, 13));
        listPanel.setOpaque(false);
        JPanel listHead = new JPanel(new BorderLayout());
        listHead.setOpaque(false);
        JLabel heading = new JLabel("Deine Server");
        heading.setFont(new Font("Segoe UI", Font.BOLD, 19));
        heading.setForeground(INK);
        listHead.add(heading, BorderLayout.WEST);
        JTextField search = new JTextField(searchQuery, 20);
        search.setToolTipText("Server nach Name oder URL suchen");
        search.setBackground(darkMode ? new Color(24, 33, 42) : Color.WHITE);
        search.setForeground(INK);
        search.setCaretColor(INK);
        search.setBorder(new CompoundBorder(new LineBorder(LINE), new EmptyBorder(6, 9, 6, 9)));
        search.getDocument().addDocumentListener(new DocumentListener() {
            private void changed() {
                searchQuery = search.getText().trim().toLowerCase(java.util.Locale.ROOT);
                refresh();
            }
            @Override public void insertUpdate(DocumentEvent e) { changed(); }
            @Override public void removeUpdate(DocumentEvent e) { changed(); }
            @Override public void changedUpdate(DocumentEvent e) { changed(); }
        });
        listHead.add(search, BorderLayout.CENTER);
        JPanel filters = new JPanel(new FlowLayout(FlowLayout.RIGHT, 7, 0));
        filters.setOpaque(false);
        for (String value : List.of("Alle", "In Verwendung", "Alt")) {
            JButton b = button(value, value.equals(filter));
            b.addActionListener(e -> { filter = value; refresh(); });
            filters.add(b);
        }
        listHead.add(filters, BorderLayout.EAST);
        listPanel.add(listHead, BorderLayout.NORTH);
        cards.setOpaque(false);
        cardsScroll = new JScrollPane(cards);
        cardsScroll.setBorder(null);
        cardsScroll.getViewport().setOpaque(false);
        cardsScroll.setOpaque(false);
        cardsScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        cardsScroll.getViewport().addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override public void componentResized(java.awt.event.ComponentEvent e) { refresh(); }
        });
        JScrollBar verticalBar = cardsScroll.getVerticalScrollBar();
        verticalBar.setPreferredSize(new Dimension(9, 0));
        verticalBar.setUnitIncrement(18);
        verticalBar.setOpaque(false);
        verticalBar.setUI(new BasicScrollBarUI() {
            @Override protected void configureScrollBarColors() {
                thumbColor = darkMode ? new Color(93, 111, 127) : new Color(174, 190, 202);
                trackColor = BG;
            }
            @Override protected JButton createDecreaseButton(int orientation) { return zeroButton(); }
            @Override protected JButton createIncreaseButton(int orientation) { return zeroButton(); }
            private JButton zeroButton() {
                JButton b = new JButton();
                b.setPreferredSize(new Dimension(0, 0));
                b.setMinimumSize(new Dimension(0, 0));
                b.setMaximumSize(new Dimension(0, 0));
                return b;
            }
            @Override protected void paintTrack(Graphics g, JComponent c, Rectangle r) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setColor(BG);
                g2.fillRect(r.x, r.y, r.width, r.height);
                g2.dispose();
            }
            @Override protected void paintThumb(Graphics g, JComponent c, Rectangle r) {
                if (r.isEmpty() || !scrollbar.isEnabled()) return;
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(isDragging ? MUTED : thumbColor);
                g2.fillRoundRect(r.x + 2, r.y + 2, Math.max(3, r.width - 4), Math.max(8, r.height - 4), 8, 8);
                g2.dispose();
            }
        });
        listPanel.add(cardsScroll, BorderLayout.CENTER);
        center.add(listPanel, BorderLayout.CENTER);
        root.add(center, BorderLayout.CENTER);

        JLabel footer = new JLabel("Erreichbarkeit wird beim Start und danach jede Minute geprüft · Start/Stopp nur für lokale Server");
        footer.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        footer.setForeground(MUTED);
        root.add(footer, BorderLayout.SOUTH);
    }

    private JPanel statCard(String name, JLabel value) {
        JPanel p = new JPanel(new BorderLayout(10, 4));
        p.setBackground(SURFACE);
        p.setBorder(new CompoundBorder(new LineBorder(LINE), new EmptyBorder(16, 18, 16, 18)));
        JLabel label = new JLabel(name);
        label.setFont(new Font("Segoe UI", Font.BOLD, 11));
        label.setForeground(MUTED);
        value.setFont(new Font("Segoe UI", Font.BOLD, 26));
        value.setForeground(INK);
        p.add(label, BorderLayout.NORTH);
        p.add(value, BorderLayout.CENTER);
        return p;
    }

    private JButton button(String text, boolean primary) {
        JButton b = new JButton(text);
        b.setUI(new BasicButtonUI());
        b.setFont(new Font("Segoe UI", primary ? Font.BOLD : Font.PLAIN, 13));
        b.setFocusPainted(false);
        b.setOpaque(true);
        b.setContentAreaFilled(true);
        b.setBorderPainted(true);
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.setBorder(new CompoundBorder(new LineBorder(primary ? BLUE : LINE), new EmptyBorder(7, 9, 7, 9)));
        b.setBackground(primary ? BLUE : SURFACE);
        b.setForeground(primary ? new Color(255, 255, 255) : INK);
        return b;
    }

    private void refresh() {
        cards.removeAll();
        availabilityBadges.clear();
        powerButtons.clear();
        cards.setLayout(new GridBagLayout());
        int deployed = 0, undeployed = 0;
        List<Server> visibleServers = new ArrayList<>();
        for (Server server : servers) {
            for (Deployment deployment : server.getDeployments()) {
                if (deployment.isDeployed()) deployed++; else undeployed++;
            }
            if ((filter.equals("In Verwendung") || filter.equals("Alt")) && !server.getStatus().equals(filter)) continue;
            if (!searchQuery.isEmpty() && !server.getName().toLowerCase(java.util.Locale.ROOT).contains(searchQuery)
                    && !server.getUrl().toLowerCase(java.util.Locale.ROOT).contains(searchQuery)
                    && !server.getManagementUrl().toLowerCase(java.util.Locale.ROOT).contains(searchQuery)) continue;
            visibleServers.add(server);
        }
        total.setText(String.valueOf(servers.size()));
        deployedCount.setText(String.valueOf(deployed));
        undeployedCount.setText(String.valueOf(undeployed));
        if (visibleServers.isEmpty()) {
            JPanel empty = new JPanel(new GridBagLayout());
            empty.setOpaque(false);
            JLabel message = new JLabel(servers.isEmpty()
                    ? "Noch keine Server gespeichert. Füge oben deine erste Verbindung hinzu."
                    : searchQuery.isEmpty() ? "Keine Server in dieser Auswahl." : "Keine Server passen zu deiner Suche.");
            message.setForeground(MUTED);
            message.setFont(new Font("Segoe UI", Font.PLAIN, 15));
            empty.add(message);
            GridBagConstraints emptyConstraints = new GridBagConstraints();
            emptyConstraints.gridx = 0;
            emptyConstraints.gridy = 0;
            emptyConstraints.gridwidth = 3;
            emptyConstraints.weightx = 1;
            emptyConstraints.weighty = 1;
            emptyConstraints.fill = GridBagConstraints.BOTH;
            cards.add(empty, emptyConstraints);
        } else {
            int viewportWidth = cardsScroll == null ? 0 : cardsScroll.getViewport().getWidth();
            if (viewportWidth <= 0) viewportWidth = getWidth() - 100;
            int columns = viewportWidth >= 1220 ? 3 : viewportWidth >= 640 ? 2 : 1;
            for (int index = 0; index < visibleServers.size(); index++) {
                GridBagConstraints constraints = new GridBagConstraints();
                constraints.gridx = index % columns;
                constraints.gridy = index / columns;
                constraints.weightx = 1;
                constraints.anchor = GridBagConstraints.NORTH;
                constraints.fill = GridBagConstraints.HORIZONTAL;
                constraints.insets = new Insets(0, 0, 14, constraints.gridx == columns - 1 ? 0 : 14);
                cards.add(serverCard(visibleServers.get(index)), constraints);
            }
            int remainder = visibleServers.size() % columns;
            if (remainder != 0) {
                int lastRow = visibleServers.size() / columns;
                for (int column = remainder; column < columns; column++) {
                    GridBagConstraints spacer = new GridBagConstraints();
                    spacer.gridx = column;
                    spacer.gridy = lastRow;
                    spacer.weightx = 1;
                    spacer.fill = GridBagConstraints.HORIZONTAL;
                    spacer.insets = new Insets(0, 0, 14, column == columns - 1 ? 0 : 14);
                    cards.add(Box.createHorizontalGlue(), spacer);
                }
            }
            GridBagConstraints bottomSpace = new GridBagConstraints();
            bottomSpace.gridx = 0;
            bottomSpace.gridy = (visibleServers.size() + columns - 1) / columns;
            bottomSpace.gridwidth = columns;
            bottomSpace.weightx = 1;
            bottomSpace.weighty = 1;
            bottomSpace.fill = GridBagConstraints.BOTH;
            cards.add(Box.createGlue(), bottomSpace);
        }
        cards.revalidate();
        cards.repaint();
    }

    private JPanel serverCard(Server server) {
        JPanel card = new JPanel(new BorderLayout(0, 9));
        card.setBackground(SURFACE);
        card.setBorder(new CompoundBorder(new LineBorder(LINE), new EmptyBorder(15, 15, 14, 15)));
        int deploymentRows = (server.getDeployments().size() + 1) / 2;
        card.setPreferredSize(new Dimension(360, 246 + deploymentRows * 60));
        card.setMinimumSize(new Dimension(280, 230));

        JPanel top = new JPanel(new BorderLayout());
        top.setOpaque(false);
        JLabel icon = new JLabel("JB");
        icon.setOpaque(true);
        icon.setBackground(ICON_BG);
        icon.setForeground(BLUE);
        icon.setFont(new Font("Segoe UI", Font.BOLD, 13));
        icon.setHorizontalAlignment(SwingConstants.CENTER);
        icon.setPreferredSize(new Dimension(38, 34));
        top.add(icon, BorderLayout.WEST);
        JPanel badges = new JPanel(new FlowLayout(FlowLayout.RIGHT, 5, 0));
        badges.setOpaque(false);
        JLabel useBadge = new JLabel("  " + server.getStatus() + "  ");
        useBadge.setOpaque(true);
        useBadge.setFont(new Font("Segoe UI", Font.BOLD, 10));
        useBadge.setForeground(server.getStatus().equals("In Verwendung") ? GREEN : server.getStatus().equals("Alt") ? AMBER : MUTED);
        useBadge.setBackground(statusBackground(server.getStatus()));
        JLabel liveBadge = new JLabel();
        liveBadge.setOpaque(true);
        liveBadge.setFont(new Font("Segoe UI", Font.BOLD, 10));
        liveBadge.setBorder(new EmptyBorder(4, 5, 4, 5));
        availabilityBadges.put(server, liveBadge);
        updateAvailabilityBadge(server);
        badges.add(useBadge);
        badges.add(liveBadge);
        top.add(badges, BorderLayout.EAST);
        card.add(top, BorderLayout.NORTH);

        JPanel content = new JPanel();
        content.setOpaque(false);
        content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
        JLabel name = new JLabel(server.getName());
        name.setFont(new Font("Segoe UI", Font.BOLD, 17));
        name.setForeground(INK);
        name.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel url = new JLabel("<html><div style='width:270px'>" + escape(server.getUrl()) + "</div></html>");
        url.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        url.setForeground(MUTED);
        url.setAlignmentX(Component.LEFT_ALIGNMENT);
        content.add(name);
        content.add(Box.createVerticalStrut(3));
        content.add(url);
        JLabel managementUrl = new JLabel("Management · " + escape(server.getManagementUrl()));
        managementUrl.setFont(new Font("Segoe UI", Font.PLAIN, 10));
        managementUrl.setForeground(MUTED);
        managementUrl.setAlignmentX(Component.LEFT_ALIGNMENT);
        content.add(Box.createVerticalStrut(2));
        content.add(managementUrl);
        content.add(Box.createVerticalStrut(12));

        JPanel depHeader = new JPanel(new BorderLayout(5, 0));
        depHeader.setOpaque(false);
        JLabel depLabel = new JLabel("DEPLOYMENTS  ·  " + server.getDeployments().size()
                + (!server.getDeploymentsSyncError().isBlank() ? "  ·  SYNC FEHLER"
                : server.isDeploymentsSynchronized() ? "  ·  LIVE" : ""));
        depLabel.setFont(new Font("Segoe UI", Font.BOLD, 10));
        depLabel.setForeground(MUTED);
        if (!server.getDeploymentsSyncError().isBlank()) {
            depLabel.setForeground(AMBER);
            depLabel.setToolTipText(server.getDeploymentsSyncError());
        }
        if (server.getDeploymentsSyncError().isBlank() && server.isDeploymentsSynchronized()
                && !server.getDeploymentsSyncedAt().isBlank()) {
            try {
                String time = java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss")
                        .withZone(java.time.ZoneId.systemDefault())
                        .format(java.time.Instant.parse(server.getDeploymentsSyncedAt()));
                depLabel.setToolTipText("Zuletzt live synchronisiert: " + time);
            } catch (RuntimeException ignored) { }
        }
        depHeader.add(depLabel, BorderLayout.WEST);
        JButton addDeployment = button("+", false);
        addDeployment.setToolTipText("Lokale Deployment-Notiz hinzufügen");
        addDeployment.setPreferredSize(new Dimension(34, 30));
        addDeployment.setMaximumSize(new Dimension(34, 30));
        addDeployment.addActionListener(e -> addDeployment(server));
        depHeader.add(addDeployment, BorderLayout.EAST);
        JButton syncDeployments = button("Sync", false);
        syncDeployments.setToolTipText("Live-Deployments jetzt aus JBoss lesen");
        syncDeployments.setPreferredSize(new Dimension(52, 30));
        syncDeployments.setMaximumSize(new Dimension(52, 30));
        syncDeployments.addActionListener(e -> deploymentMonitor.syncNow(server));
        JPanel deploymentActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 5, 0));
        deploymentActions.setOpaque(false);
        deploymentActions.add(syncDeployments);
        deploymentActions.add(addDeployment);
        depHeader.add(deploymentActions, BorderLayout.EAST);
        depHeader.setMaximumSize(new Dimension(Integer.MAX_VALUE, 32));
        depHeader.setAlignmentX(Component.LEFT_ALIGNMENT);
        content.add(depHeader);
        content.add(Box.createVerticalStrut(6));

        if (server.getDeployments().isEmpty()) {
            JLabel empty = new JLabel("Noch keine Deployments eingetragen");
            empty.setFont(new Font("Segoe UI", Font.ITALIC, 12));
            empty.setForeground(MUTED);
            empty.setAlignmentX(Component.LEFT_ALIGNMENT);
            content.add(empty);
        } else {
            JPanel tiles = new JPanel(new GridLayout(0, 2, 7, 7));
            tiles.setOpaque(false);
            tiles.setAlignmentX(Component.LEFT_ALIGNMENT);
            for (Deployment deployment : server.getDeployments()) tiles.add(deploymentTile(server, deployment));
            content.add(tiles);
        }
        card.add(content, BorderLayout.CENTER);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        actions.setOpaque(false);
        JButton open = button("Öffnen", true);
        JButton serverStatus = button("Details", false);
        JButton editUrl = button("Adressen", false);
        JButton delete = button("Löschen", false);
        JButton power = null;
        if (isLocalServer(server)) {
            power = button("Prüfen…", false);
            power.setEnabled(false);
            power.setToolTipText("JBoss auf diesem Rechner starten oder stoppen");
            power.addActionListener(e -> toggleLocalServer(server));
            powerButtons.put(server, power);
            updatePowerButton(server);
        }
        open.addActionListener(e -> openServer(server));
        serverStatus.addActionListener(e -> openServerDetails(server));
        editUrl.addActionListener(e -> editServerUrl(server));
        delete.addActionListener(e -> removeServer(server));
        actions.add(open);
        actions.add(serverStatus);
        actions.add(editUrl);
        actions.add(delete);
        if (power != null) actions.add(power);
        card.add(actions, BorderLayout.SOUTH);
        return card;
    }

    private JPanel deploymentTile(Server server, Deployment deployment) {
        JPanel tile = new JPanel(new BorderLayout(8, 5));
        tile.setOpaque(true);
        boolean failed = deployment.isLive() && "Failed".equalsIgnoreCase(deployment.getRuntimeStatus());
        Color tileLine = failed ? LINE : deployment.isDeployed() ? DEPLOYED_LINE : UNDEPLOYED_LINE;
        tile.setBorder(new CompoundBorder(new LineBorder(tileLine),
                new EmptyBorder(8, 9, 8, 9)));
        JLabel name = new JLabel("<html><div style='width:125px'><b>" + escape(deployment.getName()) + "</b></div></html>");
        name.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        name.setForeground(INK);
        JComponent status;
        if (deployment.isLive()) {
            JLabel liveStatus = new JLabel(deployment.getRuntimeStatus());
            liveStatus.setFont(new Font("Segoe UI", Font.BOLD, 10));
            liveStatus.setForeground(failed ? AMBER : deployment.isDeployed() ? GREEN : MUTED);
            liveStatus.setToolTipText("Status direkt vom JBoss-Management gelesen");
            status = liveStatus;
        } else {
            JComboBox<String> manualStatus = new JComboBox<>(new String[]{"Undeployed", "Deployed"});
            manualStatus.setSelectedItem(deployment.isDeployed() ? "Deployed" : "Undeployed");
            manualStatus.setFont(new Font("Segoe UI", Font.PLAIN, 11));
            manualStatus.setBackground(SURFACE);
            manualStatus.setForeground(INK);
            manualStatus.setBorder(new LineBorder(LINE));
            manualStatus.setToolTipText("Lokalen Deployment-Status auswählen");
            manualStatus.addActionListener(e -> {
                boolean deployed = "Deployed".equals(manualStatus.getSelectedItem());
                if (deployment.isDeployed() == deployed) return;
                deployment.setDeployed(deployed);
                deployment.setRuntimeStatus(deployed ? "Deployed" : "Undeployed");
                persist();
                refresh();
            });
            status = manualStatus;
        }
        Runnable updateColors = () -> {
            tile.setBackground(failed ? (darkMode ? new Color(57, 47, 31) : new Color(251, 247, 237))
                    : deployment.isDeployed() ? DEPLOYED_BG : UNDEPLOYED_BG);
            tile.setBorder(new CompoundBorder(new LineBorder(tileLine),
                    new EmptyBorder(8, 9, 8, 9)));
        };
        updateColors.run();
        tile.add(name, BorderLayout.CENTER);
        tile.add(status, BorderLayout.SOUTH);
        tile.setToolTipText(deployment.isLive() ? "Live aus JBoss synchronisiert"
                : "Lokale Notiz · Rechtsklick zum Umbenennen oder Entfernen");
        java.awt.event.MouseAdapter contextMenu = new java.awt.event.MouseAdapter() {
            private void showMenu(java.awt.event.MouseEvent e) {
                if (!e.isPopupTrigger() || deployment.isLive()) return;
                JPopupMenu menu = new JPopupMenu();
                JMenuItem rename = new JMenuItem("Umbenennen");
                rename.addActionListener(a -> renameDeployment(server, deployment));
                JMenuItem remove = new JMenuItem("Entfernen");
                remove.addActionListener(a -> removeDeployment(server, deployment));
                menu.add(rename);
                menu.add(remove);
                menu.show(e.getComponent(), e.getX(), e.getY());
            }
            @Override public void mousePressed(java.awt.event.MouseEvent e) { showMenu(e); }
            @Override public void mouseReleased(java.awt.event.MouseEvent e) { showMenu(e); }
        };
        if (!deployment.isLive()) {
            tile.addMouseListener(contextMenu);
            name.addMouseListener(contextMenu);
        }
        return tile;
    }

    private void applyPalette() {
        if (darkMode) {
            BG = new Color(19, 26, 34);
            SURFACE = new Color(29, 39, 49);
            INK = new Color(231, 238, 244);
            MUTED = new Color(163, 177, 190);
            BLUE = new Color(70, 145, 198);
            LINE = new Color(52, 67, 81);
            GREEN = new Color(103, 207, 151);
            AMBER = new Color(231, 190, 112);
            ICON_BG = new Color(37, 57, 72);
            DEPLOYED_BG = new Color(31, 54, 43);
            DEPLOYED_LINE = new Color(56, 93, 70);
            UNDEPLOYED_BG = new Color(57, 47, 31);
            UNDEPLOYED_LINE = new Color(94, 76, 46);
        } else {
            BG = new Color(244, 247, 250);
            SURFACE = Color.WHITE;
            INK = new Color(27, 43, 59);
            MUTED = new Color(110, 126, 141);
            BLUE = new Color(27, 105, 159);
            LINE = new Color(224, 231, 237);
            GREEN = new Color(30, 119, 82);
            AMBER = new Color(137, 101, 44);
            ICON_BG = new Color(231, 241, 248);
            DEPLOYED_BG = new Color(239, 249, 243);
            DEPLOYED_LINE = new Color(196, 228, 208);
            UNDEPLOYED_BG = new Color(251, 247, 237);
            UNDEPLOYED_LINE = new Color(237, 222, 181);
        }
        UIManager.put("OptionPane.background", SURFACE);
        UIManager.put("OptionPane.messageForeground", INK);
        UIManager.put("Panel.background", SURFACE);
        UIManager.put("Label.foreground", INK);
        UIManager.put("TextField.background", darkMode ? new Color(24, 33, 42) : Color.WHITE);
        UIManager.put("TextField.foreground", INK);
        UIManager.put("ComboBox.background", SURFACE);
        UIManager.put("ComboBox.foreground", INK);
        UIManager.put("Button.background", SURFACE);
        UIManager.put("Button.foreground", INK);
        UIManager.put("List.background", SURFACE);
        UIManager.put("List.foreground", INK);
        UIManager.put("PopupMenu.background", SURFACE);
        UIManager.put("PopupMenu.foreground", INK);
        UIManager.put("MenuItem.background", SURFACE);
        UIManager.put("MenuItem.foreground", INK);
    }

    private void setDarkMode(boolean enabled) {
        if (darkMode == enabled) return;
        darkMode = enabled;
        preferences.putBoolean("darkMode", darkMode);
        applyPalette();
        build();
        refresh();
        getContentPane().setBackground(BG);
        revalidate();
        repaint();
    }

    private void openServerDetails(Server server) {
        Availability state = availability.getOrDefault(server, Availability.CHECKING);
        ServerReachabilityMonitor.CheckResult result = healthResults.get(server);
        String liveText = switch (state) {
            case ONLINE -> result != null && result.httpStatus() != null ? "HTTP " + result.httpStatus() : "Erreichbar";
            case DEGRADED -> result != null && result.httpStatus() != null ? "HTTP " + result.httpStatus() : "HTTP/TLS prüfen";
            case OFFLINE -> "Nicht erreichbar";
            case STARTING -> "Wird gestartet";
            case STOPPING -> "Wird gestoppt";
            case CHECKING -> "Prüfung läuft";
        };
        ServerDetailsDialog dialog = new ServerDetailsDialog(this, server, liveText, darkMode,
                managementService, changed -> {
                    persist();
                    refresh();
                });
        dialog.setVisible(true);
    }

    private void showAbout() {
        String version = getClass().getPackage().getImplementationVersion();
        if (version == null || version.isBlank()) version = System.getProperty("jpackage.app-version", "Entwicklung");
        String home = System.getenv("JBOSS_HOME");
        boolean cliAvailable = home != null && !home.isBlank()
                && java.nio.file.Files.isRegularFile(Path.of(home, "bin", "jboss-cli.bat"));

        JDialog dialog = new JDialog(this, "Info · JBoss Desk", true);
        dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        JPanel content = new JPanel(new BorderLayout(0, 18));
        content.setBackground(BG);
        content.setBorder(new EmptyBorder(24, 26, 22, 26));

        JPanel heading = new JPanel();
        heading.setOpaque(false);
        heading.setLayout(new BoxLayout(heading, BoxLayout.Y_AXIS));
        JLabel product = new JLabel("JBoss Desk");
        product.setFont(new Font("Segoe UI", Font.BOLD, 24));
        product.setForeground(INK);
        JLabel intro = new JLabel("Verbindungen, Laufzeitinfos und lokale Diagnose");
        intro.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        intro.setForeground(MUTED);
        heading.add(product);
        heading.add(Box.createVerticalStrut(4));
        heading.add(intro);
        content.add(heading, BorderLayout.NORTH);

        JPanel facts = new JPanel(new GridLayout(0, 2, 10, 10));
        facts.setOpaque(false);
        addInfoFact(facts, "APP-VERSION", version);
        addInfoFact(facts, "JAVA-LAUFZEIT", System.getProperty("java.version"));
        addInfoFact(facts, "JBOSS_HOME", cliAvailable ? "CLI gefunden" : "Nicht konfiguriert / CLI fehlt");
        addInfoFact(facts, "SERVERLISTE", repositoryPath().toString());
        addInfoFact(facts, "LOKALE RUNTIME-DATEN", Path.of(System.getProperty("user.home"), ".jboss-desk", "runtime").toString());
        addInfoFact(facts, "DEPLOYMENTS", "Automatisch aus JBoss + lokale Notizen");
        content.add(facts, BorderLayout.CENTER);

        JPanel footer = new JPanel(new BorderLayout(12, 0));
        footer.setOpaque(false);
        JLabel note = new JLabel("Die Deployment-Kacheln werden nicht live mit dem Server synchronisiert.");
        note.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        note.setForeground(MUTED);
        footer.add(note, BorderLayout.CENTER);
        JButton close = button("Schließen", true);
        close.addActionListener(event -> dialog.dispose());
        footer.add(close, BorderLayout.EAST);
        content.add(footer, BorderLayout.SOUTH);

        dialog.setContentPane(content);
        dialog.setSize(690, 430);
        dialog.setMinimumSize(new Dimension(620, 390));
        dialog.setLocationRelativeTo(this);
        dialog.setVisible(true);
    }

    private Path repositoryPath() {
        return Path.of(System.getProperty("user.home"), ".jboss-desk", "servers.json");
    }

    private void addInfoFact(JPanel parent, String caption, String value) {
        JPanel card = new JPanel(new BorderLayout(0, 7));
        card.setBackground(SURFACE);
        card.setBorder(new CompoundBorder(new LineBorder(LINE), new EmptyBorder(11, 13, 11, 13)));
        JLabel title = new JLabel(caption);
        title.setFont(new Font("Segoe UI", Font.BOLD, 9));
        title.setForeground(MUTED);
        JLabel detail = new JLabel("<html><div style='width:250px'>" + escape(value) + "</div></html>");
        detail.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        detail.setForeground(INK);
        detail.setToolTipText(value);
        card.add(title, BorderLayout.NORTH);
        card.add(detail, BorderLayout.CENTER);
        parent.add(card);
    }

    private final class ThemeToggle extends JToggleButton {
        private ThemeToggle(boolean selected) {
            setSelected(selected);
            setUI(new BasicButtonUI());
            setPreferredSize(new Dimension(48, 28));
            setMinimumSize(new Dimension(48, 28));
            setMaximumSize(new Dimension(48, 28));
            setBorderPainted(false);
            setFocusPainted(false);
            setContentAreaFilled(false);
            setOpaque(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        }

        @Override protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int trackWidth = getWidth() - 4;
            int trackHeight = getHeight() - 6;
            int trackX = 2;
            int trackY = 3;
            g.setColor(isSelected() ? BLUE : LINE);
            g.fillRoundRect(trackX, trackY, trackWidth, trackHeight, trackHeight, trackHeight);
            int knobSize = trackHeight - 4;
            int knobX = isSelected() ? trackX + trackWidth - knobSize - 2 : trackX + 2;
            g.setColor(isEnabled() ? Color.WHITE : MUTED);
            g.fillOval(knobX, trackY + 2, knobSize, knobSize);
            g.dispose();
        }
    }

    private Color statusBackground(String status) {
        if (status.equals("In Verwendung")) return darkMode ? new Color(31, 54, 43) : new Color(230, 246, 238);
        if (status.equals("Alt")) return darkMode ? new Color(57, 47, 31) : new Color(250, 243, 226);
        return darkMode ? new Color(43, 53, 63) : new Color(239, 242, 245);
    }

    private boolean isLocalServer(Server server) {
        return localServerCache.computeIfAbsent(server, localServerController::isLocal);
    }

    private void onReachabilityChanged(Server server, ServerReachabilityMonitor.CheckResult result) {
        SwingUtilities.invokeLater(() -> {
            if (!servers.contains(server)) return;
            Boolean expected = pendingPowerState.get(server);
            Long deadline = pendingPowerDeadline.get(server);
            if (expected != null && deadline != null) {
                if (result.reachable() == expected || System.nanoTime() >= deadline) {
                    pendingPowerState.remove(server);
                    pendingPowerDeadline.remove(server);
                } else {
                    availability.put(server, expected ? Availability.STARTING : Availability.STOPPING);
                    updateAvailabilityBadge(server);
                    updatePowerButton(server);
                    return;
                }
            }
            availability.put(server, !result.reachable() ? Availability.OFFLINE
                    : result.healthy() ? Availability.ONLINE : Availability.DEGRADED);
            healthResults.put(server, result);
            updateAvailabilityBadge(server);
            updatePowerButton(server);
        });
    }

    private void onDeploymentsChanged(Server server, ServerDeploymentMonitor.SyncResult syncResult) {
        SwingUtilities.invokeLater(() -> {
            if (!servers.contains(server)) return;
            if (syncResult.deployments() == null) {
                String previousError = server.getDeploymentsSyncError();
                server.setDeploymentsSyncError(syncResult.error());
                if (!syncResult.error().equals(previousError)) refresh();
                return;
            }
            boolean hadError = !server.getDeploymentsSyncError().isBlank();
            boolean changed = server.replaceLiveDeployments(syncResult.deployments());
            if (changed || hadError) {
                persist();
                refresh();
            }
        });
    }

    private void updateAvailabilityBadge(Server server) {
        JLabel badge = availabilityBadges.get(server);
        if (badge == null) return;
        Availability state = availability.getOrDefault(server, Availability.CHECKING);
        String text = switch (state) {
            case CHECKING -> "  Prüft…  ";
            case ONLINE -> {
                ServerReachabilityMonitor.CheckResult result = healthResults.get(server);
                yield result != null && result.httpStatus() != null ? "  LIVE · " + result.httpStatus() + "  " : "  LIVE  ";
            }
            case DEGRADED -> {
                ServerReachabilityMonitor.CheckResult result = healthResults.get(server);
                yield result != null && result.httpStatus() != null ? "  HTTP " + result.httpStatus() + "  " : "  LIVE · PRÜFEN  ";
            }
            case OFFLINE -> "  OFFLINE  ";
            case STARTING -> "  STARTET…  ";
            case STOPPING -> "  STOPPT…  ";
        };
        badge.setText(text);
        badge.setForeground(switch (state) {
            case ONLINE -> GREEN;
            case DEGRADED -> AMBER;
            case STARTING -> BLUE;
            case STOPPING, OFFLINE -> AMBER;
            case CHECKING -> MUTED;
        });
        badge.setBackground(switch (state) {
            case ONLINE -> darkMode ? new Color(31, 54, 43) : new Color(230, 246, 238);
            case DEGRADED -> darkMode ? new Color(57, 47, 31) : new Color(250, 243, 226);
            case STARTING -> darkMode ? new Color(37, 57, 72) : new Color(231, 241, 248);
            case STOPPING, OFFLINE -> darkMode ? new Color(57, 47, 31) : new Color(250, 243, 226);
            case CHECKING -> statusBackground("Nicht markiert");
        });
        ServerReachabilityMonitor.CheckResult result = healthResults.get(server);
        badge.setToolTipText(result == null ? null : "Antwortzeit: " + result.responseMillis() + " ms"
                + (result.detail().isBlank() ? "" : " · " + result.detail()));
    }

    private void updatePowerButton(Server server) {
        JButton power = powerButtons.get(server);
        if (power == null) return;
        Availability state = availability.getOrDefault(server, Availability.CHECKING);
        power.setText(switch (state) {
            case ONLINE, DEGRADED -> "Stoppen";
            case OFFLINE -> "Starten";
            case STARTING -> "Startet…";
            case STOPPING -> "Stoppt…";
            case CHECKING -> "Prüfen…";
        });
        power.setEnabled(state == Availability.ONLINE || state == Availability.DEGRADED || state == Availability.OFFLINE);
        power.setToolTipText(state == Availability.OFFLINE
                ? "JBoss über JBOSS_HOME auf diesem Rechner starten"
                : "JBoss auf diesem Rechner über die Management-CLI stoppen");
    }

    private void toggleLocalServer(Server server) {
        Availability state = availability.getOrDefault(server, Availability.CHECKING);
        boolean start = state == Availability.OFFLINE;
        if (!start && state != Availability.ONLINE && state != Availability.DEGRADED) return;
        if (!start && JOptionPane.showConfirmDialog(this,
                "Den lokalen JBoss-Server „" + server.getName() + "“ wirklich stoppen?",
                "JBoss stoppen", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) return;
        try {
            if (start) localServerController.start(server); else localServerController.stop(server);
            boolean expected = start;
            pendingPowerState.put(server, expected);
            Duration startupTimeout = Duration.ofMinutes(3);
            pendingPowerDeadline.put(server, System.nanoTime() + startupTimeout.toNanos());
            availability.put(server, start ? Availability.STARTING : Availability.STOPPING);
            updateAvailabilityBadge(server);
            updatePowerButton(server);
            reachabilityMonitor.watchFor(server, expected, startupTimeout);
        } catch (IOException | IllegalArgumentException ex) {
            JOptionPane.showMessageDialog(this, ex.getMessage(), "JBoss konnte nicht gesteuert werden", JOptionPane.ERROR_MESSAGE);
            reachabilityMonitor.checkNow(server);
        }
    }

    private String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private void addServer() {
        JTextField name = new JTextField();
        JTextField url = new JTextField("http://localhost:8080");
        JTextField managementUrl = new JTextField("http://localhost:9990");
        Object[] fields = {"Servername", name, "Anwendungs-URL (Browser/HTTP, z. B. http://localhost:8080)", url,
                "Management-URL (JBoss CLI, z. B. http://localhost:9990)", managementUrl};
        if (JOptionPane.showConfirmDialog(this, fields, "Server hinzufügen", JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        String serverName = name.getText().trim(), serverUrl = url.getText().trim();
        String serverManagementUrl = managementUrl.getText().trim();
        if (serverName.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Bitte einen Servernamen eintragen.");
            return;
        }
        if (!Server.isValidUrl(serverUrl)) {
            JOptionPane.showMessageDialog(this,
                    "Bitte eine gültige Anwendungs-URL eintragen, zum Beispiel http://localhost:8080.",
                    "Ungültige URL", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (!Server.isValidUrl(serverManagementUrl)) {
            JOptionPane.showMessageDialog(this,
                    "Bitte eine gültige Management-URL eintragen, zum Beispiel http://localhost:9990.",
                    "Ungültige URL", JOptionPane.WARNING_MESSAGE);
            return;
        }
        servers.add(new Server(serverName, serverUrl, serverManagementUrl, "Nicht markiert", ""));
        persist();
        refresh();
        reachabilityMonitor.checkNow(servers.get(servers.size() - 1));
    }

    private void editServerUrl(Server server) {
        JTextField url = new JTextField(server.getUrl(), 32);
        JTextField managementUrl = new JTextField(server.getManagementUrl(), 32);
        Object[] fields = {"Anwendungs-URL", url, "Management-URL", managementUrl};
        if (JOptionPane.showConfirmDialog(this, fields, "Adressen ändern · " + server.getName(),
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        String value = url.getText().trim();
        String managementValue = managementUrl.getText().trim();
        if (!Server.isValidUrl(value)) {
            JOptionPane.showMessageDialog(this, "Bitte eine gültige Anwendungs-URL eintragen, zum Beispiel http://localhost:8080.",
                    "Ungültige URL", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (!Server.isValidUrl(managementValue)) {
            JOptionPane.showMessageDialog(this, "Bitte eine gültige Management-URL eintragen, zum Beispiel http://localhost:9990.",
                    "Ungültige URL", JOptionPane.WARNING_MESSAGE);
            return;
        }
        server.setUrl(value);
        server.setManagementUrl(managementValue);
        localServerCache.remove(server);
        healthResults.remove(server);
        persist();
        refresh();
        reachabilityMonitor.checkNow(server);
    }

    private void removeServer(Server server) {
        int answer = JOptionPane.showConfirmDialog(this,
                "Server „" + server.getName() + "“ und seine gespeicherten Deployment-Kacheln löschen?",
                "Server löschen", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (answer != JOptionPane.YES_OPTION) return;
        servers.remove(server);
        localServerCache.remove(server);
        availability.remove(server);
        healthResults.remove(server);
        pendingPowerState.remove(server);
        pendingPowerDeadline.remove(server);
        persist();
        refresh();
    }

    private void addDeployment(Server server) {
        JTextField name = new JTextField();
        Object[] fields = {"Deployment-Name (z. B. meine-app.war)", name};
        if (JOptionPane.showConfirmDialog(this, fields, "Deployment hinzufügen · " + server.getName(),
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        String deploymentName = name.getText().trim();
        if (deploymentName.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Bitte einen Deployment-Namen eintragen.");
            return;
        }
        server.getDeployments().add(new Deployment(deploymentName, false));
        persist();
        refresh();
    }

    private void renameDeployment(Server server, Deployment deployment) {
        String value = JOptionPane.showInputDialog(this, "Deployment-Name:", deployment.getName());
        if (value == null || value.isBlank()) return;
        deployment.setName(value.trim());
        persist();
        refresh();
    }

    private void removeDeployment(Server server, Deployment deployment) {
        int answer = JOptionPane.showConfirmDialog(this, "„" + deployment.getName() + "“ entfernen?", "Deployment entfernen",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (answer == JOptionPane.OK_OPTION) {
            server.getDeployments().remove(deployment);
            persist();
            refresh();
        }
    }

    private void changeServerStatus(Server server) {
        String[] choices = {"Nicht markiert", "In Verwendung", "Alt"};
        String value = (String) JOptionPane.showInputDialog(this, "Status für „" + server.getName() + "“", "Serverstatus",
                JOptionPane.PLAIN_MESSAGE, null, choices, server.getStatus());
        if (value != null) {
            server.setStatus(value);
            persist();
            refresh();
        }
    }

    private void openServer(Server server) {
        try {
            cliLauncher.open(server);
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this, "PowerShell-Fenster konnte nicht geöffnet werden: " + ex.getMessage());
            return;
        }
        try {
            if (!Desktop.isDesktopSupported()) throw new UnsupportedOperationException("Windows-Desktop-Integration ist nicht verfügbar.");
            Desktop.getDesktop().browse(URI.create(server.getUrl()));
        } catch (Exception ex) {
            Object[] options = {"URL kopieren", "OK"};
            int choice = JOptionPane.showOptionDialog(this,
                    "PowerShell wurde geöffnet, aber die URL konnte nicht im Browser geöffnet werden:\n" + ex.getMessage()
                            + "\n\nAnwendungs-URL: " + server.getUrl(),
                    "Browser konnte nicht geöffnet werden", JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE,
                    null, options, options[0]);
            if (choice == 0) Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(server.getUrl()), null);
        }
    }

    private void persist() {
        try {
            repository.save(servers);
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this, "Speichern fehlgeschlagen: " + ex.getMessage());
        }
    }

    private void showError(String message) {
        JOptionPane.showMessageDialog(this, message, "JBoss Desk", JOptionPane.ERROR_MESSAGE);
    }
}
