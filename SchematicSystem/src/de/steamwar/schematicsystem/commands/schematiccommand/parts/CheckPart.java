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

package de.steamwar.schematicsystem.commands.schematiccommand.parts;

import com.sk89q.worldedit.*;
import com.sk89q.worldedit.bukkit.BukkitPlayer;
import com.sk89q.worldedit.bukkit.BukkitWorld;
import com.sk89q.worldedit.extent.clipboard.BlockArrayClipboard;
import com.sk89q.worldedit.extent.clipboard.Clipboard;
import com.sk89q.worldedit.session.ClipboardHolder;
import de.steamwar.command.AbstractSWCommand;
import de.steamwar.command.SWCommand;
import de.steamwar.linkage.Linked;
import de.steamwar.result.Result;
import de.steamwar.schematicsystem.SchematicSystem;
import de.steamwar.schematicsystem.autocheck.AutoChecker;
import de.steamwar.schematicsystem.autocheck.AutoCheckerResult;
import de.steamwar.schematicsystem.commands.schematiccommand.SchematicCommand;
import de.steamwar.sql.GameModeConfig;
import de.steamwar.sql.SchematicData;
import de.steamwar.sql.SchematicNode;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.logging.Level;

import static de.steamwar.schematicsystem.commands.schematiccommand.SchematicCommandUtils.check;

@AbstractSWCommand.PartOf(SchematicCommand.class)
@Linked
public class CheckPart extends SWCommand {
    public CheckPart() {
        super(null);
    }

    @Register("check")
    public void checkCommand(Player player, @Validator("isOwnerSchematicValidator") SchematicNode node, GameModeConfig<Material, String> type) {
        switch (SchematicData.loadLatest(node)) {
            case Result.Ok(var clipboard) -> check(player, clipboard, type, node.getName(), false);
            case Result.Err(var error) -> SchematicSystem.MESSAGE.send("UTIL_LOAD_ERROR", player);
        }
    }

    @Register(value = {"check", "clipboard"})
    public void checkClipboardCommand(Player player, @ErrorMessage("UTIL_CHECK_TYPE_NOT_FOUND") GameModeConfig<Material, String> type) {
        switch (clipboardOf(player)) {
            case Result.Ok(var clipboard) -> check(player, clipboard, type, "clipboard", false);
            case Result.Err(var e) -> SchematicSystem.MESSAGE.send("COMMAND_CHECK_CLIPBOARD_EMPTY", player);
        }
    }

    @Register(value = {"check", "selection"})
    public void checkSelectionCommand(Player player, @ErrorMessage("UTIL_CHECK_TYPE_NOT_FOUND") GameModeConfig<Material, String> type) {
        Result.catchingVoid(WorldEditException.class, () -> {
            Clipboard clipboard = new BlockArrayClipboard(WorldEdit.getInstance().getSessionManager().findByName(player.getName()).getSelection(new BukkitWorld(player.getWorld())));
            EditSession editSession = WorldEdit.getInstance().getEditSessionFactory().getEditSession(new BukkitWorld(player.getWorld()), -1);

            SchematicCommand.createCopy(editSession, clipboard);

            check(player, clipboard, type, "selection", false);
        }).onErr(e -> SchematicSystem.MESSAGE.send(e instanceof IncompleteRegionException ? "COMMAND_CHECK_SELECTION_INCOMPLETE" : "COMMAND_SAVE_ERROR", player));
    }

    @Register("fix")
    public void fixSchematicCommand(Player player, @ErrorMessage("UTIL_CHECK_TYPE_NOT_FOUND") GameModeConfig<Material, String> type) {
        if (!(clipboardOf(player) instanceof Result.Ok(var clipboard))) {
            SchematicSystem.MESSAGE.send("COMMAND_CHECK_CLIPBOARD_EMPTY", player);
            return;
        }
        AutoCheckerResult result = AutoChecker.impl.check(clipboard, type);
        if (result.isOk()) {
            SchematicSystem.MESSAGE.send("COMMAND_FIX_OK", player);
            return;
        }
        Result.catchingVoid(Exception.class, () -> {
            Clipboard fixed = SchematicCommand.fixClipboard(clipboard, result, type);
            WorldEdit.getInstance().getSessionManager().get(new BukkitPlayer(player)).setClipboard(new ClipboardHolder(fixed));
            AutoCheckerResult after = AutoChecker.impl.check(fixed, type);
            if (after.isOk()) {
                SchematicSystem.MESSAGE.send("COMMAND_FIX_DONE", player);
            } else {
                after.sendErrorMessage(player, SchematicSystem.MESSAGE.parse("COMMAND_FIX_MANUAL", player));
                SchematicSystem.MESSAGE.send("COMMAND_FIX_COULD_NOT_FIX", player);
            }
        }).onErr(e -> {
            SchematicSystem.MESSAGE.send("COMMAND_FIX_ERROR", player);
            SchematicSystem.getInstance().getLogger().log(Level.SEVERE, e.getMessage(), e);
        });
    }

    private static Result<Clipboard, EmptyClipboardException> clipboardOf(Player player) {
        return Result.catching(EmptyClipboardException.class, () -> WorldEdit.getInstance().getSessionManager().findByName(player.getName()).getClipboard().getClipboard());
    }
}
