package de.serverboard.ui;

import de.serverboard.model.Server;
import de.serverboard.service.JbossManagementService;

import javax.swing.*;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.plaf.basic.BasicButtonUI;
import javax.swing.plaf.basic.BasicScrollBarUI;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.function.Consumer;

/** Detailed connection, runtime information, and recent server log lines. */
public final class ServerDetailsDialog extends JDialog {
    private final Server server;
    private final boolean darkMode;
    private final JbossManagementService management;
    private final Consumer<Server> onServerChanged;
    private final Color bg, surface, raised, ink, muted, line, accent, green, warning;
    private final CardLayout pageLayout = new CardLayout();
    private final JPanel pages = new JPanel(pageLayout);
    private final Map<String, JLabel> values = new LinkedHashMap<>();
    private final JLabel managementStatus = new JLabel("Management-CLI wird abgefragt …");
    private final JLabel refreshedAt = new JLabel(" ");
    private final JLabel productTitle = new JLabel("JBoss-Produkt wird geladen");
    private final JLabel productVersion = new JLabel("—");
    private final JLabel productMeta = new JLabel(" ");
    private final JLabel logStatus = new JLabel(" ");
    private final JTextArea logs = new JTextArea();
    private final JTextField logSearch = new JTextField(22);
    private final JCheckBox autoRefresh = new JCheckBox("Automatisch · 10 s");
    private final Timer logTimer;
    private String fullLog = "";
    private boolean logLoading;
    private JToggleButton infoNav;
    private JToggleButton logsNav;

    public ServerDetailsDialog(JFrame owner, Server server, String reachability, boolean darkMode,
                               JbossManagementService management, Consumer<Server> onServerChanged) {
        super(owner, "Serverdetails · " + server.getName(), ModalityType.MODELESS);
        this.server = server;
        this.darkMode = darkMode;
        this.management = management;
        this.onServerChanged = onServerChanged;
        bg = darkMode ? new Color(14, 20, 28) : new Color(244, 247, 250);
        surface = darkMode ? new Color(24, 33, 43) : Color.WHITE;
        raised = darkMode ? new Color(31, 42, 54) : new Color(249, 251, 253);
        ink = darkMode ? new Color(233, 239, 245) : new Color(27, 43, 59);
        muted = darkMode ? new Color(155, 171, 186) : new Color(105, 121, 137);
        line = darkMode ? new Color(49, 64, 79) : new Color(222, 230, 237);
        accent = darkMode ? new Color(85, 164, 213) : new Color(27, 105, 159);
        green = darkMode ? new Color(109, 211, 159) : new Color(31, 128, 88);
        warning = darkMode ? new Color(235, 190, 115) : new Color(151, 105, 35);
        logTimer = new Timer(10_000, event -> refreshLogs());

        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setMinimumSize(new Dimension(860, 620));
        setSize(1000, 740);
        setLocationRelativeTo(owner);
        build(reachability);
        refreshInfo();
        refreshDeployments();
        refreshLogs();
    }

    private void build(String reachability) {
        JPanel root = new JPanel(new BorderLayout(0, 0));
        root.setBorder(new EmptyBorder(22, 24, 20, 24));
        root.setBackground(bg);
        setContentPane(root);

        JPanel top = new JPanel();
        top.setOpaque(false);
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        top.add(buildHeading(reachability));
        top.add(Box.createVerticalStrut(18));
        top.add(buildNavigation());
        top.add(Box.createVerticalStrut(16));
        root.add(top, BorderLayout.NORTH);

        pages.setOpaque(false);
        pages.add(buildOverview(reachability), "overview");
        pages.add(buildLogsPage(), "logs");
        root.add(pages, BorderLayout.CENTER);

        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosed(java.awt.event.WindowEvent event) { logTimer.stop(); }
        });
    }

    private JPanel buildHeading(String reachability) {
        JPanel header = new JPanel(new BorderLayout(18, 0));
        header.setOpaque(false);
        JPanel titleStack = new JPanel();
        titleStack.setOpaque(false);
        titleStack.setLayout(new BoxLayout(titleStack, BoxLayout.Y_AXIS));
        JLabel eyebrow = new JLabel("SERVERDETAILS");
        eyebrow.setFont(new Font("Segoe UI", Font.BOLD, 10));
        eyebrow.setForeground(accent);
        JLabel name = new JLabel(server.getName());
        name.setFont(new Font("Segoe UI", Font.BOLD, 25));
        name.setForeground(ink);
        JLabel endpoint = new JLabel("App · " + server.getUrl());
        endpoint.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        endpoint.setForeground(muted);
        titleStack.add(eyebrow);
        titleStack.add(Box.createVerticalStrut(3));
        titleStack.add(name);
        titleStack.add(Box.createVerticalStrut(3));
        titleStack.add(endpoint);
        header.add(titleStack, BorderLayout.CENTER);

        JPanel status = new JPanel(new GridLayout(2, 1, 0, 3));
        status.setOpaque(true);
        status.setBackground(surface);
        status.setBorder(BorderFactory.createCompoundBorder(new LineBorder(line), new EmptyBorder(9, 12, 9, 12)));
        JLabel live = new JLabel("●  " + reachability.toUpperCase(Locale.ROOT));
        live.setFont(new Font("Segoe UI", Font.BOLD, 10));
        live.setForeground(reachability.startsWith("HTTP 2") || reachability.equals("Erreichbar") ? green : warning);
        managementStatus.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        managementStatus.setForeground(muted);
        status.add(live);
        status.add(managementStatus);
        header.add(status, BorderLayout.EAST);
        return header;
    }

    private JPanel buildNavigation() {
        JPanel navigation = new JPanel(new FlowLayout(FlowLayout.LEFT, 7, 0));
        navigation.setOpaque(false);
        infoNav = navigationButton("Übersicht", true);
        logsNav = navigationButton("Logs", false);
        infoNav.addActionListener(event -> showPage("overview"));
        logsNav.addActionListener(event -> showPage("logs"));
        navigation.add(infoNav);
        navigation.add(logsNav);
        JPanel rule = new JPanel(new BorderLayout());
        rule.setOpaque(false);
        rule.add(navigation, BorderLayout.WEST);
        JSeparator separator = new JSeparator();
        separator.setForeground(line);
        separator.setBackground(line);
        rule.add(separator, BorderLayout.SOUTH);
        return rule;
    }

    private JPanel buildOverview(String reachability) {
        JPanel body = new OverviewColumn();
        body.setOpaque(false);
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));

        JPanel product = new JPanel(new BorderLayout(16, 0));
        product.setBackground(surface);
        product.setBorder(BorderFactory.createCompoundBorder(new LineBorder(line), new EmptyBorder(18, 20, 18, 20)));
        JPanel productText = new JPanel();
        productText.setOpaque(false);
        productText.setLayout(new BoxLayout(productText, BoxLayout.Y_AXIS));
        JLabel productEyebrow = new JLabel("INSTALLATION");
        productEyebrow.setFont(new Font("Segoe UI", Font.BOLD, 10));
        productEyebrow.setForeground(muted);
        productTitle.setFont(new Font("Segoe UI", Font.BOLD, 15));
        productTitle.setForeground(ink);
        productVersion.setFont(new Font("Segoe UI", Font.BOLD, 27));
        productVersion.setForeground(accent);
        productMeta.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        productMeta.setForeground(muted);
        productText.add(productEyebrow);
        productText.add(Box.createVerticalStrut(5));
        productText.add(productTitle);
        productText.add(Box.createVerticalStrut(2));
        productText.add(productVersion);
        productText.add(Box.createVerticalStrut(3));
        productText.add(productMeta);
        product.add(productText, BorderLayout.CENTER);
        JButton refresh = actionButton("Aktualisieren", true);
        refresh.addActionListener(event -> { refreshInfo(); refreshDeployments(); });
        JPanel refreshHolder = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        refreshHolder.setOpaque(false);
        refreshHolder.add(refresh);
        product.add(refreshHolder, BorderLayout.EAST);
        product.setAlignmentX(Component.LEFT_ALIGNMENT);
        product.setMaximumSize(new Dimension(Integer.MAX_VALUE, (int) product.getPreferredSize().getHeight()));
        body.add(product);
        body.add(Box.createVerticalStrut(12));

        JPanel grid = new JPanel(new GridLayout(0, 3, 10, 10));
        grid.setOpaque(false);
        addMetric(grid, "SERVERSTATUS", "server-state", "Wird geladen …");
        addMetric(grid, "STARTMODUS", "launch-type", "Wird geladen …");
        addMetric(grid, "LAUFZEITMODUS", "running-mode", "Wird geladen …");
        addMetric(grid, "HOST", "host-name", "Wird geladen …");
        addMetric(grid, "JAVA", "java-version", "Wird geladen …");
        addMetric(grid, "PROZESSART", "process-type", "Wird geladen …");
        addMetric(grid, "UPDATE-KANÄLE", "channel-versions", "Wird geladen …");
        addMetric(grid, "RELEASE", "release-version", "Wird geladen …");
        addMetric(grid, "ANWENDUNGS-ENDPUNKT", "application-endpoint", server.getUrl());
        addMetric(grid, "MANAGEMENT-ENDPUNKT", "endpoint", server.getManagementUrl());
        grid.setAlignmentX(Component.LEFT_ALIGNMENT);
        grid.setMaximumSize(new Dimension(Integer.MAX_VALUE, (int) grid.getPreferredSize().getHeight()));
        body.add(grid);
        body.add(Box.createVerticalStrut(12));

        JPanel preferences = new JPanel(new BorderLayout(12, 0));
        preferences.setBackground(surface);
        preferences.setBorder(BorderFactory.createCompoundBorder(new LineBorder(line), new EmptyBorder(12, 15, 12, 15)));
        JPanel left = new JPanel();
        left.setOpaque(false);
        left.setLayout(new BoxLayout(left, BoxLayout.Y_AXIS));
        JLabel tagTitle = new JLabel("Meine Markierung");
        tagTitle.setFont(new Font("Segoe UI", Font.BOLD, 12));
        tagTitle.setForeground(ink);
        JLabel tagHint = new JLabel("Nur für diese Serverliste");
        tagHint.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        tagHint.setForeground(muted);
        left.add(tagTitle);
        left.add(Box.createVerticalStrut(3));
        left.add(tagHint);
        preferences.add(left, BorderLayout.CENTER);
        JComboBox<String> usage = new JComboBox<>(new String[]{"Nicht markiert", "In Verwendung", "Alt"});
        usage.setSelectedItem(server.getStatus());
        usage.setBackground(raised);
        usage.setForeground(ink);
        usage.setBorder(new LineBorder(line));
        usage.addActionListener(event -> {
            String selected = (String) usage.getSelectedItem();
            if (selected == null || selected.equals(server.getStatus())) return;
            server.setStatus(selected);
            onServerChanged.accept(server);
        });
        preferences.add(usage, BorderLayout.EAST);
        preferences.setAlignmentX(Component.LEFT_ALIGNMENT);
        preferences.setMaximumSize(new Dimension(Integer.MAX_VALUE, (int) preferences.getPreferredSize().getHeight()));
        body.add(preferences);

        JScrollPane pane = new JScrollPane(body);
        styleScrollPane(pane);
        pane.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        return wrapPane(pane);
    }

    private JPanel wrapPane(JScrollPane pane) {
        JPanel wrapper = new JPanel(new BorderLayout());
        wrapper.setOpaque(false);
        wrapper.add(pane, BorderLayout.CENTER);
        return wrapper;
    }

    private final class OverviewColumn extends JPanel implements Scrollable {
        private OverviewColumn() { super(); }
        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) { return 24; }
        @Override public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
            return Math.max(24, visibleRect.height - 24);
        }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }

    private void addMetric(JPanel grid, String label, String key, String initial) {
        JPanel card = new JPanel(new BorderLayout(0, 9));
        card.setBackground(surface);
        card.setBorder(BorderFactory.createCompoundBorder(new LineBorder(line), new EmptyBorder(12, 14, 13, 14)));
        JLabel caption = new JLabel(label);
        caption.setFont(new Font("Segoe UI", Font.BOLD, 9));
        caption.setForeground(muted);
        JLabel value = new JLabel();
        value.setName("metric-value");
        value.setText(formatValueLabel(initial));
        value.setFont(new Font("Segoe UI", Font.BOLD, 13));
        value.setForeground(ink);
        value.setVerticalAlignment(SwingConstants.TOP);
        values.put(key, value);
        card.add(caption, BorderLayout.NORTH);
        card.add(value, BorderLayout.CENTER);
        grid.add(card);
    }

    private JPanel buildLogsPage() {
        JPanel page = new JPanel(new BorderLayout(0, 11));
        page.setOpaque(false);
        JPanel toolbar = new JPanel(new BorderLayout(10, 0));
        toolbar.setOpaque(false);
        JPanel searchWrap = new JPanel(new BorderLayout(8, 0));
        searchWrap.setOpaque(false);
        JLabel searchIcon = new JLabel("LOG FILTER");
        searchIcon.setFont(new Font("Segoe UI", Font.BOLD, 9));
        searchIcon.setForeground(muted);
        searchWrap.add(searchIcon, BorderLayout.WEST);
        logSearch.setToolTipText("Logzeilen filtern");
        logSearch.setBackground(surface);
        logSearch.setForeground(ink);
        logSearch.setCaretColor(ink);
        logSearch.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        logSearch.setBorder(BorderFactory.createCompoundBorder(new LineBorder(line), new EmptyBorder(8, 10, 8, 10)));
        logSearch.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent event) { filterLogs(); }
            @Override public void removeUpdate(DocumentEvent event) { filterLogs(); }
            @Override public void changedUpdate(DocumentEvent event) { filterLogs(); }
        });
        searchWrap.add(logSearch, BorderLayout.CENTER);
        toolbar.add(searchWrap, BorderLayout.CENTER);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 7, 0));
        actions.setOpaque(false);
        JButton reload = actionButton("Aktualisieren", true);
        reload.addActionListener(event -> refreshLogs());
        actions.add(reload);
        JButton copy = actionButton("Kopieren", false);
        copy.addActionListener(event -> Toolkit.getDefaultToolkit().getSystemClipboard()
                .setContents(new StringSelection(logs.getText()), null));
        actions.add(copy);
        toolbar.add(actions, BorderLayout.EAST);
        page.add(toolbar, BorderLayout.NORTH);

        JPanel logCard = new JPanel(new BorderLayout(0, 7));
        logCard.setBackground(surface);
        logCard.setBorder(BorderFactory.createCompoundBorder(new LineBorder(line), new EmptyBorder(10, 11, 9, 11)));
        JPanel logHeader = new JPanel(new BorderLayout());
        logHeader.setOpaque(false);
        JLabel fileName = new JLabel("server.log  ·  letzte 500 Zeilen");
        fileName.setFont(new Font("Segoe UI", Font.BOLD, 10));
        fileName.setForeground(muted);
        autoRefresh.setOpaque(false);
        autoRefresh.setForeground(muted);
        autoRefresh.setFont(new Font("Segoe UI", Font.PLAIN, 10));
        autoRefresh.addActionListener(event -> {
            if (autoRefresh.isSelected() && logsNav.isSelected()) {
                refreshLogs();
                logTimer.start();
            } else logTimer.stop();
        });
        logHeader.add(fileName, BorderLayout.WEST);
        logHeader.add(autoRefresh, BorderLayout.EAST);
        logCard.add(logHeader, BorderLayout.NORTH);

        logs.setEditable(false);
        logs.setLineWrap(false);
        logs.setFont(new Font("Consolas", Font.PLAIN, 12));
        logs.setBackground(darkMode ? new Color(16, 23, 31) : new Color(248, 250, 252));
        logs.setForeground(darkMode ? new Color(211, 222, 231) : new Color(48, 62, 76));
        logs.setCaretColor(accent);
        logs.setSelectionColor(darkMode ? new Color(45, 80, 105) : new Color(196, 224, 242));
        logs.setSelectedTextColor(ink);
        logs.setBorder(new EmptyBorder(12, 12, 12, 12));
        JScrollPane logScroll = new JScrollPane(logs);
        styleScrollPane(logScroll);
        logCard.add(logScroll, BorderLayout.CENTER);
        logStatus.setFont(new Font("Segoe UI", Font.PLAIN, 10));
        logStatus.setForeground(muted);
        logCard.add(logStatus, BorderLayout.SOUTH);
        page.add(logCard, BorderLayout.CENTER);
        return page;
    }

    private void showPage(String key) {
        boolean logPage = key.equals("logs");
        infoNav.setSelected(!logPage);
        logsNav.setSelected(logPage);
        styleNavigation(infoNav, !logPage);
        styleNavigation(logsNav, logPage);
        pageLayout.show(pages, key);
        if (logPage && autoRefresh.isSelected()) logTimer.start();
        else logTimer.stop();
    }

    private JToggleButton navigationButton(String text, boolean selected) {
        JToggleButton button = new JToggleButton(text, selected);
        button.setUI(new BasicButtonUI());
        button.setFont(new Font("Segoe UI", Font.BOLD, 12));
        button.setFocusPainted(false);
        button.setOpaque(true);
        button.setContentAreaFilled(true);
        button.setBorderPainted(true);
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        button.setBorder(new EmptyBorder(8, 13, 8, 13));
        styleNavigation(button, selected);
        return button;
    }

    private void styleNavigation(JToggleButton button, boolean selected) {
        button.setBackground(selected ? accent : raised);
        button.setForeground(selected ? Color.WHITE : muted);
        button.setBorder(BorderFactory.createCompoundBorder(new LineBorder(selected ? accent : line),
                new EmptyBorder(7, 12, 7, 12)));
    }

    private JButton actionButton(String text, boolean primary) {
        JButton button = new JButton(text);
        button.setUI(new BasicButtonUI());
        button.setFont(new Font("Segoe UI", Font.BOLD, 11));
        button.setFocusPainted(false);
        button.setOpaque(true);
        button.setContentAreaFilled(true);
        button.setBorderPainted(true);
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        button.setBackground(primary ? accent : raised);
        button.setForeground(primary ? Color.WHITE : ink);
        button.setBorder(new CompoundBorder(new LineBorder(primary ? accent : line), new EmptyBorder(7, 10, 7, 10)));
        return button;
    }

    private void styleScrollPane(JScrollPane pane) {
        pane.setBorder(new LineBorder(line));
        pane.setBackground(surface);
        pane.getViewport().setBackground(surface);
        pane.getViewport().setOpaque(true);
        pane.setOpaque(false);
        pane.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        pane.getVerticalScrollBar().setUnitIncrement(18);
        pane.getVerticalScrollBar().setPreferredSize(new Dimension(8, 0));
        pane.getVerticalScrollBar().setUI(new BasicScrollBarUI() {
            @Override protected void configureScrollBarColors() {
                thumbColor = darkMode ? new Color(77, 95, 111) : new Color(183, 197, 209);
                trackColor = surface;
            }
            @Override protected JButton createDecreaseButton(int orientation) { return zeroButton(); }
            @Override protected JButton createIncreaseButton(int orientation) { return zeroButton(); }
            private JButton zeroButton() {
                JButton button = new JButton();
                button.setPreferredSize(new Dimension(0, 0));
                button.setMinimumSize(new Dimension(0, 0));
                button.setMaximumSize(new Dimension(0, 0));
                return button;
            }
            @Override protected void paintTrack(Graphics graphics, JComponent component, Rectangle bounds) {
                graphics.setColor(surface);
                graphics.fillRect(bounds.x, bounds.y, bounds.width, bounds.height);
            }
            @Override protected void paintThumb(Graphics graphics, JComponent component, Rectangle bounds) {
                if (bounds.isEmpty() || !scrollbar.isEnabled()) return;
                Graphics2D g = (Graphics2D) graphics.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(isDragging ? accent : thumbColor);
                g.fillRoundRect(bounds.x + 2, bounds.y + 2, Math.max(3, bounds.width - 4),
                        Math.max(8, bounds.height - 4), 8, 8);
                g.dispose();
            }
        });
    }

    private void refreshInfo() {
        managementStatus.setText("Management-CLI wird abgefragt …");
        new SwingWorker<JbossManagementService.ServerInfo, Void>() {
            @Override protected JbossManagementService.ServerInfo doInBackground() throws Exception {
                return management.readServerInfo(server);
            }
            @Override protected void done() {
                try {
                    JbossManagementService.ServerInfo info = get();
                    setMetric("server-state", info.serverState());
                    setMetric("launch-type", info.launchType());
                    setMetric("running-mode", info.runningMode());
                    setMetric("host-name", info.hostName());
                    setMetric("java-version", info.javaVersion());
                    setMetric("process-type", info.processType());
                    setMetric("channel-versions", info.channelVersions());
                    setMetric("release-version", info.releaseVersion());
                    productTitle.setText(info.productName());
                    productVersion.setText(info.productVersion());
                    productMeta.setText("Management-Antwort · " + info.responseMillis() + " ms");
                    productMeta.setToolTipText(null);
                    managementStatus.setText("Management verbunden");
                    refreshedAt.setText("Aktualisiert " + java.time.LocalTime.now().withNano(0));
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() == null ? ex : ex.getCause();
                    String message = shortMessage(cause.getMessage());
                    managementStatus.setText("Management nicht verfügbar");
                    managementStatus.setToolTipText(message);
                    productTitle.setText("Keine Managementdaten");
                    productVersion.setText("—");
                    productMeta.setText("Managementzugriff oder Berechtigung prüfen");
                    productMeta.setToolTipText(message);
                    values.keySet().forEach(key -> setMetric(key, "Nicht verfügbar"));
                }
            }
        }.execute();
    }

    private void refreshDeployments() {
        new SwingWorker<List<de.serverboard.model.Deployment>, Void>() {
            @Override protected List<de.serverboard.model.Deployment> doInBackground() throws Exception {
                return management.readDeployments(server);
            }
            @Override protected void done() {
                try {
                    if (server.replaceLiveDeployments(get())) onServerChanged.accept(server);
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() == null ? ex : ex.getCause();
                    managementStatus.setToolTipText("Deployment-Abfrage: " + shortMessage(cause.getMessage()));
                }
            }
        }.execute();
    }

    private void refreshLogs() {
        if (logLoading) return;
        logLoading = true;
        logStatus.setText("Log wird geladen …");
        new SwingWorker<String, Void>() {
            @Override protected String doInBackground() throws Exception { return management.readLogTail(server, 500); }
            @Override protected void done() {
                logLoading = false;
                try {
                    fullLog = get();
                    logStatus.setText("Letzte Aktualisierung " + java.time.LocalTime.now().withNano(0));
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() == null ? ex : ex.getCause();
                    fullLog = "Logs konnten nicht geladen werden: " + shortMessage(cause.getMessage());
                    logStatus.setText("Logzugriff nicht verfügbar");
                }
                filterLogs();
            }
        }.execute();
    }

    private void filterLogs() {
        String query = logSearch.getText().trim().toLowerCase(Locale.ROOT);
        if (query.isEmpty()) logs.setText(fullLog);
        else logs.setText(fullLog.lines().filter(line -> line.toLowerCase(Locale.ROOT).contains(query))
                .reduce((first, next) -> first + System.lineSeparator() + next).orElse("Keine passenden Logzeilen."));
        logs.setCaretPosition(logs.getDocument().getLength());
    }

    private void setMetric(String key, String value) {
        JLabel label = values.get(key);
        if (label != null) label.setText(formatValueLabel(value));
    }

    private String formatValueLabel(String value) {
        return "<html><div style='width:210px'>" + escape(value == null ? "Nicht verfügbar" : value) + "</div></html>";
    }

    private String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private String shortMessage(String message) {
        if (message == null || message.isBlank()) return "Unbekannter Fehler";
        return message.length() > 160 ? message.substring(0, 157) + "…" : message;
    }
}
