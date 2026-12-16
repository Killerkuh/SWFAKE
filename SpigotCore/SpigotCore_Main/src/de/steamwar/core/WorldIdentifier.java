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

package de.steamwar.core;

import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

/**
 * Sets the dimension key clients get for this server's world (login, respawn, dimension change), see
 * de.steamwar.core.mixin.ServerPlayerMixin.
 */
public class WorldIdentifier {

    private WorldIdentifier() {
        throw new IllegalStateException("Utility class");
    }

    public static void set(String name) {
        ServerPlayer.steamwar$worldKey = new ResourceKey<>(new Identifier("minecraft", "dimension"), new Identifier("steamwar", name));
    }

    public static void setArena(String map) {
        set("arena/" + Core.getVersion() + "/" + map);
    }
}
