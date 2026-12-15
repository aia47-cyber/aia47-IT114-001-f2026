package Project.Server;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import Project.Common.Choice;
import Project.Common.Constants;
import Project.Common.LoggerUtil;
import Project.Common.Phase;
import Project.Common.TimedEvent;
import Project.Common.ValidationUtils;
import Project.Exceptions.ValidationException;

/**
 * Rock-Paper-Scissors elimination game session.
 *
 * Commands currently supported from clients:
 * - /ready
 * - /pick <r|p|s>
 */
public class GameServer extends BaseGameServer {

    private static final int MIN_PLAYERS_TO_START = 2;
    private static final int READY_SECONDS = 30;
    private static final int ROUND_SECONDS = 30;
    private static final int TURN_SECONDS = 20;
    private static final String GAME_TAG = "[Game] ";

    private volatile Phase phase = Phase.INACTIVE;
    private volatile TimedEvent readyTimer;
    private volatile TimedEvent roundTimer;
    private volatile TimedEvent turnTimer;
    private volatile Long currentTurnPlayerId;
    private int roundNumber = 0;

    // start region for lifecycle hook implementations
    @Override
    protected void onSpectatorJoined(ServerThread client) {
        if (client == null) {
            return;
        }
        if (phase == Phase.INACTIVE) {
            return; // nothing to sync if the session isn't active
        }
        LoggerUtil.INSTANCE.info("[GameServer] Spectator joined: " + client.getDisplayName());
        unicastGameMessage(client, "Joined as spectator. Current active players: " + getActivePlayerCount());
        unicastGameStateToJoiner(client);
    }

    @Override
    protected void onPlayerJoined(ServerThread client) {
        if (client == null) {
            return;
        }
        if (phase == Phase.INACTIVE) {
            return; // nothing to sync if the session isn't active
        }
        LoggerUtil.INSTANCE.info("[GameServer] Player joined via ready: " + client.getDisplayName());
        unicastGameMessage(client, "Joined as active player. Waiting room status: "
                + getActivePlayerCount() + "/" + MIN_PLAYERS_TO_START + " ready.");
        if (phase != Phase.READY) {
            unicastGameStateToJoiner(client);
        }
        broadcastGameMessage(client.getDisplayName() + " joined active players.");
        broadcastGameMessage("Active players: " + getActivePlayerCount());
    }

    @Override
    protected synchronized void onPlayerLeft(ServerThread client) {
        if (client == null) {
            return;
        }

        LoggerUtil.INSTANCE.info("[GameServer] Player left: " + client.getDisplayName());
        if (getActivePlayerCount() == 0) {
            resetReadyTimer();
            onSessionEnd();
            return;
        }
        // aia47 12/06/2026 Needed so the game ends or moves on when a player leaves
        // mid-round.
        if (phase == Phase.CHOOSING) {
            if (getSurvivors().size() < MIN_PLAYERS_TO_START) {
                broadcastGameMessage("Not enough players left to continue.");
                onSessionEnd();
            } else if (allEligiblePlayersChose()) {
                onRoundEnd();
            }
        }
    }

    @Override
    protected synchronized void onSessionStart() {
        LoggerUtil.INSTANCE.info("[GameServer] onSessionStart() start");
        resetReadyTimer();
        roundNumber = 0;
        // aia47 12/06/2026 Needed so every session starts with zero points and no
        // eliminations.
        for (ServerThread player : getActivePlayers()) {
            player.setPoints(0);
            player.setEliminated(false);
        }
        broadcastPointsReset();
        broadcastGameMessage("Session started with " + getActivePlayerCount()
                + " players. Last player standing wins.");
        LoggerUtil.INSTANCE.info("[GameServer] onSessionStart() end");
        onRoundStart();
    }

    @Override
    protected synchronized void onRoundStart() {
        LoggerUtil.INSTANCE.info("[GameServer] onRoundStart() start");
        resetRoundTimer();
        // aia47 12/06/2026 Needed to clear last round's picks before new picks come in.
        for (ServerThread player : getActivePlayers()) {
            if (player.isEliminated()) {
                continue;
            }
            player.setChoice(null);
            player.setTurnTaken(false);
            broadcastTurnStatus(player.getClientId(), false);
        }
        // aia47 12/06/2026 Needed so picks are only accepted during the choosing phase.
        phase = Phase.CHOOSING;
        broadcastCurrentPhase();
        roundNumber++;
        // aia47 12/06/2026 Needed so clients can show the current round.
        broadcastRoundNumber();
        broadcastGameMessage("Round " + roundNumber + " started. Use /pick <r|p|s> within " + ROUND_SECONDS
                + "s.");
        // aia47 12/06/2026 Needed so the round closes if someone never picks.
        startRoundTimer();
        LoggerUtil.INSTANCE.info("[GameServer] onRoundStart() end");
        // onTurnStart(); this game doesn't use turns, all players pick
        // simultaneously within the round time limit
    }

    @Override
    protected synchronized void onTurnStart() {
        LoggerUtil.INSTANCE.info("[GameServer] onTurnStart() start");
        resetTurnTimer();

        List<ServerThread> snapshot = new ArrayList<>(getActivePlayers());
        if (snapshot.isEmpty()) {
            onSessionEnd();
            return;
        }
        // TODO: pick next player (covered in a future lesson, below is a temporary
        // scaffold that just picks the first active player)
        ServerThread chosen = snapshot.get(0); // simple scaffold: first active player
        currentTurnPlayerId = chosen.getClientId();

        startTurnTimer();
        broadcastGameMessage("Turn started for " + chosen.getDisplayName() + ". Use /turn <action> within "
                + TURN_SECONDS + "s.");
        LoggerUtil.INSTANCE.info("[GameServer] onTurnStart() end");
    }

    @Override
    protected synchronized void onTurnEnd() {
        LoggerUtil.INSTANCE.info("[GameServer] onTurnEnd() start");
        resetTurnTimer();
        currentTurnPlayerId = null;
        LoggerUtil.INSTANCE.info("[GameServer] onTurnEnd() end");
        // aia47 12/06/2026 Needed to close the round early once every eligible player
        // picked.
        if (phase == Phase.CHOOSING && allEligiblePlayersChose()) {
            onRoundEnd();
        }
    }

    @Override
    protected synchronized void onRoundEnd() {
        LoggerUtil.INSTANCE.info("[GameServer] onRoundEnd() start");
        // aia47 12/06/2026 Needed so the timer and the last pick can't both end the
        // round.
        if (phase != Phase.CHOOSING) {
            LoggerUtil.INSTANCE.info("[GameServer] Round already closed, skipping redundant onRoundEnd() call");
            return;
        }
        phase = Phase.EVALUATION;
        broadcastCurrentPhase();
        resetRoundTimer();
        broadcastGameMessage("Round " + roundNumber + " closed. Revealing choices...");

        // aia47 12/06/2026 Needed to eliminate players who didn't pick in time.
        for (ServerThread player : getSortedActivePlayers()) {
            if (player.isEliminated() || player.isAway() || player.getChoice() != null) {
                continue;
            }
            broadcastGameMessage(player.getDisplayName() + " didn't pick in time and is eliminated.");
            eliminate(player);
        }

        // aia47 12/06/2026 Needed to take one snapshot of picks so loop order can't
        // change results.
        List<ServerThread> fighters = getSortedActivePlayers().stream()
                .filter(p -> !p.isEliminated() && !p.isAway() && p.getChoice() != null)
                .collect(Collectors.toList());
        Map<Long, Choice> picks = new HashMap<>();
        for (ServerThread fighter : fighters) {
            picks.put(fighter.getClientId(), fighter.getChoice());
        }
        Set<ServerThread> defeated = new LinkedHashSet<>();

        // aia47 12/06/2026 Needed to battle neighbors in a ring (A-B, B-C, C-A).
        if (fighters.size() == 2) {
            battle(fighters.get(0), fighters.get(1), picks, defeated, true);
        } else if (fighters.size() > 2) {
            for (int i = 0; i < fighters.size(); i++) {
                ServerThread attacker = fighters.get(i);
                ServerThread defender = fighters.get((i + 1) % fighters.size());
                battle(attacker, defender, picks, defeated, false);
            }
        } else {
            broadcastGameMessage("Not enough players picked for a battle this round.");
        }

        // aia47 12/06/2026 Needed to apply eliminations only after every battle was
        // checked.
        for (ServerThread loser : defeated) {
            eliminate(loser);
        }

        LoggerUtil.INSTANCE.info("[GameServer] onRoundEnd() end");

        // aia47 12/06/2026 Needed to decide if there's a winner, a tie, or another
        // round.
        List<ServerThread> survivors = getSurvivors();
        if (survivors.size() == 1) {
            broadcastGameMessage(survivors.get(0).getDisplayName() + " is the last player standing and wins!");
            onSessionEnd();
        } else if (survivors.isEmpty()) {
            broadcastGameMessage("Everyone was eliminated. It's a tie!");
            onSessionEnd();
        } else {
            broadcastGameMessage(survivors.size() + " players remain. Next round starting.");
            onRoundStart();
        }
    }

    @Override
    protected synchronized void onSessionEnd() {
        LoggerUtil.INSTANCE.info("[GameServer] onSessionEnd() start");
        resetReadyTimer();
        resetTurnTimer();
        resetRoundTimer();

        currentTurnPlayerId = null;
        phase = Phase.INACTIVE;

        // aia47 12/06/2026 Needed to show a final scoreboard sorted by points.
        List<ServerThread> board = new ArrayList<>(getActivePlayers());
        board.sort(Comparator.comparingInt(ServerThread::getPoints).reversed()
                .thenComparingLong(ServerThread::getClientId));
        if (!board.isEmpty()) {
            StringBuilder sb = new StringBuilder("Final scoreboard:");
            int rank = 1;
            for (ServerThread player : board) {
                sb.append(String.format("%n%d. %s - %d points (%s)", rank++, player.getDisplayName(),
                        player.getPoints(), player.isEliminated() ? "eliminated" : "survived"));
            }
            broadcastGameMessage(sb.toString());
        }
        broadcastGameMessage("Game over!");

        // reset player data and sync changes to clients before clearing active players,
        // so that clients have a chance to update any relevant UI (like ready status)
        // before being removed from the session
        for (ServerThread player : board) {
            player.resetGameState();
        }
        // default client id is used as a reset trigger, no need to individually sync
        // resets for each property
        broadcastReadyStatus(Constants.DEFAULT_CLIENT_ID, false);
        clearActivePlayers();
        roundNumber = 0;

        broadcastCurrentPhase();
        broadcastGameMessage("Session ended. Type /ready to join the next session.");
        LoggerUtil.INSTANCE.info("[GameServer] onSessionEnd() end");
    }
    // end region for lifecycle hook implementations

    // start region for game helpers

    /**
     * Runs one matchup. Elimination happens on the defense check: the defender is
     * eliminated if the attacker's pick beats theirs. In a 2-player round the
     * loser is always eliminated.
     */
    // aia47 12/06/2026 Needed to score one matchup and mark the loser without
    // removing them yet.
    private void battle(ServerThread attacker, ServerThread defender, Map<Long, Choice> picks,
            Set<ServerThread> defeated, boolean headToHead) {
        Choice attack = picks.get(attacker.getClientId());
        Choice defense = picks.get(defender.getClientId());
        String result = String.format("%s (%s) vs %s (%s): ", attacker.getDisplayName(), attack.getDisplayName(),
                defender.getDisplayName(), defense.getDisplayName());
        if (attack == defense) {
            result += "tie, no points.";
        } else if (attack.beats(defense)) {
            attacker.setPoints(attacker.getPoints() + 1);
            broadcastPlayerPoints(attacker);
            defeated.add(defender);
            result += attacker.getDisplayName() + " wins the attack (+1 point). "
                    + defender.getDisplayName() + " is eliminated.";
        } else {
            defender.setPoints(defender.getPoints() + 1);
            broadcastPlayerPoints(defender);
            result += defender.getDisplayName() + " wins the defense (+1 point).";
            if (headToHead) {
                defeated.add(attacker);
                result += " " + attacker.getDisplayName() + " is eliminated.";
            }
        }
        broadcastGameMessage(result);
    }

    // aia47 12/06/2026 Needed to mark a player out and tell every client.
    private void eliminate(ServerThread player) {
        if (player.isEliminated()) {
            return;
        }
        player.setEliminated(true);
        broadcastEliminationStatus(player.getClientId(), true);
    }

    // aia47 12/06/2026 Needed so the ring order is the same every round (by client
    // id).
    private List<ServerThread> getSortedActivePlayers() {
        List<ServerThread> sorted = new ArrayList<>(getActivePlayers());
        sorted.sort(Comparator.comparingLong(ServerThread::getClientId));
        return sorted;
    }

    // aia47 12/06/2026 Needed for win checks; eliminated players don't count.
    private List<ServerThread> getSurvivors() {
        return getSortedActivePlayers().stream()
                .filter(p -> !p.isEliminated())
                .collect(Collectors.toList());
    }

    // aia47 12/06/2026 Needed to know when everyone who can pick has picked.
    private boolean allEligiblePlayersChose() {
        return getActivePlayers().stream()
                .filter(p -> !p.isEliminated() && !p.isAway())
                .allMatch(ServerThread::isTurnTaken);
    }

    // end region for game helpers

    // Start region for timer handlers ===================================

    private synchronized void startReadyTimer(boolean resetOnTry) {
        if (phase != Phase.READY) {
            return;
        }
        if (resetOnTry) {
            resetReadyTimer();
        }
        if (readyTimer == null) {
            // aia47 12/06/2026 Needed to lock Server first, like other game calls, so
            // timers can't deadlock.
            readyTimer = new TimedEvent(READY_SECONDS, () -> {
                synchronized (Server.INSTANCE) {
                    checkReadyStatus();
                }
            });
            readyTimer.setTickCallback(time -> LoggerUtil.INSTANCE.info("[GameServer] Ready timer: " + time));
            broadcastGameMessage(
                    "Ready check started. Session begins in " + READY_SECONDS + "s if enough players are ready.");
        }
    }

    private synchronized void resetReadyTimer() {
        if (readyTimer != null) {
            readyTimer.cancel();
            readyTimer = null;
        }
    }

    private synchronized void startRoundTimer() {
        // aia47 12/06/2026 Needed so an old round's timer can't close a new round.
        final TimedEvent timer = new TimedEvent(ROUND_SECONDS);
        timer.setExpireCallback(() -> onRoundTimerExpired(timer));
        timer.setTickCallback(time -> LoggerUtil.INSTANCE.info("[GameServer] Round timer: " + time));
        roundTimer = timer;
    }

    // aia47 12/06/2026 Needed to close the round when time runs out.
    private void onRoundTimerExpired(TimedEvent timer) {
        synchronized (Server.INSTANCE) {
            synchronized (this) {
                if (roundTimer != timer) {
                    return;
                }
                broadcastGameMessage("Time's up!");
                onRoundEnd();
            }
        }
    }

    private synchronized void resetRoundTimer() {
        if (roundTimer != null) {
            roundTimer.cancel();
            roundTimer = null;
        }
    }

    private synchronized void startTurnTimer() {
        turnTimer = new TimedEvent(TURN_SECONDS, this::onTurnEnd);
        turnTimer.setTickCallback(time -> LoggerUtil.INSTANCE.info("[GameServer] Turn timer: " + time));
    }

    private synchronized void resetTurnTimer() {
        if (turnTimer != null) {
            turnTimer.cancel();
            turnTimer = null;
        }
    }

    // End region for timer handlers ===================================
    private synchronized void checkReadyStatus() {
        if (phase != Phase.READY) {
            return;
        }
        if (getActivePlayerCount() >= MIN_PLAYERS_TO_START) {
            onSessionStart();
        } else {
            broadcastGameMessage("Ready check expired: not enough ready players.");
            onSessionEnd();
        }
    }

    // start region for handle*() methods called by Server

    /**
     * Handles a player's /pick. Validates it, stores the choice on the player,
     * confirms it privately, and announces only that the player picked.
     */
    // aia47 12/06/2026 Needed to accept and check a player's rock/paper/scissors
    // pick.
    protected synchronized void handlePick(ServerThread sender, String pick) {
        try {
            ValidationUtils.requireParticipating(isActivePlayer(sender));
            ValidationUtils.requirePhase(phase, Phase.CHOOSING);
            ValidationUtils.requireNotEliminated(sender.isEliminated());
            ValidationUtils.requireTurnNotTaken(sender.isTurnTaken());
            String code = ValidationUtils.requireValidTurnOption(pick);
            Choice choice = Choice.fromCode(code);

            // aia47 12/06/2026 Needed to store the confirmed pick on the server-side user.
            sender.setChoice(choice);
            sender.setTurnTaken(true);
            // aia47 12/06/2026 Needed so only the owner sees what they picked.
            unicastChoiceConfirmation(sender, choice);
            broadcastGameMessage(sender.getDisplayName() + " locked in a choice.");
            broadcastTurnStatus(sender.getClientId(), true);
            onTurnEnd();
        } catch (ValidationException e) {
            LoggerUtil.INSTANCE.warning("[GameServer] " + e.getMessage());
            unicastGameMessage(sender, e.getMessage());
        }
    }

    /**
     * Handles a player's ready action. Validates the action, registers them as an
     * active player, and starts the ready timer. Sends an error message back to the
     * player on failure.
     */
    public void handleReady(ServerThread sender) {
        try {
            ValidationUtils.requirePhaseAtMost(phase, Phase.READY);
            ValidationUtils.requireNotAlreadyReady(isActivePlayer(sender));

            if (phase == Phase.INACTIVE) {
                phase = Phase.READY;
                broadcastCurrentPhase();
            }

            sender.resetGameState();
            sender.setReady(true);
            if (addActivePlayer(sender)) {
                onPlayerJoined(sender);
            }

            broadcastReadyStatus(sender.getClientId(), true);
            broadcastGameMessage(sender.getDisplayName() + " is ready. (" + getActivePlayerCount() + " active)");
            startReadyTimer(false);
        } catch (ValidationException e) {
            LoggerUtil.INSTANCE.warning("[GameServer] " + e.getMessage());
            unicastGameMessage(sender, e.getMessage());
        }
    }

    // end region for handle*() methods called by Server

    // start region for helper methods to send data to clients

    private void broadcastPointsReset() { // optional reset for specific property, but we'll leverage the READY reset as
                                          // a full reset for simplicity in this example
        Server.INSTANCE.sendOrDisconnect(serverThread -> serverThread.sendPlayerPoints(Constants.DEFAULT_CLIENT_ID, 0));
    }

    private void broadcastPlayerPoints(ServerThread player) {
        if (player == null) {
            return;
        }
        Server.INSTANCE.sendOrDisconnect(
                serverThread -> serverThread.sendPlayerPoints(player.getClientId(), player.getPoints()));
    }

    private void unicastPlayerPoints(ServerThread target, long clientId, int points) {
        if (target == null) {
            return;
        }
        Server.INSTANCE.unicast(target, serverThread -> serverThread.sendPlayerPoints(clientId, points));
    }

    // aia47 12/06/2026 Needed to send the pick back to its owner only.
    private void unicastChoiceConfirmation(ServerThread target, Choice choice) {
        Server.INSTANCE.unicast(target, serverThread -> serverThread.sendChoiceConfirmation(choice));
    }

    // aia47 12/06/2026 Needed so every client updates who is eliminated.
    private void broadcastEliminationStatus(long clientId, boolean isEliminated) {
        Server.INSTANCE.sendOrDisconnect(serverThread -> serverThread.sendEliminationStatus(clientId, isEliminated));
    }

    // aia47 12/06/2026 Needed to sync eliminations to a client joining mid-game.
    private void unicastEliminationStatus(ServerThread target, long clientId, boolean isEliminated) {
        Server.INSTANCE.unicast(target, serverThread -> serverThread.sendEliminationStatus(clientId, isEliminated));
    }

    // aia47 12/06/2026 Needed so every client knows the round number.
    private void broadcastRoundNumber() {
        Server.INSTANCE.sendOrDisconnect(serverThread -> serverThread.sendRoundNumber(roundNumber));
    }

    // aia47 12/06/2026 Needed to sync the round number to a client joining
    // mid-game.
    private void unicastRoundNumber(ServerThread target) {
        Server.INSTANCE.unicast(target, serverThread -> serverThread.sendRoundNumber(roundNumber));
    }

    /**
     * Sends the current phase, round, and all existing active players' ready,
     * choice-submitted, points, and elimination state to a newly joined client.
     * Other players' actual choices are never sent.
     */
    private void unicastGameStateToJoiner(ServerThread joiner) {
        if (joiner == null) {
            return;
        }
        unicastCurrentPhase(joiner);
        // aia47 12/06/2026 Needed so late joiners see the current round.
        unicastRoundNumber(joiner);
        List<ServerThread> snapshot = new ArrayList<>(getActivePlayers());
        for (ServerThread player : snapshot) {
            if (player.getClientId() == joiner.getClientId()) {
                continue;
            }
            unicastReadyStatus(joiner, player.getClientId(), player.isReady());
            unicastTurnStatus(joiner, player.getClientId(), player.isTurnTaken());
            unicastPlayerPoints(joiner, player.getClientId(), player.getPoints());
            // aia47 12/06/2026 Needed so late joiners see who is eliminated (choices stay
            // private).
            unicastEliminationStatus(joiner, player.getClientId(), player.isEliminated());
        }
    }

    /** Sends the current game phase to all connected clients. */
    private void broadcastCurrentPhase() {
        Server.INSTANCE.sendOrDisconnect(serverThread -> serverThread.sendGamePhase(phase));
    }

    /** Sends the current game phase to a single client. */
    private void unicastCurrentPhase(ServerThread target) {
        Server.INSTANCE.unicast(target, serverThread -> serverThread.sendGamePhase(phase));
    }

    /** Notifies all connected clients of a player's ready status. */
    private void broadcastReadyStatus(long clientId, boolean isReady) {
        Server.INSTANCE.sendOrDisconnect(serverThread -> serverThread.sendReadyStatus(clientId, isReady));
    }

    /** Sends a player's ready status to a single client. */
    private void unicastReadyStatus(ServerThread target, long clientId, boolean isReady) {
        Server.INSTANCE.unicast(target, serverThread -> serverThread.sendReadyStatus(clientId, isReady));
    }

    /** Notifies all connected clients of a player's turn-taken status. */
    private void broadcastTurnStatus(long clientId, boolean hasTakenTurn) {
        Server.INSTANCE.sendOrDisconnect(serverThread -> serverThread.sendTurnStatus(clientId, hasTakenTurn));
    }

    /** Sends a player's turn-taken status to a single client. */
    private void unicastTurnStatus(ServerThread target, long clientId, boolean hasTakenTurn) {
        Server.INSTANCE.unicast(target, serverThread -> serverThread.sendTurnStatus(clientId, hasTakenTurn));
    }

    /** Sends a game message to all connected clients. */
    private void broadcastGameMessage(String message) {
        Server.INSTANCE.broadcast(null, GAME_TAG + message);
    }

    /** Sends a game message to a single client. */
    private void unicastGameMessage(ServerThread target, String message) {
        if (target == null) {
            return;
        }
        final String formatted = GAME_TAG + message;
        Server.INSTANCE.unicast(target, serverThread -> serverThread.sendMessage(formatted));
    }

    // end region for helper methods to send data to clients
}
