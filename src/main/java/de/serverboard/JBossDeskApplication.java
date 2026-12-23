package de.serverboard;

import de.serverboard.ui.JBossDeskFrame;

import javax.swing.SwingUtilities;

public final class JBossDeskApplication {
    private JBossDeskApplication() { }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> new JBossDeskFrame().setVisible(true));
    }
}
