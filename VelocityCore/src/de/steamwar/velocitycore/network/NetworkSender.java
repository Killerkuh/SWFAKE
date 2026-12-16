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

package de.steamwar.velocitycore.network;

import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.messages.ChannelIdentifier;
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import de.steamwar.network.packets.NetworkPacket;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;

@UtilityClass
public class NetworkSender {

    private static final ChannelIdentifier swBridge = MinecraftChannelIdentifier.create("sw", "bridge");

    @SneakyThrows
    public static void send(Player player, NetworkPacket packet) {
        player.getCurrentServer().ifPresent(server -> {
            try {
                server.sendPluginMessage(swBridge, packet.serialize());
            } catch (IllegalStateException e) {
                // The player is switching servers or leaving, the backend connection is already closed and the
                // packet has no receiver
            }
        });
    }

    public static void send(RegisteredServer server, NetworkPacket packet) {
        server.sendPluginMessage(swBridge, packet.serialize());
    }
}
