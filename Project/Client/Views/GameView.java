package Project.Client.Views;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.util.EnumMap;
import java.util.Map;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSplitPane;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;

import Project.Client.Client;
import Project.Client.Interfaces.IConnectionEvents;
import Project.Client.Interfaces.IPlayerEvents;
import Project.Client.Interfaces.IPlayerStatusEvents;
import Project.Client.Interfaces.IRpsEvents;
import Project.Common.Choice;
import Project.Common.Constants;
import Project.Common.Phase;
import Project.Common.User;
import Project.Exceptions.ValidationException;

/**
 * Main Rock-Paper-Scissors panel: the ready panel with the creator's settings,
 * the choice buttons, and the game events feed below them.
 */
// aia47 12/14/2026 Needed to replace the card/grid example with the
// RPS game UI.
public class GameView extends JPanel implements IConnectionEvents, IPlayerEvents, IPlayerStatusEvents, IRpsEvents {
    private static final Color PICKED_BG = new Color(255, 244, 179);
    private static final String CARD_PLAY = "PLAY";
    private static final String CARD_EVALUATION = "EVALUATION";

    private final Client client;
    private final JLabel statusLabel = new JLabel("Connect to the server to receive game data.");
    // aia47 12/14/2026 Needed for the ready panel: ready button with the
    // x / y ready count.
    private final JPanel readyPanel = new JPanel();
    private final JButton readyButton = new JButton("Mark Ready");
    private final JLabel creatorLabel = new JLabel("The first player to press Ready creates the session.");
    // aia47 12/14/2026 Needed so the creator can toggle RPS-5 and the
    // choice cooldown.
    private final JCheckBox rps5Box = new JCheckBox("RPS-5 (adds Lizard and Spock)");
    private final JCheckBox cooldownBox = new JCheckBox("Choice cooldown (can't repeat last round's pick)");
    private final JPanel choicePanel = new JPanel(new GridLayout(1, 0, 8, 8));
    private final Map<Choice, JButton> choiceButtons = new EnumMap<>(Choice.class);
    private final JLabel yourPickLabel = new JLabel("Your pick: none", SwingConstants.CENTER);
    private final JPanel phaseContentPanel = new JPanel(new CardLayout());
    private final GameEventsView gameEventsView = new GameEventsView();
    private boolean updatingSettings = false;

    public GameView(Client client) {
        super(new BorderLayout(6, 6));
        this.client = client;
        setBorder(BorderFactory.createTitledBorder("Game"));

        // Status line plus the ready panel above the play area.
        JPanel top = new JPanel();
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        statusLabel.setAlignmentX(LEFT_ALIGNMENT);
        statusLabel.setFont(statusLabel.getFont().deriveFont(Font.BOLD));
        top.add(statusLabel);

        readyPanel.setLayout(new BoxLayout(readyPanel, BoxLayout.Y_AXIS));
        readyPanel.setBorder(BorderFactory.createTitledBorder("Ready Check"));
        readyPanel.setAlignmentX(LEFT_ALIGNMENT);
        JPanel readyRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        readyButton.addActionListener(event -> {
            try {
                client.sendReadySignal();
            } catch (ValidationException e) {
                statusLabel.setText(e.getMessage());
            }
        });
        readyRow.add(readyButton);
        readyRow.setAlignmentX(LEFT_ALIGNMENT);
        readyPanel.add(readyRow);
        creatorLabel.setAlignmentX(LEFT_ALIGNMENT);
        readyPanel.add(creatorLabel);
        rps5Box.setAlignmentX(LEFT_ALIGNMENT);
        cooldownBox.setAlignmentX(LEFT_ALIGNMENT);
        rps5Box.addActionListener(event -> sendSettingsFromBoxes());
        cooldownBox.addActionListener(event -> sendSettingsFromBoxes());
        readyPanel.add(rps5Box);
        readyPanel.add(cooldownBox);
        top.add(readyPanel);

        // aia47 12/14/2026 Needed for the Rock/Paper/Scissors (and RPS-5)
        // buttons.
        for (Choice choice : Choice.values()) {
            // two-line label so longer names like Scissors aren't cut off
            JButton button = new JButton("<html><center>" + choice.getDisplayName() + "<br>(" + choice.getCode()
                    + ")</center></html>");
            button.setFont(button.getFont().deriveFont(Font.BOLD, 14f));
            button.addActionListener(event -> pick(choice));
            choiceButtons.put(choice, button);
            choicePanel.add(button);
        }
        JPanel playPanel = new JPanel(new BorderLayout(6, 6));
        playPanel.setBorder(BorderFactory.createTitledBorder("Choose"));
        playPanel.add(choicePanel, BorderLayout.CENTER);
        playPanel.add(yourPickLabel, BorderLayout.SOUTH);

        JPanel evaluationPanel = new JPanel(new BorderLayout());
        evaluationPanel.add(new JLabel("Revealing the battles... see Game Events below.", SwingConstants.CENTER),
                BorderLayout.CENTER);

        phaseContentPanel.add(playPanel, CARD_PLAY);
        phaseContentPanel.add(evaluationPanel, CARD_EVALUATION);

        // Vertical split keeps the play area above the event feed.
        JSplitPane gameSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT, phaseContentPanel, gameEventsView);
        gameSplit.setResizeWeight(0.35);

        add(top, BorderLayout.NORTH);
        add(gameSplit, BorderLayout.CENTER);
        refresh();
    }

    @Override
    public void addNotify() {
        super.addNotify();
        client.registerCallback(this);
    }

    @Override
    public void removeNotify() {
        client.unregisterCallback(this);
        super.removeNotify();
    }

    // ---- Incoming client events (all redraws happen on the Swing thread) ----

    @Override
    public void onConnected(User localUser) {
        refreshLater();
    }

    @Override
    public void onDisconnected() {
        refreshLater();
    }

    @Override
    public void onPlayersUpdated(Map<Long, User> players) {
        refreshLater();
    }

    @Override
    public void onPlayerStatusUpdated(User user) {
        refreshLater();
    }

    @Override
    public void onAllPlayerStatusesReset() {
        refreshLater();
    }

    @Override
    public void onGamePhaseUpdated(Phase phase) {
        refreshLater();
    }

    @Override
    public void onCurrentTurnUpdated(long currentTurnClientId, String currentTurnDisplayName) {
        // RPS has no turn order; everyone picks during the same window.
    }

    @Override
    public void onSettingsUpdated(long creatorId, boolean rps5Enabled, boolean cooldownEnabled) {
        refreshLater();
    }

    @Override
    public void onLocalChoiceUpdated(Choice choice) {
        refreshLater();
    }

    // ---- Actions ----

    // aia47 12/14/2026 Needed so a button click sends the pick through
    // the client's checks.
    private void pick(Choice choice) {
        try {
            client.sendPickChoice(choice);
        } catch (ValidationException e) {
            statusLabel.setText(e.getMessage());
        }
    }

    // aia47 12/14/2026 Needed so a checkbox change goes to the server;
    // the server's reply resets the boxes.
    private void sendSettingsFromBoxes() {
        if (updatingSettings) {
            return;
        }
        try {
            client.sendSettings(rps5Box.isSelected(), cooldownBox.isSelected());
        } catch (ValidationException e) {
            statusLabel.setText(e.getMessage());
            refresh();
        }
    }

    // ---- Rendering ----

    private void refreshLater() {
        SwingUtilities.invokeLater(this::refresh);
    }

    private void refresh() {
        Phase phase = client.getCurrentGamePhase();
        User me = client.getLocalUser();
        boolean connected = client.isConnected();
        boolean inSession = client.isLocalPlayerReady();

        // aia47 12/14/2026 Needed so the ready panel shows before a session
        // and after it ends.
        boolean beforeGameplay = phase.ordinal() <= Phase.READY.ordinal();
        readyPanel.setVisible(beforeGameplay);
        readyButton.setEnabled(connected && beforeGameplay && !inSession);
        readyButton.setText(String.format("%s (%d / %d ready)", inSession ? "Ready" : "Mark Ready",
                client.getReadyPlayerCount(), Constants.REQUIRE_PLAYERS));

        long creatorId = client.getSessionCreatorId();
        if (creatorId == Constants.DEFAULT_CLIENT_ID) {
            creatorLabel.setText("The first player to press Ready creates the session and picks the settings.");
        } else if (client.isSessionCreator()) {
            creatorLabel.setText("You created this session. Choose the settings before it starts:");
        } else {
            creatorLabel.setText("Session creator: " + client.getUserDisplayName(creatorId)
                    + " (only they can change the settings)");
        }
        updatingSettings = true;
        rps5Box.setSelected(client.isRps5Enabled());
        cooldownBox.setSelected(client.isCooldownEnabled());
        updatingSettings = false;
        boolean canEditSettings = phase == Phase.READY && client.isSessionCreator();
        rps5Box.setEnabled(canEditSettings);
        cooldownBox.setEnabled(canEditSettings);

        // aia47 12/14/2026 Needed to enable each choice by phase, your pick
        // status and the cooldown.
        for (Map.Entry<Choice, JButton> entry : choiceButtons.entrySet()) {
            Choice choice = entry.getKey();
            JButton button = entry.getValue();
            button.setVisible(choice.isAllowed(client.isRps5Enabled()));
            button.setEnabled(client.canPick(choice));
            boolean isMine = me.getChoice() == choice;
            button.setBackground(isMine ? PICKED_BG : null);
            button.setOpaque(isMine);
            boolean onCooldown = client.isCooldownEnabled() && phase == Phase.CHOOSING
                    && me.getLastChoice() == choice && !me.isTurnTaken();
            button.setToolTipText(onCooldown ? "On cooldown: you picked this last round." : null);
        }
        yourPickLabel.setText(me.getChoice() == null ? "Your pick: none"
                : "Your pick: " + me.getChoice().getDisplayName() + " (only you can see this)");

        CardLayout layout = (CardLayout) phaseContentPanel.getLayout();
        layout.show(phaseContentPanel, phase == Phase.EVALUATION ? CARD_EVALUATION : CARD_PLAY);

        statusLabel.setText(describeStatus(phase, me, connected, inSession));
        revalidate();
        repaint();
    }

    private String describeStatus(Phase phase, User me, boolean connected, boolean inSession) {
        if (!connected) {
            return "Connect to the server to receive game data.";
        }
        switch (phase) {
            case INACTIVE:
                return "Press Mark Ready to start the next session.";
            case READY:
                return inSession ? "You're ready. Waiting for the ready check to finish."
                        : "A ready check is open. Press Mark Ready to join.";
            case CHOOSING:
                if (!inSession) {
                    return "You're spectating. You can play in the next session.";
                }
                if (me.isEliminated()) {
                    return "You've been eliminated. You can keep watching.";
                }
                if (me.isAway()) {
                    return "You're away. Press Back in the user list to return.";
                }
                if (me.isTurnTaken()) {
                    return "Locked in. Waiting for the other players.";
                }
                return "Pick your moove before the timer runs out!";
            case EVALUATION:
                return "Revealing the battles...";
            default:
                return "Waiting for game state update.";
        }
    }
}
