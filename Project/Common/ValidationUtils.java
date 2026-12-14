package Project.Common;

import Project.Exceptions.AlreadyReadyException;
import Project.Exceptions.BlankValidationException;
import Project.Exceptions.ConditionValidationException;
import Project.Exceptions.DuplicateTurnChoiceException;
import Project.Exceptions.InvalidGamePhaseException;
import Project.Exceptions.InvalidTurnOptionException;
import Project.Exceptions.NullValidationException;
import Project.Exceptions.PlayerNotParticipatingException;

public final class ValidationUtils {

    private static final String DEFAULT_TRUE_MESSAGE = "That action isn't allowed right now.";
    private static final String DEFAULT_NULL_MESSAGE = "Some required data is missing. Please try again.";
    private static final String DEFAULT_BLANK_MESSAGE = "Please enter a value.";
    private static final String DEFAULT_PHASE_READY_MESSAGE = "You can only do that while the game is waiting for players.";
    // aia47 12/06/2026 Needed so the error matches the choosing phase.
    private static final String DEFAULT_PHASE_CHOOSING_MESSAGE = "You can only pick during the choosing phase.";
    private static final String DEFAULT_PHASE_MESSAGE = "That action isn't available right now.";
    private static final String DEFAULT_PARTICIPATING_MESSAGE = "You need to be ready before you can do that.";
    private static final String DEFAULT_ALREADY_READY_MESSAGE = "You're already marked ready for this session.";
    private static final String DEFAULT_TURN_TAKEN_MESSAGE = "You already made your choice for this round.";
    private static final String DEFAULT_CURRENT_PLAYER_MESSAGE = "Please wait for your turn.";
    // aia47 12/06/2026 Needed to explain the valid picks.
    private static final String DEFAULT_TURN_OPTION_MESSAGE = "Please pick r (rock), p (paper), or s (scissors).";
    private static final String DEFAULT_ELIMINATED_MESSAGE = "You were eliminated and can't pick until the next session.";

    private ValidationUtils() {
    }

    public static void requireTrue(boolean condition) throws ConditionValidationException {
        requireTrue(condition, DEFAULT_TRUE_MESSAGE);
    }

    public static void requireTrue(boolean condition, String errorMessage) throws ConditionValidationException {
        if (!condition) {
            throw new ConditionValidationException(errorMessage);
        }
    }

    public static <T> T requireNonNull(T value) throws NullValidationException {
        return requireNonNull(value, DEFAULT_NULL_MESSAGE);
    }

    public static <T> T requireNonNull(T value, String errorMessage) throws NullValidationException {
        if (value == null) {
            throw new NullValidationException(errorMessage);
        }
        return value;
    }

    public static String requireNotBlank(String value) throws BlankValidationException {
        return requireNotBlank(value, DEFAULT_BLANK_MESSAGE);
    }

    public static String requireNotBlank(String value, String errorMessage) throws BlankValidationException {
        if (value == null || value.isBlank()) {
            throw new BlankValidationException(errorMessage);
        }
        return value;
    }

    public static Phase requirePhase(Phase actual, Phase expected)
            throws InvalidGamePhaseException {
        String errorMessage = DEFAULT_PHASE_MESSAGE;
        if (expected == Phase.READY) {
            errorMessage = DEFAULT_PHASE_READY_MESSAGE;
        } else if (expected == Phase.CHOOSING) {
            errorMessage = DEFAULT_PHASE_CHOOSING_MESSAGE;
        }
        return requirePhase(actual, expected, errorMessage);
    }

    public static Phase requirePhase(Phase actual, Phase expected, String errorMessage)
            throws InvalidGamePhaseException {
        if (actual != expected) {
            throw new InvalidGamePhaseException(errorMessage);
        }
        return actual;
    }

    public static Phase requirePhaseAtMost(Phase actual, Phase maxPhase)
            throws InvalidGamePhaseException {
        String errorMessage = DEFAULT_PHASE_READY_MESSAGE;
        if (actual.compareTo(maxPhase) > 0) {
            throw new InvalidGamePhaseException(errorMessage);
        }
        return actual;
    }

    public static void requireParticipating(boolean participating)
            throws PlayerNotParticipatingException {
        requireParticipating(participating, DEFAULT_PARTICIPATING_MESSAGE);
    }

    public static void requireParticipating(boolean participating, String errorMessage)
            throws PlayerNotParticipatingException {
        if (!participating) {
            throw new PlayerNotParticipatingException(errorMessage);
        }
    }

    public static void requireNotAlreadyReady(boolean alreadyReady)
            throws AlreadyReadyException {
        requireNotAlreadyReady(alreadyReady, DEFAULT_ALREADY_READY_MESSAGE);
    }

    public static void requireNotAlreadyReady(boolean alreadyReady, String errorMessage)
            throws AlreadyReadyException {
        if (alreadyReady) {
            throw new AlreadyReadyException(errorMessage);
        }
    }

    public static void requireTurnNotTaken(boolean turnTaken)
            throws DuplicateTurnChoiceException {
        requireTurnNotTaken(turnTaken, DEFAULT_TURN_TAKEN_MESSAGE);
    }

    public static void requireTurnNotTaken(boolean turnTaken, String errorMessage)
            throws DuplicateTurnChoiceException {
        if (turnTaken) {
            throw new DuplicateTurnChoiceException(errorMessage);
        }
    }

    public static void requireCurrentPlayer(Long currentTurnPlayerId,
            long senderClientId) throws ConditionValidationException {
        requireCurrentPlayer(currentTurnPlayerId, senderClientId, DEFAULT_CURRENT_PLAYER_MESSAGE);
    }

    public static void requireCurrentPlayer(Long currentTurnPlayerId,
            long senderClientId,
            String errorMessage) throws ConditionValidationException {
        if (currentTurnPlayerId == null || currentTurnPlayerId.longValue() != senderClientId) {
            throw new ConditionValidationException(errorMessage);
        }
    }

    public static String requireValidTurnOption(String value)
            throws InvalidTurnOptionException {
        return requireValidTurnOption(value, DEFAULT_TURN_OPTION_MESSAGE);
    }

    public static String requireValidTurnOption(String value, String errorMessage)
            throws InvalidTurnOptionException {
        // aia47 12/06/2026 Needed to only allow r, p, or s (or the full word).
        Choice choice = Choice.fromCode(value);
        if (choice == null) {
            throw new InvalidTurnOptionException(errorMessage);
        }
        return choice.getCode();
    }

    // aia47 12/06/2026 Needed to stop eliminated players from picking.
    public static void requireNotEliminated(boolean eliminated) throws ConditionValidationException {
        requireNotEliminated(eliminated, DEFAULT_ELIMINATED_MESSAGE);
    }

    public static void requireNotEliminated(boolean eliminated, String errorMessage)
            throws ConditionValidationException {
        if (eliminated) {
            throw new ConditionValidationException(errorMessage);
        }
    }
}