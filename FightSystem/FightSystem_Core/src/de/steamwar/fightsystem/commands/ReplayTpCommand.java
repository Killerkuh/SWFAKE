/*
 * This file is a part of the SteamWar software.
 *
 * Copyright (C) 2026  SteamWar.de-Serverteam
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package de.steamwar.fightsystem.commands;

import de.steamwar.command.PreviousArguments;
import de.steamwar.command.TypeMapper;
import de.steamwar.entity.RPlayer;
import de.steamwar.fightsystem.ArenaMode;
import de.steamwar.fightsystem.Config;
import de.steamwar.fightsystem.record.PacketProcessor;
import de.steamwar.fightsystem.states.FightState;
import de.steamwar.linkage.Linked;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.Collection;
import java.util.Collections;

@Linked
public class ReplayTpCommand extends FightSWCommand {

    public ReplayTpCommand() {
        super(ArenaMode.Test, FightState.All, "replaytp");
    }

    @Register(description = "REPLAYTP_HELP")
    public void execute(Player player, RPlayer target) {
        Location location = player.getLocation();
        player.teleport(new Location(Config.world, target.getX(), target.getY(), target.getZ(), location.getYaw(), location.getPitch()));
    }

    @ClassMapper(value = RPlayer.class, local = true)
    public TypeMapper<RPlayer> replayPlayerMapper() {
        return new TypeMapper<>() {
            @Override
            public RPlayer map(CommandSender commandSender, PreviousArguments previousArguments, String s) {
                if (!PacketProcessor.isReplaying()) return null;

                return PacketProcessor.currentReplay().getPlayer(s).orElse(null);
            }

            @Override
            public Collection<String> tabCompletes(CommandSender sender, PreviousArguments previousArguments, String s) {
                if (!PacketProcessor.isReplaying()) return Collections.emptyList();

                return PacketProcessor.currentReplay().getPlayerNames();
            }
        };
    }
}
