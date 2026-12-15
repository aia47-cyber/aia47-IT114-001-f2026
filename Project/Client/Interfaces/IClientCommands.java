package Project.Client.Interfaces;

import Project.Common.Choice;
import Project.Exceptions.ValidationException;

public interface IClientCommands {
    boolean connectToServer(String host, int port, String name);

    void disconnectFromServer();

    void sendChatMessage(String text);

    void sendReadySignal() throws ValidationException;

    // aia47 12/14/2026 Needed so the Rock/Paper/Scissors buttons can send a pick.
    void sendPickChoice(Choice choice) throws ValidationException;

    // aia47 12/14/2026 Needed so the creator's checkboxes can change the settings.
    void sendSettings(boolean rps5Enabled, boolean cooldownEnabled) throws ValidationException;

    void setDisplayName(String name);

    void sendAwayToggle() throws ValidationException;
}
