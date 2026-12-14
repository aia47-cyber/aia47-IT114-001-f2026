package Project.Common;

public enum Phase {
    INACTIVE, // game session hasn't been triggered yet
    READY, // pre-setup phase
    // aia47 12/06/2026 Needed so players can only pick during the choosing phase.
    CHOOSING,
    EVALUATION,
}
