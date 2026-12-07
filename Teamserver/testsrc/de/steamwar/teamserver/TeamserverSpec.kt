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
package de.steamwar.teamserver

import de.chaoscaot.assayer.*
import de.steamwar.teamserver.listener.FreezeListener
import de.steamwar.teamserver.listener.PlayerChange
import org.bukkit.ChatColor
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.entity.TNTPrimed
import org.bukkit.event.player.PlayerQuitEvent

class TeamserverSpec : PaperSpec({
    // The Teamserver stops when the last player leaves, the specs need the server after their players left
    beforeAll {
        PlayerQuitEvent.getHandlerList().registeredListeners
            .filter { it.listener is PlayerChange }
            .forEach { PlayerQuitEvent.getHandlerList().unregister(it) }
    }

    test("Teamserver enables") {
        plugin("Teamserver").isEnabled shouldBe true
    }

    test("a joining player becomes operator") {
        val player = player()
        eventually { player.isOp shouldBe true }
    }

    test("/gm toggles between creative and spectator") {
        val player = player { gameMode = GameMode.SURVIVAL }
        player.command("gm")
        eventually { player.gameMode shouldBe GameMode.CREATIVE }
        player.command("gm")
        eventually { player.gameMode shouldBe GameMode.SPECTATOR }
        player.command("gm adventure")
        eventually { player.gameMode shouldBe GameMode.ADVENTURE }
    }

    test("/speed sets the fly and walk speed") {
        val player = player()
        player.command("speed 5")
        eventually {
            player.flySpeed shouldBe 0.5f
            player.walkSpeed shouldBe 0.6f
        }
        player.command("speed 20")
        eventually { player.messages() shouldContainMessage "2.0 ist zu hoch" }
        player.flySpeed shouldBe 0.5f
    }

    test("/freeze toggles the freeze") {
        val player = player()
        val frozen = FreezeListener.freeze
        onCleanup { FreezeListener.freeze = frozen }

        player.command("freeze")
        eventually { FreezeListener.freeze shouldBe !frozen }
        player.command("freeze")
        eventually { FreezeListener.freeze shouldBe frozen }
    }

    test("a frozen server turns primed TNT back into a block") {
        val player = player()
        val frozen = FreezeListener.freeze
        onCleanup { FreezeListener.freeze = frozen }
        FreezeListener.freeze = true

        val block = player.location.block.getRelative(2, 0, 0)
        block.world.spawn(block.location.add(0.5, 0.0, 0.5), TNTPrimed::class.java)
        eventually {
            block.type shouldBe Material.TNT
            block.world.getEntitiesByClass(TNTPrimed::class.java).isEmpty() shouldBe true
        }
    }

    test("an unfrozen server keeps primed TNT") {
        val player = player()
        val frozen = FreezeListener.freeze
        onCleanup { FreezeListener.freeze = frozen }
        FreezeListener.freeze = false

        val tnt = player.world.spawn(player.location.add(2.0, 0.0, 0.0), TNTPrimed::class.java) { it.fuseTicks = 1000 }
        onCleanup { tnt.remove() }
        tnt.isValid shouldBe true
    }

    test("/material lists the block materials") {
        val player = player()
        player.command("material")
        eventually {
            ChatColor.stripColor(player.openInventory.title)!!.startsWith("Material ") shouldBe true
            player.openInventory.topInventory.getItem(49)?.type shouldBe Material.NAME_TAG
        }
    }
})
