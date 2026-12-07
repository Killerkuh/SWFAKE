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
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.ComparatorBlockEntity;

/**
 * TickBackRecorder records the comparator output, it can change without a block change.
 */
@Mixin(ComparatorBlockEntity.class)
public abstract class ComparatorBlockEntityMixin {

    @Shadow
    private int output;

    @Surround(since = "fc3ecca6")
    public void setOutputSignal(int output) {
        BlockChangeListener listener = BlockChangeListener.Holder.listener;
        ComparatorBlockEntity blockEntity = (ComparatorBlockEntity) (Object) this;
        if (listener != null && this.output != output && blockEntity.getLevel() instanceof ServerLevel level) {
            listener.beforeChange(level, blockEntity.getBlockPos(), level.getBlockState(blockEntity.getBlockPos()), blockEntity);
        }
        original(output);
    }

    @Original("setOutputSignal")
    private native void original(int output);
}
