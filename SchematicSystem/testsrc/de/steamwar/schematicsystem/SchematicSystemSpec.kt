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
package de.steamwar.schematicsystem

import com.sk89q.worldedit.bukkit.BukkitAdapter
import com.sk89q.worldedit.extent.clipboard.BlockArrayClipboard
import com.sk89q.worldedit.extent.clipboard.Clipboard
import com.sk89q.worldedit.math.BlockVector3
import com.sk89q.worldedit.regions.CuboidRegion
import com.sk89q.worldedit.WorldEdit
import com.sk89q.worldedit.world.block.BlockTypes
import de.chaoscaot.assayer.*
import de.steamwar.core.worldedit.WorldEditWrapper
import de.steamwar.sql.NodeData
import de.steamwar.sql.SchematicNode
import de.steamwar.sql.SteamwarUser
import org.bukkit.ChatColor
import org.bukkit.entity.Player

class SchematicSystemSpec : PaperSpec({
    fun message(player: Player, key: String, vararg params: Any) =
        ChatColor.stripColor(SchematicSystem.MESSAGE.parse(key, player, *params))!!

    fun Player.user() = SteamwarUser.get(uniqueId)!!

    fun Player.node(path: String) = SchematicNode.getNodeFromPath(user(), path)

    fun Player.clipboard(): Clipboard? =
        WorldEdit.getInstance().sessionManager.get(BukkitAdapter.adapt(this)).clipboard?.clipboards?.singleOrNull()

    // A 3x2x4 clipboard of stone with a diamond block in its origin corner
    fun stoneClipboard(): Clipboard {
        val clipboard = BlockArrayClipboard(CuboidRegion(BlockVector3.at(0, 0, 0), BlockVector3.at(2, 1, 3)))
        clipboard.origin = BlockVector3.at(0, 0, 0)
        for (x in 0..2) for (y in 0..1) for (z in 0..3) {
            clipboard.setBlock(BlockVector3.at(x, y, z), BlockTypes.STONE!!.defaultState)
        }
        clipboard.setBlock(BlockVector3.at(0, 0, 0), BlockTypes.DIAMOND_BLOCK!!.defaultState)
        return clipboard
    }

    test("SchematicSystem enables") {
        plugin("SchematicSystem").isEnabled shouldBe true
    }

    test("/schem mkdir creates nested folders") {
        val player = player()
        player.command("schem mkdir arena/tests")
        eventually {
            player.node("arena")?.isDir() shouldBe true
            player.node("arena/tests")?.isDir() shouldBe true
        }
    }

    test("/schem save needs a clipboard") {
        val player = player()
        player.command("schem save empty")
        eventually { player.messages() shouldContainMessage message(player, "COMMAND_SAVE_CLIPBOARD_EMPTY") }
        player.node("empty") shouldBe null
    }

    test("/schem save rejects invalid names") {
        val player = player()
        WorldEditWrapper.impl.setPlayerClipboard(player, stoneClipboard())
        player.command("schem save bad^name")
        eventually { player.messages() shouldContainMessage message(player, "UTIL_NAME_INVALID_CHAR") }
        player.node("bad^name") shouldBe null
    }

    test("a saved schematic loads back into the clipboard") {
        val player = player()
        WorldEditWrapper.impl.setPlayerClipboard(player, stoneClipboard())

        player.command("schem save folder/stones")
        eventually {
            player.messages() shouldContainMessage message(player, "COMMAND_SAVE_DONE", "folder/stones")
            val node = player.node("folder/stones") ?: throw AssertionError("the schematic is not saved")
            node.isDir() shouldBe false
            (NodeData.getLatest(node) != null) shouldBe true
        }

        WorldEdit.getInstance().sessionManager.get(BukkitAdapter.adapt(player)).clipboard = null
        player.command("schem load folder/stones")
        eventually {
            val clipboard = player.clipboard() ?: throw AssertionError("the schematic is not loaded")
            clipboard.dimensions shouldBe BlockVector3.at(3, 2, 4)
            val min = clipboard.minimumPoint
            clipboard.getBlock(min).blockType shouldBe BlockTypes.DIAMOND_BLOCK
            clipboard.getBlock(min.add(2, 1, 3)).blockType shouldBe BlockTypes.STONE
        }
    }

    test("/schem rename renames an own schematic") {
        val player = player()
        WorldEditWrapper.impl.setPlayerClipboard(player, stoneClipboard())
        player.command("schem save before")
        eventually { (player.node("before") != null) shouldBe true }

        player.command("schem rename before after")
        eventually {
            player.node("before") shouldBe null
            (player.node("after") != null) shouldBe true
        }
    }

    test("the node queries read the config of a schematic") {
        val player = player()
        val node = SchematicNode.createSchematic(player.user().getId(), "colored", 0)
        node.setReplaceColor(true)

        SchematicNode.list(player.user(), null).single { it.name == "colored" }.replaceColor() shouldBe true
        SchematicNode.byParentName(player.user(), null, "colored")!!.replaceColor() shouldBe true
        SchematicNode.getAll(player.user()).single { it.name == "colored" }.replaceColor() shouldBe true
    }
})
