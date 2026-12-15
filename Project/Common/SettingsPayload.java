package Project.Common;

/**
 * Carries the session settings. The base clientId field holds the session
 * creator's id (DEFAULT_CLIENT_ID when there's no session).
 */
// aia47 12/14/2026 Needed to send the creator's RPS-5 and cooldown toggles.
public class SettingsPayload extends Payload {
    private boolean rps5Enabled;
    private boolean cooldownEnabled;

    public SettingsPayload() {
        setPayloadType(PayloadType.SETTINGS);
    }

    public boolean isRps5Enabled() {
        return rps5Enabled;
    }

    public void setRps5Enabled(boolean rps5Enabled) {
        this.rps5Enabled = rps5Enabled;
    }

    public boolean isCooldownEnabled() {
        return cooldownEnabled;
    }

    public void setCooldownEnabled(boolean cooldownEnabled) {
        this.cooldownEnabled = cooldownEnabled;
    }

    @Override
    public String toString() {
        return super.toString() + String.format(" RPS5 [%s] Cooldown [%s]", rps5Enabled, cooldownEnabled);
    }
}
