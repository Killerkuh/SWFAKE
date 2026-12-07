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

package de.steamwar.lobby;

import de.steamwar.linkage.Linked;
import de.steamwar.lobby.jumpandrun.JumpAndRun;
import de.steamwar.network.packets.PacketHandler;
import de.steamwar.network.NetworkSender;
import de.steamwar.network.packets.common.FightInfoPacket;
import de.steamwar.network.packets.common.PlayerLocationsPacket;
import de.steamwar.network.packets.server.ReportLocationsPacket;
import de.steamwar.network.packets.server.StartingServerPacket;
import de.steamwar.sql.SteamwarUser;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.util.Objects;

@Linked
public class LobbyPacketHandler extends PacketHandler {

    private boolean reportingLocations = false;

    @Handler
    public void handleFightserver(FightInfoPacket packet) {
        Fightserver.newFightInfo(packet);
    }

    @Handler
    public void serverStarting(StartingServerPacket packet) {
        Player player = Objects.requireNonNull(Bukkit.getPlayer(SteamwarUser.byId(packet.getUser()).getUUID()));
        player.teleport(LobbySystem.config().getWaitingHallSpawn(), PlayerTeleportEvent.TeleportCause.PLUGIN);
        if (JumpAndRun.isPlayerInJumpAndRun(player)) {
            JumpAndRun.reset(player);
        }
    }

    @Handler
    public void reportLocations(ReportLocationsPacket packet) {
        if (reportingLocations) return;

        reportingLocations = true;
        Bukkit.getScheduler().runTaskTimer(LobbySystem.getInstance(), () -> NetworkSender.send(new PlayerLocationsPacket(Bukkit.getOnlinePlayers().stream()
                .map(player -> {
                    Location location = player.getLocation();
                    return new PlayerLocationsPacket.PlayerLocation(player.getUniqueId(), location.getX(), location.getY(), location.getZ(), location.getYaw(), location.getPitch());
                }).toList())), 0, 10);
    }

    @Handler
    public void restoreLocations(PlayerLocationsPacket packet) {
        World world = Bukkit.getWorlds().get(0);
        for (PlayerLocationsPacket.PlayerLocation entry : packet.getLocations()) {
            Player player = Bukkit.getPlayer(entry.player());
            Location location = new Location(world, entry.x(), entry.y(), entry.z(), entry.yaw(), entry.pitch());
            if (player == null || !isFree(location)) continue;

            player.teleport(location, PlayerTeleportEvent.TeleportCause.PLUGIN);
        }
    }

    private static boolean isFree(Location location) {
        return location.getWorld().getWorldBorder().isInside(location)
                && location.getBlock().isPassable()
                && location.clone().add(0, 1, 0).getBlock().isPassable();
    }
}
