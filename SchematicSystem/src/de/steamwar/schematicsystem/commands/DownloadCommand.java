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

package de.steamwar.schematicsystem.commands;

import de.steamwar.command.SWCommand;
import de.steamwar.linkage.Linked;
import de.steamwar.result.Result;
import de.steamwar.schematicsystem.SchematicSystem;
import de.steamwar.schematicsystem.commands.schematiccommand.SchematicCommandUtils;
import de.steamwar.sql.*;
import de.steamwar.sql.SchematicData.ClipboardError;
import org.bukkit.entity.Player;

@Linked
public class DownloadCommand extends SWCommand {
    public DownloadCommand() {
        super("download", "/download");
    }

    @Register(help = true)
    public void genericCommand(Player player, String... args) {
        SteamwarUser user = SteamwarUser.get(player.getUniqueId());
        SchematicNode existing = SchematicNode.getSchematicNode(user.getId(), "//copy", (Integer) null);
        boolean newSchem = existing == null;
        SchematicNode copyNode = newSchem ? SchematicNode.createSchematicNode(user.getId(), "//copy", null, SchematicType.Normal.toDB(), "") : existing;

        Result<Void, ClipboardError> saved = SchematicData.saveFromPlayer(player, copyNode).onErr(error -> {
            if (newSchem) copyNode.delete();
        });

        switch (saved) {
            case Result.Ok(var ignored) -> SchematicCommandUtils.download(player, copyNode);
            case Result.Err(ClipboardError.NoClipboard()) -> SchematicSystem.MESSAGE.send("COMMAND_SAVE_CLIPBOARD_EMPTY", player);
            case Result.Err(var error) -> {
                SchematicSystem.MESSAGE.send("DOWNLOAD_ERROR", player);
                throw error.toException();
            }
        }
    }
}
