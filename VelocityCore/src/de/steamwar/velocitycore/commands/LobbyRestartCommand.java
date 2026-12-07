/*
 *   This file is a part of the SteamWar software.
 *
 *   Copyright (C) 2026 SteamWar.de-Serverteam
 *
 *   This program is free software: you can redistribute it and/or modify
 *   it under the terms of the GNU Affero General Public License as published by
 *   the Free Software Foundation, either version 3 of the License, or
 *   (at your option) any later version.
 *
 *   This program is distributed in the hope that it will be useful,
 *   but WITHOUT ANY WARRANTY; without even the implied warranty of
 *   MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 *   GNU Affero General Public License for more details.
 *
 *   You should have received a copy of the GNU Affero General Public License
 *   along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */


package de.steamwar.velocitycore.commands;

import de.steamwar.command.SWCommand;
import de.steamwar.linkage.EventMode;
import de.steamwar.linkage.Linked;
import de.steamwar.messages.Chatter;
import de.steamwar.sql.UserPerm;
import de.steamwar.velocitycore.LobbyManager;

@Linked
@EventMode(false)
public class LobbyRestartCommand extends SWCommand {

    public LobbyRestartCommand() {
        super("lobbyrestart", UserPerm.ADMINISTRATION);
    }

    @Register(description = "LOBBY_RESTART_USAGE", noTabComplete = true)
    public void restart(Chatter sender) {
        if (LobbyManager.restart(sender)) {
            sender.system("LOBBY_RESTART_STARTED");
        } else {
            sender.system("LOBBY_RESTART_ALREADY");
        }
    }
}
