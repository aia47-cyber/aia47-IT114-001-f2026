package Project.Client;

/**
 * Recognized client-side commands.
 */
public enum Command {
    CONNECT("/connect"),
    DISCONNECT("/disconnect"),
    QUIT("/quit"),
    USERS("/users"),
    REVERSE("/reverse"),
    SET_NAME("/name"),
    READY("/ready"),
    VALIDATE_CLIENT("/togglecv"), // toggle client validation (for testing server-side validations)
    // aia47 12/06/2026 Main game command added (selection for rps)
    PICK("/pick");

    private final String trigger;

    Command(String trigger) {
        this.trigger = trigger;
    }

    /**
     * Returns the matching Command for the given input text, or null if none
     * matched.
     */
    public static Command fromText(String text) {
        if (text == null)
            return null;
        String lower = text.toLowerCase().trim();
        for (Command c : values()) {
            if (lower.equals(c.trigger) || lower.startsWith(c.trigger + " ")) {
                return c;
            }
        }
        return null;
    }
}
