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

import de.steamwar.mixin.ServerType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.ticks.LevelTicks;
import net.minecraft.world.ticks.ScheduledTick;

/**
 * Hook of the region tick freeze: the mixins of {@link Level}, {@link net.minecraft.server.level.ServerLevel} and
 * {@link LevelTicks} ask it which positions and entities must not run this tick.
 */
@ServerType
public abstract class RegionTickFreezeHook {

    /** Set while the BauSystem is enabled */
    public static RegionTickFreezeHook hook;

    /** Whether block entities and block events at the position are paused */
    public abstract boolean isFrozen(Level level, BlockPos pos);

    /** Whether the entity is paused, called once per tick for every entity the server would tick */
    public abstract boolean isEntityFrozen(Entity entity);

    /** Holds back a scheduled tick of a paused position until it runs again, returns whether it was held back */
    public abstract boolean holdTick(LevelTicks<?> ticks, ScheduledTick<?> tick);

    /** Whether a held back tick is scheduled for the position */
    public abstract boolean isTickHeld(LevelTicks<?> ticks, BlockPos pos, Object type);
}
