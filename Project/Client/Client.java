package Project.Client;

import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.Socket;
import java.net.UnknownHostException;
import java.util.HashMap;
import java.util.Map;
import java.util.Scanner;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import Project.Client.Interfaces.IChatEvents;
import Project.Client.Interfaces.IClientCommands;
import Project.Client.Interfaces.IClientEvents;
import Project.Client.Interfaces.IConnectionEvents;
import Project.Client.Interfaces.IGameFlowEvents;
import Project.Client.Interfaces.IGameTimerEvents;
import Project.Client.Interfaces.IPlayerEvents;
import Project.Client.Interfaces.IPlayerStatusEvents;
import Project.Client.Interfaces.IRpsEvents;
import Project.Common.Constants;
import Project.Common.ConnectionPayload;
import Project.Common.BoolPayload;
import Project.Common.Choice;
import Project.Common.LoggerUtil;
import Project.Common.Payload;
import Project.Common.PayloadType;
import Project.Common.Phase;
import Project.Common.PointsPayload;
import Project.Common.SettingsPayload;
import Project.Common.TextFX;
import Project.Common.TextFX.Color;
import Project.Common.TimerPayload;
import Project.Common.User;
import Project.Common.ValidationUtils;
import Project.Exceptions.ValidationException;

/**
 * Multi-client chat client using ObjectInputStream/ObjectOutputStream.
 * Works from the terminal (main) or behind the Swing UI (ClientUI).
 */
public enum Client implements IClientCommands {
    INSTANCE;

    {
        // statically initialize the client-side LoggerUtil
        LoggerUtil.LoggerConfig config = new LoggerUtil.LoggerConfig();
        config.setFileSizeLimit(2048 * 1024); // 2MB
        config.setFileCount(1);
        config.setLogLocation("client.log");
        // Set the logger configuration
        LoggerUtil.INSTANCE.setConfig(config);
    }
    private Socket server = null;
    private ObjectOutputStream out = null;
    private ObjectInputStream in = null;
    final Pattern ipAddressPattern = Pattern
            .compile("/connect\\s+(\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}:\\d{3,5})");
    final Pattern localhostPattern = Pattern.compile("/connect\\s+(localhost:\\d{3,5})");
    private volatile boolean isRunning = true;
    // local cache of users known connected users; updated by SYNC_CLIENT payloads
    // from server
    private ConcurrentHashMap<Long, User> knownUsers = new ConcurrentHashMap<>();
    private User myUser = new User(); // this client's User object; set on successful connect when server sends client
    // id
    private volatile Phase currentGamePhase = Phase.INACTIVE;
    private volatile boolean isLocalValidationEnabled = true;
    // aia47 12/06/2026 Needed to keep the round number the server sends.
    private volatile int currentRound = 0;
    // aia47 12/14/2026 Needed sothe UI views can listen for client events
    private final CopyOnWriteArrayList<IClientEvents> callbacks = new CopyOnWriteArrayList<>();
    // aia47 12/14/2026 Needed to show and check against the creator's settings.
    private volatile long sessionCreatorId = Constants.DEFAULT_CLIENT_ID;
    private volatile boolean rps5Enabled = false;
    private volatile boolean cooldownEnabled = false;

    private Client() {
        LoggerUtil.INSTANCE.info("Client Created");
    }

    public boolean isConnected() {
        if (server == null)
            return false;
        // Note: these check the client's end of the socket only; they don't detect
        // server-side failures
        return server.isConnected() && !server.isClosed()
                && !server.isInputShutdown() && !server.isOutputShutdown();
    }

    // Start region for UI callbacks ===================================

    // aia47 12/14/2026 Needed so a view can subscribe to client events.
    public void registerCallback(IClientEvents callback) {
        if (callback != null) {
            callbacks.addIfAbsent(callback);
        }
    }

    // aia47 12/14/2026 Needed so a removed view stops getting events.
    public void unregisterCallback(IClientEvents callback) {
        callbacks.remove(callback);
    }

    // aia47 12/14/2026 Needed to send one event to every view that listens for it.
    private <T> void notifyCallbacks(Class<T> type, Consumer<T> action) {
        for (IClientEvents callback : callbacks) {
            if (type.isInstance(callback)) {
                try {
                    action.accept(type.cast(callback));
                } catch (Exception e) {
                    LoggerUtil.INSTANCE.severe("UI callback failed", e);
                }
            }
        }
    }

    // aia47 12/14/2026 Needed to show local notices in the console and the chat
    // panel.
    private void showSystem(String message, Color color) {
        LoggerUtil.INSTANCE.info(TextFX.colorize(message, color));
        notifyCallbacks(IChatEvents.class, cb -> cb.onSystemMessageReceived(message));
    }

    private void notifyPlayersUpdated() {
        Map<Long, User> snapshot = getKnownUsersSnapshot();
        notifyCallbacks(IPlayerEvents.class, cb -> cb.onPlayersUpdated(snapshot));
    }

    private void notifyPlayerStatus(User user) {
        notifyCallbacks(IPlayerStatusEvents.class, cb -> cb.onPlayerStatusUpdated(user));
    }

    // End region for UI callbacks ===================================

    // Start region for UI read-only helpers ===================================

    public Phase getCurrentGamePhase() {
        return currentGamePhase;
    }

    public int getCurrentRound() {
        return currentRound;
    }

    public User getLocalUser() {
        return myUser;
    }

    public boolean isLocalPlayer(long clientId) {
        return clientId != Constants.DEFAULT_CLIENT_ID && clientId == myUser.getClientId();
    }

    // aia47 12/14/2026 Needed so the UI knows if you're in this session or only
    // watching.
    public boolean isLocalPlayerReady() {
        return myUser.isReady();
    }

    // aia47 12/14/2026 Needed for the "x / y ready" count on the ready panel.
    public int getReadyPlayerCount() {
        return (int) knownUsers.values().stream().filter(User::isReady).count();
    }

    public String getUserDisplayName(long clientId) {
        User user = knownUsers.get(clientId);
        return user == null ? "Unknown#" + clientId : user.getDisplayName();
    }

    public Map<Long, User> getKnownUsersSnapshot() {
        return new HashMap<>(knownUsers);
    }

    public long getSessionCreatorId() {
        return sessionCreatorId;
    }

    // aia47 12/14/2026 Needed so only the creator's settings checkboxes are
    // enabled.
    public boolean isSessionCreator() {
        return isLocalPlayer(sessionCreatorId);
    }

    public boolean isRps5Enabled() {
        return rps5Enabled;
    }

    public boolean isCooldownEnabled() {
        return cooldownEnabled;
    }

    // aia47 12/14/2026 Needed so each choice button is only enabled when that pick
    // is allowed.
    public boolean canPick(Choice choice) {
        try {
            validatePick(choice);
            return true;
        } catch (ValidationException e) {
            return false;
        }
    }

    // End region for UI read-only helpers ===================================

    /**
     * Opens a connection to the server at the given address and port.
     * Starts listenToServer() in a background thread via CompletableFuture.
     *
     * @return true if the connection succeeded
     */
    private boolean connect(String address, int port) {
        try {
            // aia47 11/05/2026 Opens the socket to the server.
            server = new Socket(address, port);
            // ObjectOutputStream must be created before ObjectInputStream on both sides to
            // avoid deadlock
            out = new ObjectOutputStream(server.getOutputStream());
            in = new ObjectInputStream(server.getInputStream());
            LoggerUtil.INSTANCE.info("Client connected");
            CompletableFuture.runAsync(this::listenToServer);
        } catch (UnknownHostException e) {
            LoggerUtil.INSTANCE.severe("Unknown host: " + e.getMessage());
        } catch (IOException e) {
            LoggerUtil.INSTANCE.severe("IO error: " + e.getMessage());
        }
        return isConnected();
    }

    private boolean isConnection(String text) {
        Matcher ipMatcher = ipAddressPattern.matcher(text);
        Matcher localhostMatcher = localhostPattern.matcher(text);
        return ipMatcher.matches() || localhostMatcher.matches();
    }

    /**
     * Routes user input to the appropriate action based on the Command enum.
     *
     * @return true if the input was a recognized command, false if it is a plain
     *         message
     */
    private boolean processClientCommand(String text) throws IOException {
        Command command = Command.fromText(text);
        LoggerUtil.INSTANCE.info("Processing command: " + command);
        if (command == null) {
            return false;
        }
        switch (command) {
            case CONNECT:
                if (isConnection(text)) {
                    // aia47 11/05/2026 Requires a name before connecting.
                    String myClientName = myUser.getClientName();
                    try {
                        ValidationUtils.requireNotBlank(myClientName,
                                "Set your name before connecting using `/name YourName`");
                    } catch (ValidationException e) {
                        showSystem(e.getMessage(), Color.YELLOW);
                        return true;
                    }
                    // strip "/connect ", split host:port
                    // aia47 11/05/2026 Reads the host and port from the connect command.
                    String[] parts = text.trim().replaceAll(" +", " ").split(" ")[1].split(":");
                    // aia47 11/05/2026 Opens the connection to the server.
                    connect(parts[0].trim(), Integer.parseInt(parts[1].trim()));
                    // aia47 11/05/2026 Sends the client name to the server.
                    sendConnectionData(myClientName); // send the desired name after connection request
                } else {
                    LoggerUtil.INSTANCE
                            .severe("Invalid format. Use: /connect localhost:3000 or /connect 192.168.1.x:3000");
                }
                return true;
            case QUIT: // client-side termination
                close();
                return true;
            case DISCONNECT: // request to gracefully disconnect from the server
                sendDisconnect();
                return true;
            case USERS: // client-side command
                StringBuilder sb = new StringBuilder();
                sb.append("Known clients:\n");
                // aia47 12/06/2026 Needed to show picked/eliminated status; only your own pick
                // is shown.
                // aia47 12/14/2026 Needed to also show who is away.
                knownUsers.values().forEach(c -> sb.append(String.format(
                        "%s%s Ready:%s Picked:%s Points:%s Status:%s%s%s\n",
                        c.getDisplayName(),
                        c.getClientId() == myUser.getClientId() ? " (you)" : "",
                        c.isReady() ? "[x]" : "[ ]",
                        c.isTurnTaken() ? "[x]" : "[ ]",
                        c.getPoints(),
                        c.isEliminated() ? "Eliminated" : "Active",
                        c.isAway() ? " Away" : "",
                        c == myUser && c.getChoice() != null ? " Choice:" + c.getChoice().getDisplayName() : "")));
                if (currentRound > 0) {
                    sb.append("Round: ").append(currentRound);
                }
                showSystem(sb.toString().trim(), Color.CYAN);
                return true;
            case REVERSE:
                // strip "/reverse" prefix and send remainder as the text to reverse
                String reverseText = text.replace("/reverse", "").trim();
                sendReverse(reverseText);
                return true;
            case SET_NAME:
                String name = text.replace("/name", "").trim();
                try {
                    ValidationUtils.requireNotBlank(name, "Name cannot be blank");
                    // aia47 11/05/2026 Saves the name entered with /name.
                    myUser.setClientName(name);// temporarily hold client's desired name
                    // sendConnectionData() will trigger the server-side initialization flow
                    showSystem("Name set to " + name + ".", Color.GREEN);
                } catch (ValidationException e) {
                    showSystem(e.getMessage(), Color.RED);
                }
                return true;
            case READY:
                sendReady();
                return true;
            case VALIDATE_CLIENT:
                isLocalValidationEnabled = !isLocalValidationEnabled;
                showSystem("Client-side validation " + (isLocalValidationEnabled ? "enabled" : "disabled"),
                        Color.GREEN);
                return true;
            // aia47 12/06/2026 Needed to send the rock/paper/scissors pick.
            case PICK:
                String pickText = text.trim().substring("/pick".length()).trim();
                sendPick(pickText);
                return true;
            // aia47 12/14/2026 Needed so terminal users can toggle away too.
            case AWAY:
                try {
                    sendAwayToggle();
                } catch (ValidationException e) {
                    showSystem(e.getMessage(), Color.YELLOW);
                }
                return true;
            default:
                return false;
        }
    }

    // Start region for IClientCommands (used by the UI)
    // ===================================

    // aia47 12/14/2026 Needed so the connection screens can connect with a host,
    // port and username.
    @Override
    public boolean connectToServer(String host, int port, String name) {
        if (name == null || name.isBlank()) {
            return false;
        }
        if (isConnected()) {
            showSystem("Already connected.", Color.YELLOW);
            return true;
        }
        myUser.setClientName(name.trim());
        if (!connect(host, port)) {
            return false;
        }
        try {
            sendConnectionData(myUser.getClientName());
            return true;
        } catch (IOException e) {
            LoggerUtil.INSTANCE.severe("Failed to send connection data", e);
            return false;
        }
    }

    // aia47 12/14/2026 Needed for the UI's Disconnect menu item.
    @Override
    public void disconnectFromServer() {
        try {
            sendDisconnect();
        } catch (IOException e) {
            closeServerConnection();
        }
    }

    // aia47 12/14/2026 Needed so the chat box also accepts /commands like /users.
    @Override
    public void sendChatMessage(String text) {
        try {
            if (!processClientCommand(text)) {
                sendMessage(text);
            }
        } catch (IOException e) {
            showSystem("Couldn't send: " + e.getMessage(), Color.RED);
        }
    }

    // aia47 12/14/2026 Needed so the ready button gets the same checks as /ready.
    @Override
    public void sendReadySignal() throws ValidationException {
        if (isLocalValidationEnabled) {
            ValidationUtils.requirePhaseAtMost(currentGamePhase, Phase.READY);
            ValidationUtils.requireNotAlreadyReady(myUser.isReady());
        }
        Payload payload = new Payload();
        payload.setPayloadType(PayloadType.READY);
        sendSafely(payload);
    }

    // aia47 12/14/2026 Needed so the choice buttons get the same checks as /pick.
    @Override
    public void sendPickChoice(Choice choice) throws ValidationException {
        if (isLocalValidationEnabled) {
            validatePick(choice);
        }
        sendSafely(buildPickPayload(choice == null ? "" : choice.getCode()));
    }

    // aia47 12/14/2026 Needed so the creator's checkboxes send the new settings.
    @Override
    public void sendSettings(boolean rps5, boolean cooldown) throws ValidationException {
        if (isLocalValidationEnabled) {
            ValidationUtils.requirePhase(currentGamePhase, Phase.READY,
                    "Settings can only be changed during the ready check.");
            ValidationUtils.requireTrue(isSessionCreator(), "Only the session creator can change the settings.");
        }
        SettingsPayload payload = new SettingsPayload();
        payload.setRps5Enabled(rps5);
        payload.setCooldownEnabled(cooldown);
        sendSafely(payload);
    }

    @Override
    public void setDisplayName(String name) {
        myUser.setClientName(name);
    }

    // aia47 12/14/2026 Needed for the Away/Back button and /away.
    @Override
    public void sendAwayToggle() throws ValidationException {
        ValidationUtils.requireTrue(isConnected(), "You're not connected.");
        Payload payload = new Payload();
        payload.setPayloadType(PayloadType.AWAY);
        sendSafely(payload);
    }

    // End region for IClientCommands ===================================

    // aia47 12/14/2026 Needed so the terminal and the buttons use the same pick
    // checks.
    private void validatePick(Choice choice) throws ValidationException {
        ValidationUtils.requirePhase(currentGamePhase, Phase.CHOOSING);
        ValidationUtils.requireParticipating(myUser.isReady());
        ValidationUtils.requireNotEliminated(myUser.isEliminated());
        ValidationUtils.requireNotAway(myUser.isAway());
        ValidationUtils.requireTurnNotTaken(myUser.isTurnTaken());
        ValidationUtils.requireValidChoice(choice == null ? null : choice.getCode(), rps5Enabled);
        ValidationUtils.requireNotOnCooldown(choice, myUser.getLastChoice(), cooldownEnabled);
    }

    // Start region for send*() methods ===================================
    /**
     * Sends a rock/paper/scissors pick to the server. <br>
     * Wraps the pick in a Payload object with PayloadType.PICK.
     *
     * @param action
     * @throws IOException
     */
    // aia47 12/06/2026 Needed to check the pick on the client before sending it.
    private void sendPick(String action) throws IOException {
        String validatedTurnAction = action == null ? "" : action.trim();

        if (isLocalValidationEnabled) {
            try {
                validatedTurnAction = ValidationUtils.requireValidChoice(validatedTurnAction, rps5Enabled);
                validatePick(Choice.fromCode(validatedTurnAction));
            } catch (ValidationException e) {
                showSystem(e.getMessage(), Color.YELLOW);
                return;
            }
        }

        sendToServer(buildPickPayload(validatedTurnAction));
    }

    // aia47 12/14/2026 Needed so /pick and the buttons build the same payload.
    private Payload buildPickPayload(String code) {
        Payload payload = new Payload();
        payload.setPayloadType(PayloadType.PICK);
        payload.setMessage(code);
        return payload;
    }

    /**
     * Sends a ready-check action to the server.
     */
    private void sendReady() throws IOException {
        try {
            sendReadySignal();
        } catch (ValidationException e) {
            showSystem(e.getMessage(), Color.YELLOW);
        }
    }

    /**
     * Sends a client connect command to the server with this client's name. <br>
     * Wraps the name in a ConnectionPayload object with PayloadType.CLIENT_CONNECT.
     *
     * @param clientName
     * @throws IOException
     */
    private void sendConnectionData(String clientName) throws IOException {
        ConnectionPayload payload = new ConnectionPayload();
        payload.setPayloadType(PayloadType.CLIENT_CONNECT);
        payload.setClientName(clientName);
        sendToServer(payload);
    }

    /**
     * Sends a disconnect command to the server. <br>
     * Wraps the command in a Payload object with PayloadType.DISCONNECT.
     *
     * @throws IOException
     */
    private void sendDisconnect() throws IOException {
        Payload payload = new Payload();
        // aia47 11/05/2026 Tells the server this client is disconnecting.
        payload.setPayloadType(PayloadType.DISCONNECT);
        sendToServer(payload);
    }

    /**
     * Sends a reverse command to the server with the text to reverse. <br>
     * Wraps the text in a Payload object with PayloadType.REVERSE.
     *
     * @param text
     * @throws IOException
     */
    private void sendReverse(String text) throws IOException {
        Payload payload = new Payload();
        payload.setPayloadType(PayloadType.REVERSE);
        payload.setMessage(text);
        sendToServer(payload);
    }

    /**
     * Sends a chat message to the server to be broadcast to other clients. <br>
     * Wraps incoming data in Payload object with PayloadType.MESSAGE.
     *
     * @param text
     * @throws IOException
     */
    private void sendMessage(String text) throws IOException {
        Payload payload = new Payload();
        // aia47 11/05/2026 Sends a chat message to the server.
        payload.setPayloadType(PayloadType.MESSAGE);
        payload.setMessage(text);
        sendToServer(payload);
    }

    // aia47 12/14/2026 Needed so UI actions report send errors instead of throwing
    // IOException.
    private void sendSafely(Payload payload) {
        try {
            sendToServer(payload);
        } catch (IOException e) {
            showSystem("Couldn't send to the server: " + e.getMessage(), Color.RED);
        }
    }

    private synchronized void sendToServer(Payload outgoingPayload) throws IOException {
        if (isConnected()) {
            out.writeObject(outgoingPayload);
            out.flush();
        } else {
            showSystem("Not connected to server (hint: type `/connect host:port`)", Color.YELLOW);
        }
    }
    // End region for send*() methods ===================================

    public void start() throws IOException {
        LoggerUtil.INSTANCE.info("Client starting");
        CompletableFuture<Void> inputFuture = CompletableFuture.runAsync(this::listenToInput);
        // join() attaches the async thread to the main thread so the program doesn't
        // exit prematurely
        inputFuture.join();
    }

    /**
     * Runs in a background thread. Blocks on in.readObject() waiting for server
     * messages.
     */
    private void listenToServer() {
        try {
            while (isRunning && isConnected()) {
                try {
                    // aia47 11/05/2026 Waits for messages from the server.
                    Payload fromServer = (Payload) in.readObject(); // blocking
                    if (fromServer != null) {
                        processPayload(fromServer);
                    } else {
                        LoggerUtil.INSTANCE.info("Server disconnected");
                        break;
                    }
                } catch (ClassCastException | ClassNotFoundException cce) {
                    // recoverable: single bad payload, keep the connection alive
                    LoggerUtil.INSTANCE.severe("Error reading object as specified type: " + cce.getMessage());
                    cce.printStackTrace();
                }
            }
        } catch (IOException e) {
            // non-recoverable: stream broken, exit loop
            if (isRunning && server != null) {
                LoggerUtil.INSTANCE.severe("Connection dropped");
            }
        } finally {
            closeServerConnection();
        }
        LoggerUtil.INSTANCE.info("listenToServer thread stopped");
    }

    /**
     * Routes incoming Payloads from the server to the appropriate handler based on
     * the PayloadType.
     *
     * @param payload
     */
    private void processPayload(Payload payload) {
        if (payload == null || payload.getPayloadType() == null) {
            LoggerUtil.INSTANCE.warning("Received invalid payload: " + payload);
            return;
        }
        // aia47 12/13/2026 Needed to log each payload received from the server before
        // routing.
        // aia47 12/14/2026 Needed to skip the once-a-second timer ticks so the log
        // stays readable.
        if (payload.getPayloadType() != PayloadType.TIMER) {
            LoggerUtil.INSTANCE.info("Received from server: " + payload);
        }
        switch (payload.getPayloadType()) {
            case CLIENT_ID:
                // server is assigning this client an id; create myUser object
                processClientId(payload);
                break;
            case SERVER_JOIN:
            case SERVER_SYNC:
            case SERVER_LEAVE:
                processClientStatus(payload);
                break;
            case MESSAGE:
                processMessage(payload);
                break;
            case REVERSE:
                processReverse(payload);
                break;
            case GAME_PHASE_SYNC:
                processGamePhaseSync(payload);
                break;
            case PLAYER_READY_STATUS:
                processReadyStatus(payload);
                break;
            case PLAYER_TURN_STATUS:
                processTurnStatus(payload);
                break;
            case DISCONNECT: // server acknowledged this client's disconnect command; close connection
                // aia47 11/05/2026 Closes the connection after the server confirms the
                // disconnect.
                LoggerUtil.INSTANCE.info("Server acknowledged disconnect. Closing connection.");
                closeServerConnection();
                break;
            // aia47 12/06/2026 Needed to handle pick confirmations, eliminations and round
            // updates.
            case PICK:
                processPickConfirmation(payload);
                break;
            case ELIMINATED:
                processEliminationStatus(payload);
                break;
            case ROUND:
                processRoundNumber(payload);
                break;
            case POINTS:
                processPoints(payload);
                break;
            // aia47 12/14/2026 Needed to handle game events, away status, settings and
            // countdowns.
            case GAME_EVENT:
                processGameEvent(payload);
                break;
            case AWAY:
                processAwayStatus(payload);
                break;
            case SETTINGS:
                processSettings(payload);
                break;
            case TIMER:
                processTimer(payload);
                break;
            default:
                LoggerUtil.INSTANCE.warning("Received unhandled payload type: " + payload.getPayloadType());
        }
    }

    // Start region for process*() methods ===================================
    private void processPoints(Payload payload) {
        if (!(payload instanceof PointsPayload)) {
            LoggerUtil.INSTANCE.warning("Expected PointsPayload for POINTS confirmation, got: " + payload.getClass());
            return;
        }
        long clientId = payload.getClientId();
        int points = ((PointsPayload) payload).getPoints();
        if (clientId == Constants.DEFAULT_CLIENT_ID) {
            // reset points trigger for all users (if needing to reset during a session)
            knownUsers.forEach((key, user) -> user.setPoints(0));
            LoggerUtil.INSTANCE.info(TextFX.colorize("All users' points reset", Color.YELLOW));
            notifyPlayersUpdated();
            return;
        }
        User user = knownUsers.get(clientId);
        if (user == null) {
            return;
        }
        user.setPoints(points); // updated directly from trusted server
        if (currentGamePhase.ordinal() >= Phase.CHOOSING.ordinal()) {
            // only print point updates during the game; before the game starts, points may
            // be changing frequently as users ready/unready
            LoggerUtil.INSTANCE.info(TextFX.colorize(
                    String.format("%s now has %d points", user.getDisplayName(), points),
                    Color.YELLOW));
        }
        // aia47 12/14/2026 Needed so the user list re-sorts by points.
        notifyPlayerStatus(user);
        notifyCallbacks(IGameFlowEvents.class, cb -> cb.onPlayerPointsChanged(clientId, points));
    }

    // aia47 12/06/2026 Needed to save and show your own confirmed pick.
    private void processPickConfirmation(Payload payload) {
        Choice choice = Choice.fromCode(payload.getMessage());
        if (choice == null) {
            LoggerUtil.INSTANCE.warning("Received invalid PICK confirmation: " + payload.getMessage());
            return;
        }
        myUser.setChoice(choice);
        LoggerUtil.INSTANCE.info(TextFX.colorize("You picked " + choice.getDisplayName() + ".", Color.GREEN));
        // aia47 12/14/2026 Needed so only your own UI shows your pick.
        notifyCallbacks(IRpsEvents.class, cb -> cb.onLocalChoiceUpdated(choice));
        notifyCallbacks(IGameFlowEvents.class,
                cb -> cb.onGameMessageReceived("You picked " + choice.getDisplayName() + "."));
    }

    // aia47 12/06/2026 Needed to update the local copy when someone is eliminated.
    private void processEliminationStatus(Payload payload) {
        if (!(payload instanceof BoolPayload)) {
            LoggerUtil.INSTANCE.warning("Expected BoolPayload for ELIMINATED, got: " + payload.getClass());
            return;
        }
        BoolPayload bp = (BoolPayload) payload;
        User user = knownUsers.get(bp.getClientId());
        if (user == null) {
            return;
        }
        boolean changed = user.isEliminated() != bp.getValue();
        user.setEliminated(bp.getValue());
        if (changed && bp.getValue()) {
            String who = user == myUser ? "You have" : user.getDisplayName() + " has";
            LoggerUtil.INSTANCE.info(TextFX.colorize(who + " been eliminated.", Color.RED));
        }
        // aia47 12/14/2026 Needed so the user list marks eliminated players.
        notifyPlayerStatus(user);
    }

    // aia47 12/06/2026 Needed to keep track of the round number.
    private void processRoundNumber(Payload payload) {
        try {
            currentRound = Integer.parseInt(payload.getMessage());
            // aia47 12/14/2026 Needed so Game Events shows the round number.
            int round = currentRound;
            notifyCallbacks(IRpsEvents.class, cb -> cb.onRoundUpdated(round));
        } catch (NumberFormatException e) {
            LoggerUtil.INSTANCE.warning("Received invalid ROUND payload: " + payload.getMessage());
        }
    }

    // aia47 12/14/2026 Needed to show server game messages in Game Events.
    private void processGameEvent(Payload payload) {
        String message = payload.getMessage();
        LoggerUtil.INSTANCE.info(TextFX.colorize("[Game] " + message, Color.YELLOW));
        notifyCallbacks(IGameFlowEvents.class, cb -> cb.onGameMessageReceived(message));
    }

    // aia47 12/14/2026 Needed to update the local copy when someone goes away or
    // comes back.
    private void processAwayStatus(Payload payload) {
        if (!(payload instanceof BoolPayload)) {
            LoggerUtil.INSTANCE.warning("Expected BoolPayload for AWAY, got: " + payload.getClass());
            return;
        }
        BoolPayload bp = (BoolPayload) payload;
        User user = knownUsers.get(bp.getClientId());
        if (user == null) {
            return;
        }
        user.setAway(bp.getValue());
        notifyPlayerStatus(user);
    }

    // aia47 12/14/2026 Needed to keep the creator and enabled settings in sync.
    private void processSettings(Payload payload) {
        if (!(payload instanceof SettingsPayload)) {
            LoggerUtil.INSTANCE.warning("Expected SettingsPayload for SETTINGS, got: " + payload.getClass());
            return;
        }
        SettingsPayload sp = (SettingsPayload) payload;
        sessionCreatorId = sp.getClientId();
        rps5Enabled = sp.isRps5Enabled();
        cooldownEnabled = sp.isCooldownEnabled();
        long creator = sessionCreatorId;
        boolean rps5 = rps5Enabled;
        boolean cooldown = cooldownEnabled;
        notifyCallbacks(IRpsEvents.class, cb -> cb.onSettingsUpdated(creator, rps5, cooldown));
    }

    // aia47 12/14/2026 Needed to show the ready and round countdowns.
    private void processTimer(Payload payload) {
        if (!(payload instanceof TimerPayload)) {
            LoggerUtil.INSTANCE.warning("Expected TimerPayload for TIMER, got: " + payload.getClass());
            return;
        }
        TimerPayload tp = (TimerPayload) payload;
        notifyCallbacks(IGameTimerEvents.class,
                cb -> cb.onGameTimerUpdated(tp.getTimerType(), tp.getSecondsRemaining()));
    }

    private void processTurnStatus(Payload payload) {
        if (!(payload instanceof BoolPayload)) {
            LoggerUtil.INSTANCE.warning("Expected BoolPayload for PLAYER_TURN_STATUS, got: " + payload.getClass());
            return;
        }
        BoolPayload bp = (BoolPayload) payload;
        // uses default client id as a reset trigger
        if (bp.getClientId() == Constants.DEFAULT_CLIENT_ID) {
            // reset trigger for all users; update entire knownUsers cache
            knownUsers.forEach((key, user) -> user.setTurnTaken(false));
            LoggerUtil.INSTANCE.info(TextFX.colorize("All users' turn status reset", Color.YELLOW));
            notifyPlayersUpdated();
            return;
        }
        User user = knownUsers.get(bp.getClientId());
        if (user == null) {
            return;
        }
        boolean wasTaken = user.isTurnTaken();
        user.setTurnTaken(bp.getValue());
        // aia47 12/06/2026 Needed to clear your old pick when a new round starts.
        if (!bp.getValue()) {
            // aia47 12/14/2026 Needed to remember last round's pick so the UI can disable
            // it for the cooldown.
            user.setLastChoice(user.getChoice());
            user.setChoice(null);
            if (user == myUser) {
                notifyCallbacks(IRpsEvents.class, cb -> cb.onLocalChoiceUpdated(null));
            }
        } else if (!wasTaken) {
            notifyCallbacks(IGameFlowEvents.class, cb -> cb.onPlayerTurnCompleted(bp.getClientId()));
        }
        notifyPlayerStatus(user);
        // Uncomment for debugging local state synchronization from server turn-status
        // payloads.
        // LoggerUtil.INSTANCE.info(TextFX.colorize(
        // String.format("[Game] %s turnTaken=%s", user.getDisplayName(),
        // bp.getValue()),
        // Color.PURPLE));
    }

    private void processReadyStatus(Payload payload) {
        if (!(payload instanceof BoolPayload)) {
            LoggerUtil.INSTANCE.warning("Expected BoolPayload for PLAYER_READY_STATUS, got: " + payload.getClass());
            return;
        }
        BoolPayload bp = (BoolPayload) payload;
        if (bp.getClientId() == Constants.DEFAULT_CLIENT_ID) {
            // reset trigger for all users; update entire knownUsers cache
            // option 1: reset just the ready status
            // knownUsers.forEach((key, user) -> user.setReady(false));
            // option 2: reset all game-related status (cheaper)
            knownUsers.forEach((key, user) -> user.resetGameState());
            LoggerUtil.INSTANCE.info(TextFX.colorize("All users' ready status reset", Color.YELLOW));
            // aia47 12/14/2026 Needed so the UI clears badges and returns to the ready
            // panel.
            notifyCallbacks(IPlayerStatusEvents.class, IPlayerStatusEvents::onAllPlayerStatusesReset);
            notifyCallbacks(IRpsEvents.class, cb -> cb.onLocalChoiceUpdated(null));
            notifyPlayersUpdated();
            return;
        }

        User user = knownUsers.get(bp.getClientId());
        if (user == null) {
            return;
        }
        user.setReady(bp.getValue());
        // aia47 12/14/2026 Needed so the ready count and badges update.
        notifyPlayerStatus(user);
        // Uncomment for debugging local state synchronization from server ready-status
        // payloads.
        // LoggerUtil.INSTANCE.info(TextFX.colorize(
        // String.format("[Game] %s ready=%s", user.getDisplayName(), bp.getValue()),
        // Color.CYAN));
    }

    private void processGamePhaseSync(Payload payload) {
        String phaseValue = payload.getMessage();
        if (phaseValue == null || phaseValue.isBlank()) {
            LoggerUtil.INSTANCE.warning("Received invalid GAME_PHASE_SYNC payload");
            return;
        }
        try {
            currentGamePhase = Phase.valueOf(phaseValue.trim().toUpperCase());
            LoggerUtil.INSTANCE.info(TextFX.colorize("[Game] Phase: " + currentGamePhase, Color.YELLOW));
            // aia47 12/14/2026 Needed so the UI switches panels with the phase.
            Phase phase = currentGamePhase;
            notifyCallbacks(IGameFlowEvents.class, cb -> cb.onGamePhaseUpdated(phase));
        } catch (IllegalArgumentException e) {
            LoggerUtil.INSTANCE.warning("Received unknown game phase: " + phaseValue);
        }
    }

    private void processReverse(Payload payload) {
        // reversed text response from server; print it with a different color
        LoggerUtil.INSTANCE.info(TextFX.colorize(payload.getMessage(), Color.PURPLE));
        notifyCallbacks(IChatEvents.class, cb -> cb.onChatMessageReceived(payload.getMessage()));
    }

    /**
     * Processes a MESSAGE payload from the server
     *
     * @param payload
     */
    private void processMessage(Payload payload) {
        // regular chat message from another client; just print it
        // aia47 11/05/2026 Prints a chat message from another client.
        LoggerUtil.INSTANCE.info(TextFX.colorize(payload.getMessage(), Color.BLUE));
        // aia47 12/14/2026 Needed so chat shows in the chat panel, apart from game
        // events.
        notifyCallbacks(IChatEvents.class, cb -> cb.onChatMessageReceived(payload.getMessage()));
    }

    /**
     * Processes SERVER_JOIN, SERVER_LEAVE, and SERVER_SYNC payloads, which all
     * share the same format.
     * Updates the knownUsers cache and prints join/leave messages as appropriate.
     *
     * @param payload
     */
    private void processClientStatus(Payload payload) {
        if (!(payload instanceof ConnectionPayload)) {
            LoggerUtil.INSTANCE
                    .warning(String.format("Expected ConnectionPayload for %s, got: %s", payload.getPayloadType(),
                            payload.getClass()));
            return;
        }
        // SERVER_JOIN, SERVER_LEAVE, and SERVER_SYNC all use the same payload type and
        // format
        PayloadType type = payload.getPayloadType();
        long clientId = payload.getClientId();
        String clientName = ((ConnectionPayload) payload).getClientName();
        // temp user reference to avoid repeated code; will be added/removed from
        // knownUsers cache as needed
        User incomingUserData = new User(clientId, clientName);
        switch (type) {
            case SERVER_JOIN: // new client joined; print join message then fall through to add to knownUsers
                if (clientId != myUser.getClientId()) {
                    showSystem(incomingUserData.getDisplayName() + " joined", Color.GREEN);
                }
                // intentional fall-through: SERVER_JOIN and SERVER_SYNC both need putIfAbsent
            case SERVER_SYNC: // silent sync of existing clients on initial connect; just add to known users
                knownUsers.putIfAbsent(clientId, incomingUserData);
                break;
            case SERVER_LEAVE: // client left; remove from known users and print message
                User removedUser = knownUsers.remove(incomingUserData.getClientId());
                if (removedUser != null) {
                    // only inform if we actually knew about the user
                    showSystem(removedUser.getDisplayName() + " left", Color.RED);
                }
                break;

            default:
                LoggerUtil.INSTANCE.warning(TextFX.colorize("Unknown status type: " + type, Color.YELLOW));
                break;
        }
        // aia47 12/14/2026 Needed so the user list adds or removes the user.
        notifyPlayersUpdated();
    }

    /**
     * Processes a CLIENT_ID payload from the server, which assigns this client its
     * unique id and name.
     *
     * @param payload
     */
    private void processClientId(Payload payload) {
        if (!(payload instanceof ConnectionPayload)) {
            LoggerUtil.INSTANCE.warning("Expected ConnectionPayload for CLIENT_ID, got: " + payload.getClass());
            return;
        }
        // extract data
        long assignedId = payload.getClientId();
        String clientName = ((ConnectionPayload) payload).getClientName();
        // create my users
        // aia47 11/05/2026 Saves the ID assigned by the server.
        myUser.setClientId(assignedId);
        myUser.setClientName(clientName);
        // add to known users cache
        knownUsers.put(assignedId, myUser);
        // aia47 11/05/2026 Shows the connection confirmation.
        LoggerUtil.INSTANCE.info(TextFX.colorize("Connected", Color.GREEN));
        // aia47 12/14/2026 Needed so the UI moves from the connection screens to the
        // game.
        notifyCallbacks(IConnectionEvents.class, cb -> cb.onConnected(myUser));
        notifyPlayersUpdated();
    }
    // End region for process*() methods ===================================

    /**
     * Runs in a CompletableFuture thread. Blocks on scanner.nextLine() waiting for
     * keyboard input.
     */
    private void listenToInput() {
        try (Scanner si = new Scanner(System.in)) {
            LoggerUtil.INSTANCE.info("Waiting for input");
            while (isRunning) {
                // aia47 11/05/2026 Reads what the user types.
                String userInput = si.nextLine();
                // aia47 11/05/2026 Sends the text as a chat message if it is not a command.
                if (!processClientCommand(userInput)) {
                    sendMessage(userInput);
                }
            }
        } catch (Exception e) {
            // catches IOException from sendToServer/processClientCommand
            // and NoSuchElementException from scanner if System.in is closed
            LoggerUtil.INSTANCE.severe("Error in listenToInput(): " + e.getMessage());
            e.printStackTrace();
        }
        LoggerUtil.INSTANCE.info("listenToInput thread stopped");
    }

    private void close() {
        isRunning = false;
        closeServerConnection();
        LoggerUtil.INSTANCE.info("Client terminated");
    }

    private synchronized void closeServerConnection() {
        // aia47 12/14/2026 Needed so the UI is told about a disconnect only once.
        boolean hadConnection = server != null;
        // aia47 11/05/2026 Clears the saved users and resets this client.
        knownUsers.clear();
        myUser.reset();
        currentGamePhase = Phase.INACTIVE;
        currentRound = 0;
        sessionCreatorId = Constants.DEFAULT_CLIENT_ID;
        rps5Enabled = false;
        cooldownEnabled = false;
        try {
            if (out != null) {
                LoggerUtil.INSTANCE.info("Closing output stream");
                out.close();
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        try {
            if (in != null) {
                LoggerUtil.INSTANCE.info("Closing input stream");
                in.close();
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        try {
            if (server != null) {
                LoggerUtil.INSTANCE.info("Closing connection");
                // aia47 11/05/2026 Closes the socket so the client can reconnect later.
                server.close();
                LoggerUtil.INSTANCE.info("Closed socket");
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
        server = null;
        out = null;
        in = null;
        if (hadConnection) {
            notifyCallbacks(IConnectionEvents.class, IConnectionEvents::onDisconnected);
            notifyPlayersUpdated();
        }
    }

    public static void main(String[] args) {
        Client client = Client.INSTANCE;
        try {
            client.start();
        } catch (IOException e) {
            LoggerUtil.INSTANCE.severe("Exception from main()");
            e.printStackTrace();
        }
    }
}
