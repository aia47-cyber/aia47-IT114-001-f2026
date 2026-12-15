package Project.Server;

import java.net.Socket;
import java.util.Objects;
import java.util.function.Consumer;

import Project.Common.ConnectionPayload;
import Project.Common.Constants;
import Project.Common.BoolPayload;
import Project.Common.Choice;
import Project.Common.SettingsPayload;
import Project.Common.TimerPayload;
import Project.Common.TimerType;
import Project.Common.Phase;
import Project.Common.PointsPayload;
import Project.Common.Payload;
import Project.Common.PayloadType;
import Project.Common.LoggerUtil;

/**
 * Server-side handler for one connected client.
 * Each client gets its own thread so multiple clients can be served
 * concurrently.
 */
public class ServerThread extends BaseServerThread {

    private final Consumer<ServerThread> onInitializationComplete;

    protected ServerThread(Socket myClient, Consumer<ServerThread> onInitializationComplete) {
        // validate and pass to base class constructor
        super(Objects.requireNonNull(myClient, "Client socket cannot be null"));
        // validate and assign callback
        this.onInitializationComplete = Objects.requireNonNull(onInitializationComplete, "Callback cannot be null");
        info("ServerThread created");
    }

    @Override
    protected void info(String message) {
        // Include client ID in the log for context
        LoggerUtil.INSTANCE.info("[ClientId: " + this.getClientId() + "] " + message);
    }

    @Override
    protected void onInitialized() {
        if (onInitializationComplete == null) {
            info("Initialization complete but callback is null. This should not happen.");
            return;
        }
        onInitializationComplete.accept(this);
    }

    /**
     * Routes incoming text to a command handler or broadcasts it as a chat message.
     */
    @Override
    protected void processPayload(Payload incoming) {

        // aia47 11/05/2026 Sends each payload type to its handler.
        switch (incoming.getPayloadType()) {
            case CLIENT_CONNECT:
                processClientConnect(incoming);
                break;
            case DISCONNECT:
                processDisconnect(incoming);
                break;
            case MESSAGE:
                processMessage(incoming);
                break;
            case REVERSE:
                processReverse(incoming);
                break;
            case READY:
                processReady(incoming);
                break;
            // aia47 12/06/2026 Needed to route /pick to the game.
            case PICK:
                processPick(incoming);
                break;
            // aia47 12/14/2026 Needed to route away toggles and settings changes
            // to the game.
            case AWAY:
                processAway(incoming);
                break;
            case SETTINGS:
                processSettings(incoming);
                break;
            default:
                info("Received unsupported payload type: " + incoming.getPayloadType());
        }
    }

    // Region used to hand off data to Server methods for processing
    // Start region for process*() methods ===================================
    // aia47 12/06/2026 Needed to hand the pick to the Server.
    private void processPick(Payload incoming) {
        info("Processing pick payload");
        Server.INSTANCE.handlePick(this, incoming.getMessage());
    }

    // aia47 12/14/2026 Needed to hand an away toggle to the Server.
    private void processAway(Payload incoming) {
        info("Processing away payload");
        Server.INSTANCE.handleAway(this);
    }

    // aia47 12/14/2026 Needed to hand the creator's settings change to
    // the Server.
    private void processSettings(Payload incoming) {
        info("Processing settings payload");
        if (!(incoming instanceof SettingsPayload)) {
            info("Received invalid payload for settings: " + incoming);
            return;
        }
        SettingsPayload settings = (SettingsPayload) incoming;
        Server.INSTANCE.handleSettings(this, settings.isRps5Enabled(), settings.isCooldownEnabled());
    }

    private void processReady(Payload incoming) {
        info("Processing ready payload");
        Server.INSTANCE.handleReady(this);
    }

    private void processDisconnect(Payload incoming) {
        info("Processing disconnect payload");
        // aia47 11/05/2026 Passes the disconnect request to the server.
        Server.INSTANCE.handleDisconnect(this);
    }

    private void processReverse(Payload incoming) {
        info("Processing reverse payload");
        Server.INSTANCE.handleReverseText(this, incoming.getMessage());
    }

    private void processMessage(Payload incoming) {
        info("Processing message payload");
        // aia47 11/05/2026 Passes the chat message to the server.
        Server.INSTANCE.handleMessage(this, incoming.getMessage());
    }

    private void processClientConnect(Payload incoming) {
        info("Processing client connect payload");
        if (!(incoming instanceof ConnectionPayload)) {
            info("Received invalid payload for client connect: " + incoming);
            return;
        }
        if (getClientId() != Constants.DEFAULT_CLIENT_ID) {
            info("Received client connect payload but client is already initialized. Ignoring.");
            return;
        }
        // TODO: could add validation for client name here (not blank, length limit,
        // profanity filter, etc)
        // aia47 11/05/2026 Saves the client name which starts the initialization.
        setClientName(((ConnectionPayload) incoming).getClientName());
    }
    // End region for process*() methods ===================================

    // Start region for send*() methods ===================================

    protected boolean sendPlayerPoints(long clientId, int points) {
        PointsPayload payload = new PointsPayload();
        payload.setPayloadType(PayloadType.POINTS);
        payload.setClientId(clientId);
        payload.setPoints(points);
        return sendToClient(payload);
    }

    // aia47 12/06/2026 Needed to confirm the pick back to its owner.
    protected boolean sendChoiceConfirmation(Choice choice) {
        Payload payload = new Payload();
        payload.setPayloadType(PayloadType.PICK);
        payload.setMessage(choice.getCode());
        return sendToClient(payload);
    }

    // aia47 12/06/2026 Needed so clients know when a player is eliminated.
    protected boolean sendEliminationStatus(long clientId, boolean isEliminated) {
        BoolPayload payload = new BoolPayload();
        payload.setPayloadType(PayloadType.ELIMINATED);
        payload.setClientId(clientId);
        payload.setValue(isEliminated);
        return sendToClient(payload);
    }

    // aia47 12/06/2026 Needed so clients know the current round.
    // aia47 12/14/2026 Needed so every client can gray out away players.
    protected boolean sendAwayStatus(long clientId, boolean isAway) {
        BoolPayload payload = new BoolPayload();
        payload.setPayloadType(PayloadType.AWAY);
        payload.setClientId(clientId);
        payload.setValue(isAway);
        return sendToClient(payload);
    }

    // aia47 12/14/2026 Needed to sync the creator and their
    // RPS-5/cooldown settings.
    protected boolean sendSettings(long creatorId, boolean rps5Enabled, boolean cooldownEnabled) {
        SettingsPayload payload = new SettingsPayload();
        payload.setClientId(creatorId);
        payload.setRps5Enabled(rps5Enabled);
        payload.setCooldownEnabled(cooldownEnabled);
        return sendToClient(payload);
    }

    // aia47 12/14/2026 Needed to sync the ready and round countdowns.
    protected boolean sendTimer(TimerType timerType, int secondsRemaining) {
        TimerPayload payload = new TimerPayload();
        payload.setTimerType(timerType);
        payload.setSecondsRemaining(secondsRemaining);
        return sendToClient(payload);
    }

    // aia47 12/14/2026 Needed so game messages show in Game Events, not
    // chat.
    protected boolean sendGameEvent(String message) {
        Payload payload = new Payload();
        payload.setPayloadType(PayloadType.GAME_EVENT);
        payload.setMessage(message);
        return sendToClient(payload);
    }

    protected boolean sendRoundNumber(int round) {
        Payload payload = new Payload();
        payload.setPayloadType(PayloadType.ROUND);
        payload.setMessage(String.valueOf(round));
        return sendToClient(payload);
    }

    protected boolean sendTurnStatus(long clientId, boolean hasTakenTurn) {
        BoolPayload payload = new BoolPayload();
        payload.setPayloadType(PayloadType.PLAYER_TURN_STATUS);
        payload.setClientId(clientId);
        payload.setValue(hasTakenTurn);
        return sendToClient(payload);
    }

    protected boolean sendGamePhase(Phase phase) {
        if (phase == null) {
            LoggerUtil.INSTANCE.severe("Attempting to send null game phase to client. This should not happen.");
            return true; // returning true so we don't cause a disconnect event
        }
        Payload payload = new Payload();
        payload.setPayloadType(PayloadType.GAME_PHASE_SYNC);
        payload.setMessage(phase.name());
        return sendToClient(payload);
    }

    protected boolean sendReadyStatus(long clientId, boolean isReady) {
        BoolPayload payload = new BoolPayload();
        payload.setPayloadType(PayloadType.PLAYER_READY_STATUS);
        payload.setClientId(clientId);
        payload.setValue(isReady);
        return sendToClient(payload);
    }

    /**
     * Sends a disconnect trigger to the client before disconnecting. This allows
     * the client to differentiate between a normal disconnect and a kick/timeout.
     * The client can use this information to decide whether to attempt an automatic
     * reconnect or not.
     */
    protected void sendDisconnectTrigger() {
        Payload payload = new Payload();
        // aia47 11/05/2026 Sends a disconnect notice to the client.
        payload.setPayloadType(PayloadType.DISCONNECT);
        sendToClient(payload);
        disconnect();
    }

    /**
     * Sends the assigned client ID back to the client after they connect.
     * 
     * @return
     */
    protected boolean sendClientId() {
        ConnectionPayload payload = new ConnectionPayload();
        // aia47 11/05/2026 Sends the assigned ID to the client.
        payload.setPayloadType(PayloadType.CLIENT_ID);
        payload.setClientId(getClientId());
        payload.setClientName(getClientName());
        return sendToClient(payload);
    }

    /**
     * Sends a client status update to this client. Used to notify of other clients
     * joining or leaving, as well as to sync existing clients when a new client
     * joins.
     * 
     * @param clientId   the clientId of the client whose status is being updated
     * @param clientName the clientName of the client whose status is being updated
     * @param isJoin     true if this is a join event, false if it's a leave event
     * @param isSync     true if this is part of the initial sync when a new client
     *                   joins, false if it's a real-time update after the initial
     *                   sync
     * @return true if the message was sent successfully, false if the send failed
     *         (client likely disconnected)
     */
    protected boolean sendClientStatus(long clientId, String clientName, boolean isJoin, boolean isSync) {
        ConnectionPayload payload = new ConnectionPayload();
        if (isSync) {
            payload.setPayloadType(PayloadType.SERVER_SYNC);
        } else {
            payload.setPayloadType(isJoin ? PayloadType.SERVER_JOIN : PayloadType.SERVER_LEAVE);
        }
        payload.setClientId(clientId);
        payload.setClientName(clientName);
        return sendToClient(payload);
    }

    protected boolean sendMessage(String message) {
        Payload payload = new Payload();
        // aia47 11/05/2026 Sends a chat message to the client.
        payload.setPayloadType(PayloadType.MESSAGE);
        payload.setMessage(message);
        return sendToClient(payload);
    }

    // End region for send*() methods ===================================
}
