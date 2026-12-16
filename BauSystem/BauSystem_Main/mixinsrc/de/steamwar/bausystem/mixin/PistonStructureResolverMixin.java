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

import de.steamwar.mixin.Initializer;
import de.steamwar.mixin.Mixin;
import de.steamwar.mixin.ModifyConstant;
import net.minecraft.world.level.block.piston.PistonStructureResolver;

/**
 * PistonCalculator resolves structures beyond the vanilla push limit, to show them although the piston is blocked.
 */
@Mixin(PistonStructureResolver.class)
public abstract class PistonStructureResolverMixin {

    /** Most blocks this resolver pushes, vanilla for every resolver except the one PistonCalculator raises */
    @ModifyConstant.Int(method = "addBlockLine", value = PistonStructureResolver.MAX_PUSH_DEPTH, since = "9969697e")
    public int steamwar$maxPushDepth;

    @Initializer
    private void steamwar$initMaxPushDepth() {
        steamwar$maxPushDepth = PistonStructureResolver.MAX_PUSH_DEPTH;
    }
}
