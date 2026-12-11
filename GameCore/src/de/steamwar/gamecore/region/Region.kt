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

package de.steamwar.gamecore.region

import org.bukkit.Location
import org.bukkit.World
import org.bukkit.block.Block

/**
 * A box of blocks, the minimum corner is inside, the maximum corner is the first block outside.
 */
data class Region(val minX: Int, val minY: Int, val minZ: Int, val maxX: Int, val maxY: Int, val maxZ: Int) {

    val sizeX: Int
        get() = maxX - minX

    val sizeY: Int
        get() = maxY - minY

    val sizeZ: Int
        get() = maxZ - minZ

    val volume: Int
        get() = sizeX * sizeY * sizeZ

    val centerX: Double
        get() = sizeX / 2.0 + minX

    val centerZ: Double
        get() = sizeZ / 2.0 + minZ

    private val minChunkX: Int
        get() = minX shr 4

    private val maxChunkX: Int
        get() = maxX shr 4

    private val minChunkZ: Int
        get() = minZ shr 4

    private val maxChunkZ: Int
        get() = maxZ shr 4

    fun minLocation(world: World) = Location(world, minX.toDouble(), minY.toDouble(), minZ.toDouble())

    fun in2d(x: Int, z: Int) = x in minX until maxX && z in minZ until maxZ

    fun in2d(x: Double, z: Double) = minX <= x && x < maxX && minZ <= z && z <= maxZ

    fun in2d(location: Location) = in2d(location.x, location.z)

    fun in2d(block: Block) = in2d(block.x, block.z)

    fun contains(x: Int, y: Int, z: Int) = in2d(x, z) && y in minY until maxY

    operator fun contains(block: Block) = contains(block.x, block.y, block.z)

    /**
     * Entities count as inside if they are strictly above the floor.
     */
    operator fun contains(location: Location) = in2d(location) && minY < location.y && location.y < maxY

    /**
     * Players standing on the floor count as inside.
     */
    fun containsPlayerAt(location: Location) = in2d(location) && minY <= location.y && location.y < maxY

    fun chunkOutside(chunkX: Int, chunkZ: Int) = minChunkX > chunkX || chunkX > maxChunkX || minChunkZ > chunkZ || chunkZ > maxChunkZ

    inline fun forEachChunk(action: (chunkX: Int, chunkZ: Int) -> Unit) {
        for (x in (minX shr 4)..(maxX shr 4)) {
            for (z in (minZ shr 4)..(maxZ shr 4)) {
                action(x, z)
            }
        }
    }

    inline fun forEachBlock(action: (x: Int, y: Int, z: Int) -> Unit) {
        for (x in minX until maxX) {
            for (y in minY until maxY) {
                for (z in minZ until maxZ) {
                    action(x, y, z)
                }
            }
        }
    }

    fun intersection(other: Region) = Region(
        maxOf(minX, other.minX), maxOf(minY, other.minY), maxOf(minZ, other.minZ),
        minOf(maxX, other.maxX), minOf(maxY, other.maxY), minOf(maxZ, other.maxZ),
    )

    /**
     * The region without a floor and ceiling.
     */
    fun to2d() = Region(minX, Int.MIN_VALUE / 2, minZ, maxX, Int.MAX_VALUE / 2, maxZ)

    fun extend(x: Int, y: Int, z: Int) = Region(minX - x, minY - y, minZ - z, maxX + x, maxY + y, maxZ + z)

    override fun toString() = "$minX,$minY,$minZ->$maxX,$maxY,$maxZ"

    companion object {
        val EMPTY = ofSize(-10000, -10000, -10000, 0, 0, 0)

        fun ofSize(minX: Int, minY: Int, minZ: Int, sizeX: Int, sizeY: Int, sizeZ: Int) = Region(minX, minY, minZ, minX + sizeX, minY + sizeY, minZ + sizeZ)
    }
}
