package Project.Client;

import java.awt.CardLayout;
import java.awt.Dimension;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;

import javax.swing.JFrame;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

import Project.Client.Interfaces.IConnectionEvents;
import Project.Client.Views.ChatGameView;
import Project.Client.Views.ConnectionView;
import Project.Client.Views.UserDetailsView;
import Project.Common.User;

/**
 * Swing window for the client: connection screen, username screen, then the
 * game + chat + user list screen.
 */
// aia47 12/14/2026 Needed as the UI entry point that switches between the
// connection and game screens.
public class ClientUI extends JFrame implements IConnectionEvents {
    private static final String CARD_CONNECTION = "CONNECTION";
    private static final String CARD_DETAILS = "DETAILS";
    private static final String CARD_CHAT_GAME = "CHAT_GAME";
    private static final String BASE_TITLE = "Rock Paper Scissors";

    private final CardLayout cardLayout = new CardLayout();
    private final JPanel cards = new JPanel(cardLayout);
    private UserDetailsView userDetailsView;
    private final JMenuItem disconnectItem = new JMenuItem("Disconnect");
    private String host = "localhost";
    private int port = 3000;

    public ClientUI() {
        super(BASE_TITLE);
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setMinimumSize(new Dimension(1000, 600));
        setSize(1200, 700);

        // aia47 12/14/2026 Needed for host and port entry before the username.
        ConnectionView connectionView = new ConnectionView((enteredHost, enteredPort) -> {
            host = enteredHost;
            port = enteredPort;
            cardLayout.show(cards, CARD_DETAILS);
        });
        // aia47 12/14/2026 Needed for username entry (no account needed) and
        // connecting.
        userDetailsView = new UserDetailsView(() -> cardLayout.show(cards, CARD_CONNECTION), name -> {
            boolean connected = Client.INSTANCE.connectToServer(host, port, name);
            if (!connected) {
                userDetailsView.setError("Couldn't connect to " + host + ":" + port + ". Is the server running?");
            }
        });
        ChatGameView chatGameView = new ChatGameView();

        cards.add(connectionView, CARD_CONNECTION);
        cards.add(userDetailsView, CARD_DETAILS);
        cards.add(chatGameView, CARD_CHAT_GAME);
        setContentPane(cards);

        JMenuBar menuBar = new JMenuBar();
        JMenu connectionMenu = new JMenu("Connection");
        disconnectItem.setEnabled(false);
        disconnectItem.addActionListener(event -> Client.INSTANCE.disconnectFromServer());
        connectionMenu.add(disconnectItem);
        menuBar.add(connectionMenu);
        setJMenuBar(menuBar);

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                if (Client.INSTANCE.isConnected()) {
                    Client.INSTANCE.disconnectFromServer();
                }
            }
        });

        Client.INSTANCE.registerCallback(this);
        cardLayout.show(cards, CARD_CONNECTION);
        setLocationRelativeTo(null);
        setVisible(true);
    }

    @Override
    public void onConnected(User localUser) {
        SwingUtilities.invokeLater(() -> {
            setTitle(BASE_TITLE + " - " + localUser.getDisplayName());
            disconnectItem.setEnabled(true);
            userDetailsView.clearError();
            cardLayout.show(cards, CARD_CHAT_GAME);
        });
    }

    @Override
    public void onDisconnected() {
        SwingUtilities.invokeLater(() -> {
            setTitle(BASE_TITLE);
            disconnectItem.setEnabled(false);
            cardLayout.show(cards, CARD_CONNECTION);
        });
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(ClientUI::new);
    }
}
