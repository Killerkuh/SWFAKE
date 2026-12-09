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

package de.steamwar.core.mixin;

import de.steamwar.mixin.Add;
import de.steamwar.mixin.Mixin;
import de.steamwar.mixin.Redirect;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

/**
 * WorldIdentifier: the dimension key clients get on login, respawn and dimension change, so client mods (e.g.
 * minimaps) can tell SteamWar worlds apart.
 */
@Mixin(ServerPlayer.class)
public abstract class ServerPlayerMixin {

    /** Dimension key sent to clients instead of the real one, null sends the real one */
    @Add
    public static ResourceKey<Level> steamwar$worldKey;

    @Redirect.Call(method = "createCommonSpawnInfo", owner = ServerLevel.class, name = "dimension", since = "f8f8b51b")
    private static ResourceKey<Level> steamwar$dimension(ServerLevel level) {
        ResourceKey<Level> key = steamwar$worldKey;
        return key != null ? key : level.dimension();
    }
}
