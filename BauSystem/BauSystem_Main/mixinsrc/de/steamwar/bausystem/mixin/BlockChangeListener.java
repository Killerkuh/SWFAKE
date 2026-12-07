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
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Gets block states and block entities right before the game changes them, for TickBackRecorder.
 */
@ServerType
public interface BlockChangeListener {

    /** Set by TickBackRecorder while it records, null otherwise */
    class Holder {

        public static BlockChangeListener listener;

        private Holder() {
        }
    }

    /**
     * @param state       block state before the change
     * @param blockEntity block entity before the change, null if there is none
     */
    void beforeChange(ServerLevel level, BlockPos pos, BlockState state, BlockEntity blockEntity);
}
