package Project.Common;

public class User {
    private long clientId = Constants.DEFAULT_CLIENT_ID;
    private String clientName;
    private boolean ready;
    private boolean turnTaken;
    // aia47 12/06/2026 Needed to store the player's pick for the round.
    private Choice choice = null;
    // aia47 12/06/2026 Needed to keep eliminated players out of picks and win
    // checks.
    private boolean eliminated = false;
    // aia47 12/06/2026 Needed so away players aren't eliminated for missing a pick.
    private boolean away = false;
    // aia47 12/14/2026 Needed for the cooldown: the pick confirmed in the previous
    // round.
    private Choice lastChoice = null;
    private int points = 0;

    public User() {
    }

    public User(long clientId, String clientName) {
        this.clientId = clientId;
        this.clientName = clientName;
    }

    /**
     * @return the clientId
     */
    public long getClientId() {
        return clientId;
    }

    /**
     * @return the points
     */
    public int getPoints() {
        return points;
    }

    /**
     * @param points the points to set
     */
    public void setPoints(int points) {
        this.points = points;
    }

    public Choice getChoice() {
        return choice;
    }

    public void setChoice(Choice choice) {
        this.choice = choice;
    }

    public boolean isEliminated() {
        return eliminated;
    }

    public void setEliminated(boolean eliminated) {
        this.eliminated = eliminated;
    }

    public Choice getLastChoice() {
        return lastChoice;
    }

    public void setLastChoice(Choice lastChoice) {
        this.lastChoice = lastChoice;
    }

    public boolean isAway() {
        return away;
    }

    public void setAway(boolean away) {
        this.away = away;
    }

    /**
     * @param clientId the clientId to set
     */
    public void setClientId(long clientId) {
        this.clientId = clientId;
    }

    /**
     * @return the username
     */
    public String getClientName() {
        return clientName;
    }

    /**
     * @param username the username to set
     */
    public void setClientName(String username) {
        this.clientName = username;
    }

    public String getDisplayName() {
        return String.format("%s#%s", this.clientName, this.clientId);
    }

    public boolean isReady() {
        return ready;
    }

    public void setReady(boolean ready) {
        this.ready = ready;
    }

    public boolean isTurnTaken() {
        return turnTaken;
    }

    public void setTurnTaken(boolean turnTaken) {
        this.turnTaken = turnTaken;
    }

    public void resetGameState() {
        this.ready = false;
        this.turnTaken = false;
        // aia47 12/06/2026 Needed so each new session starts clean.
        this.choice = null;
        this.eliminated = false;
        // aia47 12/14/2026 Needed so a new session starts with no cooldown; away stays
        // since it's per connection.
        this.lastChoice = null;
        this.points = 0;
    }

    public void reset() {
        this.clientId = Constants.DEFAULT_CLIENT_ID;
        this.clientName = null;
        this.away = false;
        resetGameState();
    }
}
