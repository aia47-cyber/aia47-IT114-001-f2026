package Project.Common;

/**
 * The Rock-Paper-Scissors options a player can pick.
 */
// aia47 12/06/2026 Needed to hold the r/p/s options and which one beats which.
public enum Choice {
    ROCK("r", false),
    PAPER("p", false),
    SCISSORS("s", false),
    // aia47 12/14/2026 Needed for the RPS-5 option; only allowed when the creator
    // turns it on.
    LIZARD("l", true),
    SPOCK("k", true);

    private final String code;
    private final boolean rps5Only;

    Choice(String code, boolean rps5Only) {
        this.code = code;
        this.rps5Only = rps5Only;
    }

    public String getCode() {
        return code;
    }

    // aia47 12/14/2026 Needed so Lizard and Spock are only allowed when RPS-5 is
    // on.
    public boolean isAllowed(boolean rps5Enabled) {
        return !rps5Only || rps5Enabled;
    }

    /**
     * Returns the matching Choice for its letter (or the full word), or null if
     * none matched.
     */
    // aia47 12/06/2026 Needed to turn the /pick text into a choice.
    public static Choice fromCode(String text) {
        if (text == null) {
            return null;
        }
        String normalized = text.trim().toLowerCase();
        for (Choice c : values()) {
            if (c.code.equals(normalized) || c.name().equalsIgnoreCase(normalized)) {
                return c;
            }
        }
        return null;
    }

    // aia47 12/06/2026 Needed to decide who wins a battle.
    // aia47 12/14/2026 Needed to add the RPS-5 matchups (each choice beats two
    // others).
    public boolean beats(Choice other) {
        switch (this) {
            case ROCK:
                return other == SCISSORS || other == LIZARD;
            case PAPER:
                return other == ROCK || other == SPOCK;
            case SCISSORS:
                return other == PAPER || other == LIZARD;
            case LIZARD:
                return other == PAPER || other == SPOCK;
            case SPOCK:
                return other == SCISSORS || other == ROCK;
            default:
                return false;
        }
    }

    public String getDisplayName() {
        return name().charAt(0) + name().substring(1).toLowerCase();
    }
}
