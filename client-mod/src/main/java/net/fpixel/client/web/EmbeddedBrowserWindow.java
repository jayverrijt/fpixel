package net.fpixel.client.web;

import javax.swing.*;
import java.awt.*;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * Built-in WebBrowser launcher & Swing browser window for the FPixel Client Mod,
 * featuring the dedicated exploreModifiers tab connected to LocalBridgeServer.
 */
public class EmbeddedBrowserWindow {
    private static JFrame activeFrame;

    public static void openExploreModifiers(String portalUrl, String bridgeUrl) {
        String encodedBridge = URLEncoder.encode(bridgeUrl, StandardCharsets.UTF_8);
        String targetUrl = portalUrl + "/?clientBridge=" + encodedBridge + "#exploreModifiers";

        // Open in native browser for full modern JS/CSS rendering + fallback Swing WebBrowser window
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI.create(targetUrl));
            }
        } catch (Exception ignored) {}

        // Also provide an interactive Swing WebBrowser window with address bar & exploreModifiers tab
        if (!GraphicsEnvironment.isHeadless()) {
            SwingUtilities.invokeLater(() -> showSwingBrowser(targetUrl, portalUrl, encodedBridge));
        }
    }

    private static void showSwingBrowser(String initialUrl, String portalUrl, String encodedBridge) {
        if (activeFrame != null) {
            activeFrame.setVisible(true);
            activeFrame.toFront();
            return;
        }

        JFrame frame = new JFrame("FPixel Mod Browser — exploreModifiers");
        frame.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        frame.setSize(1024, 700);
        frame.setLocationRelativeTo(null);

        JPanel topBar = new JPanel(new BorderLayout(8, 8));
        topBar.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        JButton exploreTabBtn = new JButton("exploreModifiers");
        JTextField urlField = new JTextField(initialUrl);
        JButton goBtn = new JButton("Go");
        JButton openExternalBtn = new JButton("Open in System Browser");

        JPanel leftBtns = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        leftBtns.add(exploreTabBtn);

        JPanel rightBtns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        rightBtns.add(goBtn);
        rightBtns.add(openExternalBtn);

        topBar.add(leftBtns, BorderLayout.WEST);
        topBar.add(urlField, BorderLayout.CENTER);
        topBar.add(rightBtns, BorderLayout.EAST);

        JEditorPane pane = new JEditorPane();
        pane.setEditable(false);
        JScrollPane scroll = new JScrollPane(pane);

        Runnable navigate = () -> {
            String url = urlField.getText().trim();
            try {
                pane.setPage(url);
            } catch (Exception ex) {
                pane.setContentType("text/html");
                pane.setText("<html><body style='font-family:sans-serif;background:#0f172a;color:#e2e8f0;padding:24px;'>"
                        + "<h2>FPixel WebBrowser — exploreModifiers</h2>"
                        + "<p>De volledige interactieve web-interface is geopend in je systeem-browser:</p>"
                        + "<p><code>" + url + "</code></p>"
                        + "<p>Klik op <b>Lokaal Installeren</b> op de pagina om modifiers direct in je Client Mod te zetten.</p>"
                        + "</body></html>");
            }
        };

        exploreTabBtn.addActionListener(e -> {
            urlField.setText(portalUrl + "/?clientBridge=" + encodedBridge + "#exploreModifiers");
            navigate.run();
        });
        goBtn.addActionListener(e -> navigate.run());
        openExternalBtn.addActionListener(e -> {
            try {
                if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                    Desktop.getDesktop().browse(URI.create(urlField.getText().trim()));
                }
            } catch (Exception ignored) {}
        });

        frame.getContentPane().add(topBar, BorderLayout.NORTH);
        frame.getContentPane().add(scroll, BorderLayout.CENTER);
        frame.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosed(java.awt.event.WindowEvent e) {
                activeFrame = null;
            }
        });

        activeFrame = frame;
        frame.setVisible(true);
        navigate.run();
    }
}
