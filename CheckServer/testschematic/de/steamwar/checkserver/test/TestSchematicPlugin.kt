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
package de.steamwar.checkserver.test

import com.sk89q.worldedit.extent.clipboard.BlockArrayClipboard
import com.sk89q.worldedit.extent.clipboard.io.BuiltInClipboardFormat
import com.sk89q.worldedit.math.BlockVector3
import com.sk89q.worldedit.regions.CuboidRegion
import com.sk89q.worldedit.world.block.BlockTypes
import de.steamwar.sql.NodeData
import de.steamwar.sql.SchematicNode
import org.bukkit.plugin.java.JavaPlugin
import java.io.ByteArrayOutputStream

/**
 * Test-only plugin of the CheckServer specs: puts the schematic to check into the new test database, a cube of
 * [SIZE] stone blocks owned by the first test player. Enabled before the ModularFightSystem, the CheckServer loads
 * the schematic when the fight starts.
 */
class TestSchematicPlugin : JavaPlugin() {

    override fun onEnable() {
        val node = SchematicNode.createSchematic(OWNER, "CheckServerTest", null)
        val expected = System.getProperty("checkSchemID")?.toInt()
        check(node.getId() == expected) { "The test schematic got the id ${node.getId()}, the check server checks $expected" }

        val clipboard = BlockArrayClipboard(CuboidRegion(BlockVector3.at(0, 0, 0), BlockVector3.at(SIZE - 1, SIZE - 1, SIZE - 1)))
        val stone = BlockTypes.STONE?.defaultState ?: error("WorldEdit does not know stone")
        clipboard.region.forEach { clipboard.setBlock(it, stone) }

        // Written like SpigotCore stores the clipboards of the players
        val data = ByteArrayOutputStream()
        BuiltInClipboardFormat.FAST_V3.getWriter(data).use { it.write(clipboard) }
        clipboard.close()
        NodeData.saveFromStream(node, data.toByteArray().inputStream(), NodeData.SchematicFormat.SPONGE_V3)
    }

    companion object {
        /** The user of the test player Tester1, the test database creates it */
        const val OWNER = 1

        /** The edge length of the cube */
        const val SIZE = 5
    }
}
