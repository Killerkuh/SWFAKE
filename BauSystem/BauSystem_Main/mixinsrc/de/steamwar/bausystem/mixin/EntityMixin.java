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
import de.steamwar.mixin.Shadow;
import it.unimi.dsi.fastutil.objects.Object2DoubleMap;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.concurrent.atomic.AtomicInteger;

// Tick state of entities that transwarp transfers
@Mixin(Entity.class)
public abstract class EntityMixin {
    @Shadow
    @Accessible
    private static AtomicInteger ENTITY_COUNTER;

    @Shadow
    @Accessible
    private boolean onGroundNoBlocks;

    @Shadow
    @Accessible
    protected boolean firstTick;

    @Shadow
    @Accessible
    protected Object2DoubleMap<TagKey<Fluid>> fluidHeight;

    // Entity.Movement is not visible here, EntityMovementMixin makes it public
    @Shadow
    @Accessible
    private ArrayDeque<?> movementThisTick;

    @Shadow
    @Accessible
    protected Vec3 stuckSpeedMultiplier;

    @Shadow
    @Accessible
    private double[] pistonDeltas;

    @Shadow
    @Accessible
    private long pistonDeltasGameTime;
}
