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

import de.steamwar.mixin.Accessible;
import de.steamwar.mixin.Mixin;
import de.steamwar.mixin.Original;
import de.steamwar.mixin.Shadow;
import de.steamwar.mixin.Surround;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.core.BlockPos;
import net.minecraft.world.ticks.LevelChunkTicks;
import net.minecraft.world.ticks.LevelTicks;
import net.minecraft.world.ticks.ScheduledTick;

/**
 * RegionTickFreeze holds back the scheduled block and fluid ticks of frozen regions and reads the ticks of a region
 * when it freezes.
 */
@Mixin(LevelTicks.class)
public abstract class LevelTicksMixin<T> {

    /** Tick containers by chunk position */
    @Shadow
    @Accessible
    private Long2ObjectMap<LevelChunkTicks<T>> allContainers;

    @Surround(since = "bb47f838")
    public void schedule(ScheduledTick<T> tick) {
        RegionTickFreezeHook hook = RegionTickFreezeHook.hook;
        if (hook != null && hook.holdTick((LevelTicks<?>) (Object) this, tick)) return;
        originalSchedule(tick);
    }

    @Original("schedule")
    private native void originalSchedule(ScheduledTick<T> tick);

    // Blocks don't schedule a tick again while one is held back
    @Surround(since = "691c817d")
    public boolean hasScheduledTick(BlockPos pos, T type) {
        if (originalHasScheduledTick(pos, type)) return true;
        RegionTickFreezeHook hook = RegionTickFreezeHook.hook;
        return hook != null && hook.isTickHeld((LevelTicks<?>) (Object) this, pos, type);
    }

    @Original("hasScheduledTick")
    private native boolean originalHasScheduledTick(BlockPos pos, T type);
}
