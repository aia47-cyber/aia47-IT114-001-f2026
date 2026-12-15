package Project.Client.Views;

import java.awt.BorderLayout;
import java.awt.FlowLayout;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;

import Project.Client.Client;
import javax.swing.SwingUtilities;

import Project.Client.Interfaces.IGameFlowEvents;
import Project.Client.Interfaces.IGameTimerEvents;
import Project.Client.Interfaces.IRpsEvents;
import Project.Common.Phase;
import Project.Common.TimerType;

/**
 * Game event feed that displays phase/turn/timer status and styled server game
 * messages.
 */
public class GameEventsView extends BaseMessagesView
        implements IGameFlowEvents, IGameTimerEvents, IRpsEvents {
    private static final int OUTER_GAP = 0;
    private static final int STATUS_GAP_X = 16;
    private static final int STATUS_GAP_Y = 4;
    private static final int MESSAGE_BOTTOM_INSET = 5;
    private static final int MESSAGE_RIGHT_INSET = 5;
    private static final int WIDTH_MARGIN = 10;
    private static final int MIN_TEXT_WIDTH = 200;

    // aia47 12/14/2026 Needed to show the round number instead of a turn owner (RPS
    // picks are simultaneous).
    private final JLabel currentTurnLabel = new JLabel("Round:");
    private final JLabel phaseValue = new JLabel("INACTIVE");
    private final JLabel turnValue = new JLabel("-");
    private final JLabel timeValue = new JLabel("N/A");

    // Builds the status row + scrolling event feed and subscribes for callbacks.
    public GameEventsView() {
        super(OUTER_GAP, WIDTH_MARGIN, MIN_TEXT_WIDTH, MESSAGE_BOTTOM_INSET, MESSAGE_RIGHT_INSET);
        setBorder(BorderFactory.createTitledBorder("Game Events"));

        JPanel statusPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, STATUS_GAP_X, STATUS_GAP_Y));
        statusPanel.add(new JLabel("Phase:"));
        statusPanel.add(phaseValue);
        statusPanel.add(currentTurnLabel);
        statusPanel.add(turnValue);
        statusPanel.add(new JLabel("Time:"));
        statusPanel.add(timeValue);
        add(statusPanel, BorderLayout.NORTH);

        updateCurrentTurnVisibility();
    }

    @Override
    public void addNotify() {
        super.addNotify();
        // Self-subscribe for all event types this panel displays.
        Client.INSTANCE.registerCallback(this);
    }

    @Override
    public void removeNotify() {
        Client.INSTANCE.unregisterCallback(this);
        super.removeNotify();
    }

    public void appendEvent(String text) {
        appendMessageHtml(formatMessageHtml(text));
    }

    // Converts plain server messages into lightweight styled HTML blocks.
    private String formatMessageHtml(String messageText) {
        // Server sends plain text; client classifies and styles locally.
        String escaped = escapeHtml(messageText);
        String lower = messageText == null ? "" : messageText.toLowerCase();

        String style = "margin:0;padding:2px 0;color:#1f2937;";
        // aia47 12/14/2026 Needed to highlight RPS results, battles, lock-ins and
        // away/spectator events.
        if (lower.contains("wins!") || lower.contains("it's a tie") || lower.contains("final scoreboard")) {
            style = "margin:0;padding:4px 8px;border-left:4px solid #f59e0b;"
                    + "background:#fff7e6;color:#7c2d12;font-weight:700;";
        } else if (lower.contains("session ended") || lower.contains("round") && lower.contains("closed")
                || lower.contains("started")) {
            style = "margin:0;padding:3px 8px;border-left:4px solid #3b82f6;"
                    + "background:#eff6ff;color:#1e3a8a;font-weight:600;";
        } else if (lower.contains(" vs ")) {
            style = "margin:0;padding:2px 6px;border-left:3px solid #9333ea;"
                    + "background:#faf5ff;color:#581c87;";
        } else if (lower.contains("locked in") || lower.contains("you picked")) {
            style = "margin:0;padding:2px 6px;border-left:3px solid #16a34a;"
                    + "background:#f0fdf4;color:#166534;";
        } else if (lower.contains("is away") || lower.contains("is back") || lower.contains("spectator")) {
            style = "margin:0;padding:2px 6px;border-left:3px solid #9ca3af;color:#4b5563;font-style:italic;";
        }

        return "<html><body style='margin:0;padding:0;'>"
                + "<p style='" + style + "'>" + escaped + "</p>"
                + "</body></html>";
    }

    private String escapeHtml(String text) {
        // Basic escaping prevents accidental HTML injection in rendered messages.
        if (text == null) {
            return "";
        }
        return text
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;")
                .replace("\n", "<br/>");
    }

    @Override
    public void onGamePhaseUpdated(Phase currentPhase) {
        // aia47 12/14/2026 Needed so label updates from the network thread happen on
        // the Swing thread.
        SwingUtilities.invokeLater(() -> {
            phaseValue.setText(currentPhase.name());
            updateCurrentTurnVisibility();

            // Phase is visible in the status field; don't duplicate it in event log.
            if (currentPhase.ordinal() <= Phase.READY.ordinal()) {
                turnValue.setText("-");
            }
        });
    }

    @Override
    public void onCurrentTurnUpdated(long currentTurnClientId, String currentTurnDisplayName) {
        // RPS has no turn owner; the round number is shown instead.
    }

    // aia47 12/14/2026 Needed to show the current round in the status row.
    @Override
    public void onRoundUpdated(int round) {
        SwingUtilities.invokeLater(() -> turnValue.setText(round > 0 ? String.valueOf(round) : "-"));
    }

    @Override
    public void onGameMessageReceived(String message) {
        // Game messages from the server (tagged GAME_CLIENT_ID) display here instead
        // of in the chat view.
        appendEvent(message);
    }

    @Override
    public void onGameTimerUpdated(TimerType timerType, int secondsRemaining) {
        if (timerType == null) {
            return;
        }
        // aia47 12/14/2026 Needed to show which countdown is running (ready check or
        // round).
        String display = secondsRemaining < 0 ? "N/A"
                : String.format("%ds (%s)", secondsRemaining, timerType.name().toLowerCase());
        SwingUtilities.invokeLater(() -> timeValue.setText(display));
    }

    @Override
    public void onPlayerTurnCompleted(long playerId) {
        // aia47 12/14/2026 Needed to avoid a duplicate line; the server already
        // announces each lock-in.
    }

    @Override
    public void onPlayerPointsChanged(long playerId, int points) {
        appendEvent("[Points] " + getPlayerLabel(playerId) + " now has " + points + " point(s).");
    }

    private void updateCurrentTurnVisibility() {
        boolean showCurrentTurn = Client.INSTANCE.getCurrentGamePhase().ordinal() > Phase.READY.ordinal();
        currentTurnLabel.setVisible(showCurrentTurn);
        turnValue.setVisible(showCurrentTurn);
    }

    private String getPlayerLabel(long playerId) {
        return Client.INSTANCE.getUserDisplayName(playerId);
    }
}