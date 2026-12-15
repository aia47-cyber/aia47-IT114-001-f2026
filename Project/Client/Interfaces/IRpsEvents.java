package Project.Client.Interfaces;

import Project.Common.Choice;

/**
 * Rock-Paper-Scissors specific callbacks: settings, the round number, and the
 * local player's own confirmed pick.
 */
// aia47 12/14/2026 Needed so the UI can react to RPS settings,
// rounds and your own pick.
public interface IRpsEvents extends IGameFlowEvents {
    /**
     * Called when the session creator or their RPS-5/cooldown settings change.
     */
    default void onSettingsUpdated(long creatorId, boolean rps5Enabled, boolean cooldownEnabled) {
        // intentional no-op; keeps this callback optional
    }

    /**
     * Called when the round number changes.
     */
    default void onRoundUpdated(int round) {
        // intentional no-op; keeps this callback optional
    }

    /**
     * Called when the server confirms your pick, or null when a new round clears
     * it.
     */
    default void onLocalChoiceUpdated(Choice choice) {
        // intentional no-op; keeps this callback optional
    }
}
