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

package de.steamwar.network;

import de.steamwar.core.Core;
import de.steamwar.network.packets.NetworkPacket;
import lombok.SneakyThrows;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerRegisterChannelEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class NetworkSender implements Listener {

    private static final String CHANNEL = "sw:bridge";
    private static List<NetworkPacket> queued = new ArrayList<>();

    static {
        Bukkit.getPluginManager().registerEvents(new NetworkSender(), Core.getInstance());
    }

    private NetworkSender() {
    }

    @EventHandler
    public void onPlayerRegisterChannel(PlayerRegisterChannelEvent event) {
        if (!event.getChannel().equals(CHANNEL)) {
            return;
        }
        Bukkit.getScheduler().runTask(Core.getInstance(), () -> {
            queued.forEach(NetworkSender::send);
            queued.clear();
        });
    }

    public static void sendOrQueue(NetworkPacket packet) {
        // Plugin messages to players that have not registered the channel yet are dropped silently
        Optional<Player> player = connectedPlayer();
        if (player.isPresent()) {
            send(packet, player.get());
        } else {
            queued.add(packet);
        }
    }

    public static void send(NetworkPacket packet) {
        connectedPlayer().or(() -> Bukkit.getOnlinePlayers().stream().map(Player.class::cast).findAny()).ifPresent(player -> send(packet, player));
    }

    private static Optional<Player> connectedPlayer() {
        return Bukkit.getOnlinePlayers().stream().filter(player -> player.getListeningPluginChannels().contains(CHANNEL)).map(Player.class::cast).findAny();
    }

    @SneakyThrows
    public static void send(NetworkPacket packet, Player player) {
        player.sendPluginMessage(Core.getInstance(), CHANNEL, packet.serialize());
    }
}
