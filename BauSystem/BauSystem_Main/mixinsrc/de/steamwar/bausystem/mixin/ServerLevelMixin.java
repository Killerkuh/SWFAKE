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
package de.steamwar.bausystem.mixin;

import de.steamwar.mixin.Mixin;
import de.steamwar.mixin.Redirect;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.TickRateManager;
import net.minecraft.world.entity.Entity;

/**
 * RegionTickFreeze pauses the entities and block events of frozen regions.
 */
@Mixin(ServerLevel.class)
public abstract class ServerLevelMixin {

    // The entity tick lambda of tick(BooleanSupplier)
    @Redirect.Call(method = "lambda$tick$4", owner = TickRateManager.class, name = "isEntityFrozen", since = "627549c5")
    private static boolean steamwar$isEntityFrozen(TickRateManager manager, Entity entity) {
        if (manager.isEntityFrozen(entity)) return true;
        RegionTickFreezeHook hook = RegionTickFreezeHook.hook;
        return hook != null && hook.isEntityFrozen(entity);
    }

    // runBlockEvents keeps the events it does not run for the next tick
    @Redirect.Call(method = "runBlockEvents", owner = ServerLevel.class, name = "shouldTickBlocksAt", since = "36f63959")
    private static boolean steamwar$shouldRunBlockEvent(ServerLevel level, BlockPos pos) {
        if (!level.shouldTickBlocksAt(pos)) return false;
        RegionTickFreezeHook hook = RegionTickFreezeHook.hook;
        return hook == null || !hook.isFrozen(level, pos);
    }
}
