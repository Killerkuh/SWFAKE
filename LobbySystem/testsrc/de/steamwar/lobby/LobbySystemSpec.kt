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
package de.steamwar.lobby

import de.chaoscaot.assayer.*
import de.steamwar.lobby.jumpandrun.JumpAndRun
import de.steamwar.sql.SteamwarUser
import de.steamwar.sql.UserPerm
import org.bukkit.GameMode
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.entity.Player

class LobbySystemSpec : PaperSpec({
    fun Player.user() = SteamwarUser.get(uniqueId)!!

    test("LobbySystem enables") {
        plugin("LobbySystem").isEnabled shouldBe true
    }

    test("a joining player gets the lobby items") {
        val player = player()
        eventually {
            player.gameMode shouldBe GameMode.ADVENTURE
            player.walkSpeed shouldBe 0.5f
            player.inventory.chestplate?.type shouldBe Material.ELYTRA
            player.inventory.shouldContainItem(Material.FIREWORK_ROCKET)
            player.inventory.shouldContainItem(Material.NAME_TAG)
            player.inventory.shouldContainItem(Material.NETHER_STAR)
        }
    }

    test("/fly is unknown without the team permission") {
        val player = player()
        player.command("fly")
        eventually { player.messages() shouldContainMessage "Unbekannter Befehl" }
        player.allowFlight shouldBe false
    }

    test("/fly toggles flight for team members") {
        val player = player()
        val user = player.user()
        UserPerm.addPerm(user, UserPerm.TEAM)
        SteamwarUser.invalidate(user.getId())
        onCleanup {
            UserPerm.removePerm(user, UserPerm.TEAM)
            SteamwarUser.invalidate(user.getId())
        }

        player.command("fly")
        eventually { player.allowFlight shouldBe true }
        player.isFlying shouldBe true

        player.command("fly")
        eventually { player.allowFlight shouldBe false }
    }

    test("stepping on the first jump point starts the jump and run") {
        val player = player()
        val start = JumpAndRun.points[0]
        val world = player.world
        player.teleport(Location(world, start.x + 3.5, start.y, start.z + 0.5))
        awaitTicks(5)
        JumpAndRun.isPlayerInJumpAndRun(player) shouldBe false

        player.moveTo(Location(world, start.x + 0.5, start.y, start.z + 0.5))
        eventually {
            JumpAndRun.isPlayerInJumpAndRun(player) shouldBe true
            player.inventory.getItem(4)?.type shouldBe Material.COMPASS
        }
    }
})
