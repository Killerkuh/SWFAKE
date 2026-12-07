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

package de.steamwar.bausystem.features.world;

import de.steamwar.bausystem.Permission;
import de.steamwar.linkage.Linked;
import de.steamwar.result.Result;
import de.steamwar.sql.NodeData;
import de.steamwar.sql.SchematicData;
import de.steamwar.sql.SchematicNode;
import de.steamwar.sql.SteamwarUser;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

@Linked
public class ClipboardListener implements Listener {

    private static final String CLIPBOARD_SCHEMNAME = "//copy";

    @EventHandler
    public void onLogin(PlayerJoinEvent e) {
        if (!Permission.SUPERVISOR.hasPermission(e.getPlayer())) return;

        Result<SchematicNode, Exception> stored = Result.catching(Exception.class, () -> SchematicNode.getSchematicNode(SteamwarUser.get(e.getPlayer().getUniqueId()).getId(), CLIPBOARD_SCHEMNAME, (Integer) null));
        if (!(stored instanceof Result.Ok(var schematic)) || schematic == null) return;

        // Delete what cannot be loaded, players do all kind of stuff with schematics.... like massively oversized schems
        SchematicData.of(schematic)
                .flatMap(data -> data.loadToPlayer(e.getPlayer()))
                .onErr(error -> schematic.delete());
    }

    @EventHandler
    public void onLogout(PlayerQuitEvent e) {
        if (!Permission.SUPERVISOR.hasPermission(e.getPlayer())) return;

        SchematicNode existing = SchematicNode.getSchematicNode(SteamwarUser.get(e.getPlayer().getUniqueId()).getId(), CLIPBOARD_SCHEMNAME, (Integer) null);
        boolean newSchem = existing == null;
        SchematicNode schematic = newSchem ? SchematicNode.createSchematic(SteamwarUser.get(e.getPlayer().getUniqueId()).getId(), CLIPBOARD_SCHEMNAME, null) : existing;

        // Errors are dropped on purpose, as before: a player leaving with no clipboard is normal.
        Result.catchingVoid(Exception.class, () -> NodeData.get(schematic).forEach(NodeData::delete))
                .<SchematicData.ClipboardError>mapErr(SchematicData.ClipboardError.Failed::new)
                .flatMap(ignored -> SchematicData.saveFromPlayer(e.getPlayer(), schematic))
                .onErr(error -> {
                    if (newSchem) schematic.delete();
                });
    }
}
