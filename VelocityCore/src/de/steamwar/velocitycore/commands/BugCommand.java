/*
 *   This file is a part of the SteamWar software.
 *
 *   Copyright (C) 2025 SteamWar.de-Serverteam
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
import de.steamwar.linkage.Linked;
import de.steamwar.messages.Chatter;
import de.steamwar.persistent.Subserver;
import de.steamwar.sql.BugReport;

@Linked
public class BugCommand extends SWCommand {
    public BugCommand() {
        super("bug");
    }

    @Register
    public void bugMessage(Chatter sender, String... message) {
        int id = BugReport.create(
                sender.withPlayerOrOffline(player -> player.getCurrentServer().map(connection -> connection.getServerInfo().getName()).orElse("offline"), () -> "offline"),
                sender.user(),
                String.join(" ", message),
                ""
        );
        sender.system("BUG_MESSAGE", id);

        if (Subserver.isArena(Subserver.getSubserver(sender.getPlayer()))) {
            sender.getPlayer().spoofChatInput("/techhiderbug");
        }
    }
}
