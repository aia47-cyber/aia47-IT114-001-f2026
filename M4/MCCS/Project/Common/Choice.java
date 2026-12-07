package Project.Common;

// The Rok Paper Scissors options that can be picked
// aia47 12/06/2026 Needed to hold the r/p/s options and which one beats which.
public enum Choice {
    ROCK("r"),
    PAPER("p"),
    SCISSORS("s");

    private final String code;

    Choice(String code) {
        this.code = code;
    }

    public String getCode() {
        return code;
    }

    /**
     * Returns the matching Choice for r/p/s (or the full word), or null if none
     * matched.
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
    public boolean beats(Choice other) {
        return (this == ROCK && other == SCISSORS)
                || (this == PAPER && other == ROCK)
                || (this == SCISSORS && other == PAPER);
    }

    public String getDisplayName() {
        return name().charAt(0) + name().substring(1).toLowerCase();
    }
}
