/*
 *   This file is a part of the SteamWar software.
 *
 *   Copyright (C) 2025 SteamWar.de-Serverteam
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

package de.steamwar.fight.schematic

import com.sk89q.worldedit.WorldEdit
import com.sk89q.worldedit.bukkit.BukkitAdapter
import com.sk89q.worldedit.bukkit.BukkitWorld
import com.sk89q.worldedit.extent.clipboard.Clipboard
import com.sk89q.worldedit.function.operation.Operations
import com.sk89q.worldedit.math.Vector3
import com.sk89q.worldedit.math.transform.AffineTransform
import com.sk89q.worldedit.session.ClipboardHolder
import com.sk89q.worldedit.world.block.BaseBlock
import com.sk89q.worldedit.world.block.BlockTypes
import org.bukkit.DyeColor
import org.bukkit.Location
import org.bukkit.util.Vector

/**
 * Pastes and changes WorldEdit clipboards.
 */
object ClipboardPaster {

    /** The pink blocks of a schematic that take the color of the team */
    private val colorBlocks: Map<BaseBlock, String> = mapOf(
        BlockTypes.PINK_WOOL to "_wool",
        BlockTypes.PINK_TERRACOTTA to "_terracotta",
        BlockTypes.PINK_STAINED_GLASS to "_stained_glass",
        BlockTypes.PINK_STAINED_GLASS_PANE to "_stained_glass_pane",
        BlockTypes.PINK_CONCRETE to "_concrete",
        BlockTypes.PINK_CONCRETE_POWDER to "_concrete_powder",
        BlockTypes.PINK_CARPET to "_carpet",
    ).mapKeys { (type, _) -> type!!.defaultState.toBaseBlock() }

    fun replaceTeamColor(clipboard: Clipboard, color: DyeColor) {
        val replacements = colorBlocks.mapValues { (_, postfix) -> BlockTypes.get(color.name.lowercase() + postfix)!!.defaultState.toBaseBlock() }
        val minimum = clipboard.region.minimumPoint
        val dimensions = clipboard.dimensions
        for (x in 0 until dimensions.x()) {
            for (y in 0 until dimensions.y()) {
                for (z in 0 until dimensions.z()) {
                    val position = minimum.add(x, y, z)
                    replacements[clipboard.getFullBlock(position)]?.let { clipboard.setBlock(position, it) }
                }
            }
        }
    }

    /**
     * How deep the schematic is in water: the height of the column of blocks at its front.
     */
    fun waterDepth(clipboard: Clipboard): Int {
        var position = clipboard.minimumPoint.add(0, 0, 1)
        var depth = 0
        while (!clipboard.getBlock(position).blockType.material.isAir) {
            depth++
            position = position.add(0, 1, 0)
        }
        return depth
    }

    fun dimensions(clipboard: Clipboard): Vector = clipboard.dimensions.let { Vector(it.x(), it.y(), it.z()) }

    fun paste(clipboard: Clipboard, position: Location, offset: Vector, transform: AffineTransform) {
        @Suppress("DEPRECATION")
        val session = WorldEdit.getInstance().editSessionFactory.getEditSession(BukkitWorld(position.world), -1)
        val holder = ClipboardHolder(clipboard)
        holder.transform = transform
        val target = BukkitAdapter.asVector(position).add(
            transform.apply(Vector3.at(offset.x, offset.y, offset.z).add(clipboard.origin.toVector3()).subtract(clipboard.minimumPoint.toVector3()))
        ).toBlockPoint()
        Operations.completeBlindly(holder.createPaste(session).to(target).build())
        session.flushSession()
    }
}
