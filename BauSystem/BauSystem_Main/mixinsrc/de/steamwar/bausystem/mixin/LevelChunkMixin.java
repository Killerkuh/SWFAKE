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
import de.steamwar.mixin.Shadow;
import de.steamwar.mixin.Surround;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * TickBackRecorder records every block change, explosions, pistons and redstone included.
 */
@Mixin(LevelChunk.class)
public abstract class LevelChunkMixin {

    @Shadow
    public ServerLevel level;

    @Surround(since = "6b90e894")
    public BlockState setBlockState(BlockPos pos, BlockState state, int flags) {
        BlockChangeListener listener = BlockChangeListener.Holder.listener;
        if (listener != null) {
            LevelChunk chunk = (LevelChunk) (Object) this;
            BlockState oldState = chunk.getBlockState(pos);
            if (oldState != state) {
                listener.beforeChange(level, pos, oldState, chunk.getBlockEntities().get(pos));
            }
        }
        return original(pos, state, flags);
    }

    @Original("setBlockState")
    private native BlockState original(BlockPos pos, BlockState state, int flags);
}
