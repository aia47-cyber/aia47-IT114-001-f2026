package Project.Common;

/**
 * Carries a countdown update: which timer and how many seconds are left.
 */
// aia47 12/14/2026 Needed to sync the round and ready countdowns to every
// client.
public class TimerPayload extends Payload {
    private TimerType timerType;
    private int secondsRemaining;

    public TimerPayload() {
        setPayloadType(PayloadType.TIMER);
    }

    public TimerType getTimerType() {
        return timerType;
    }

    public void setTimerType(TimerType timerType) {
        this.timerType = timerType;
    }

    public int getSecondsRemaining() {
        return secondsRemaining;
    }

    public void setSecondsRemaining(int secondsRemaining) {
        this.secondsRemaining = secondsRemaining;
    }

    @Override
    public String toString() {
        return super.toString() + String.format(" Timer [%s] Seconds [%d]", timerType, secondsRemaining);
    }
}
