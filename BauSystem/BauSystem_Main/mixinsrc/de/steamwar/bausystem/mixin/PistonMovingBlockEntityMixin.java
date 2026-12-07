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
import de.steamwar.mixin.Original;
import de.steamwar.mixin.Surround;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * TickBackRecorder records the progress of moving blocks, it changes every tick without a block change.
 */
@Mixin(PistonMovingBlockEntity.class)
public abstract class PistonMovingBlockEntityMixin {

    @Surround(since = "22d3ebe7")
    public static void tick(Level level, BlockPos pos, BlockState state, PistonMovingBlockEntity blockEntity) {
        BlockChangeListener listener = BlockChangeListener.Holder.listener;
        if (listener != null && level instanceof ServerLevel serverLevel) {
            listener.beforeChange(serverLevel, pos, state, blockEntity);
        }
        original(level, pos, state, blockEntity);
    }

    @Original("tick")
    private static native void original(Level level, BlockPos pos, BlockState state, PistonMovingBlockEntity blockEntity);
}
