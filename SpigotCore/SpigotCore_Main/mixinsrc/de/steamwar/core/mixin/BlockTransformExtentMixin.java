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

import com.fastasyncworldedit.core.registry.state.PropertyKey;
import com.sk89q.worldedit.extent.transform.BlockTransformExtent;
import com.sk89q.worldedit.math.Vector3;
import com.sk89q.worldedit.math.transform.Transform;
import com.sk89q.worldedit.registry.state.AbstractProperty;
import com.sk89q.worldedit.world.block.BlockState;
import com.sk89q.worldedit.world.block.BlockType;
import de.steamwar.mixin.Mixin;
import de.steamwar.mixin.Original;
import de.steamwar.mixin.Surround;

import java.util.List;

/**
 * FAWE treats the chest property type (single, left, right) like a door hinge and maps its values to wrong
 * directions, so flipped double chests break. Like vanilla ChestBlock#mirror, keep the type on rotations and swap left
 * and right on horizontal mirroring.
 */
@Mixin(value = BlockTransformExtent.class, optional = true)
public abstract class BlockTransformExtentMixin {

    @Surround(since = "97e6a408")
    private static int transformState(BlockState state, Transform transform) {
        int id = original(state, transform);

        BlockType type = state.getBlockType();
        if (!type.hasProperty(PropertyKey.TYPE)) return id;

        AbstractProperty<Object> property = (AbstractProperty<Object>) type.getProperty(PropertyKey.TYPE);
        List<Object> values = property.getValues();
        if (!values.contains("left") || !values.contains("right")) return id;

        Object value = state.getState(PropertyKey.TYPE);
        Vector3 origin = transform.apply(Vector3.ZERO);
        Vector3 x = transform.apply(Vector3.UNIT_X).subtract(origin);
        Vector3 z = transform.apply(Vector3.UNIT_Z).subtract(origin);
        if (x.x() * z.z() - x.z() * z.x() < 0) {
            if ("left".equals(value)) {
                value = "right";
            } else if ("right".equals(value)) {
                value = "left";
            }
        }
        return property.modifyIndex(id, values.indexOf(value));
    }

    @Original("transformState")
    private static native int original(BlockState state, Transform transform);
}
