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

package de.steamwar.lobby;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.configuration.serialization.ConfigurationSerializable;
import org.bukkit.configuration.serialization.ConfigurationSerialization;

import java.util.HashMap;
import java.util.Map;

/**
 * Deserializes locations whose world is not loaded into the lobby world. Velocity runs the lobby world under the
 * name of the lobby server (LobbyA, LobbyB), while the config refers to the world by the name of the template.
 */
public final class LobbyLocation implements ConfigurationSerializable {

    private LobbyLocation() {
    }

    static void register() {
        ConfigurationSerialization.registerClass(LobbyLocation.class, Location.class.getName());
    }

    public static Location deserialize(Map<String, Object> args) {
        Object world = args.get("world");
        if (world != null && Bukkit.getWorld((String) world) == null) {
            args = new HashMap<>(args);
            args.put("world", Bukkit.getWorlds().get(0).getName());
        }

        return Location.deserialize(args);
    }

    @Override
    public Map<String, Object> serialize() {
        throw new UnsupportedOperationException("Only used to deserialize locations");
    }
}
