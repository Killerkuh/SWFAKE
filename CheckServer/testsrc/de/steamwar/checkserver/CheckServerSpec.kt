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
package de.steamwar.checkserver

import de.chaoscaot.assayer.*
import de.steamwar.fight.ModularFightSystem
import de.steamwar.fight.fight.FightPhase
import de.steamwar.gamecore.lifecycle.ServerLifecycle
import de.steamwar.gamecore.message.LocalizedMessage
import de.steamwar.sql.SteamwarUser
import de.steamwar.sql.UserPerm
import org.bukkit.Material
import org.bukkit.event.player.PlayerQuitEvent
import java.util.UUID
import kotlin.time.Duration.Companion.seconds

private val fight get() = ModularFightSystem.fight

/** The schematic the server checks, created by the test-only plugin CheckServerTestSchematic */
private val schematicId = System.getProperty("checkSchemID").toInt()

/** The test schematic is a cube of 5 stone blocks */
private const val SCHEMATIC_BLOCKS = 5 * 5 * 5

class CheckServerSpec : PaperSpec({
    // The server stops when the last player leaves, the specs need the server after their players left
    beforeAll {
        PlayerQuitEvent.getHandlerList().registeredListeners
            .filter { it.listener is ServerLifecycle.ShutdownWhenEmpty }
            .forEach { PlayerQuitEvent.getHandlerList().unregister(it.listener) }
    }

    test("CheckServer enables with the schematic to check") {
        plugin("CheckServer").isEnabled shouldBe true
        fight.settings.automaticTeams shouldBe false
        fight.settings.singleTeamStart shouldBe true
        fight.teams.blue.schematic.id shouldBe schematicId
        fight.teams.blue.schematic.chosen shouldBe true
        // The schematic was not checked before, there is no former revision for red
        fight.teams.red.schematic.chosen shouldBe false
        fight.phase shouldBe FightPhase.PRE_LEADER_SETUP
    }

    test("the checker leads blue and the schematic is pasted") {
        // Tester1 owns the schematic, the owner may check it
        val checker = player("Tester1")
        checker.isOp shouldBe true
        fight.team(checker) shouldBe fight.teams.blue
        fight.teams.blue.leader?.player shouldBe checker
        fight.phase shouldBe FightPhase.POST_SCHEM_SETUP

        // Pasted a tick after the setup started
        val region = fight.teams.blue.pasteRegion
        awaitCondition(timeout = 10.seconds, message = "the schematic was not pasted") {
            var stone = 0
            region.forEachBlock { x, y, z -> if (world.getBlockAt(x, y, z).type == Material.STONE) stone++ }
            stone == SCHEMATIC_BLOCKS
        }
    }

    test("a checker that joined during the result leads the next test after the last checker left") {
        // The last spec's checker left during the preparation, the check waits for the next one
        awaitCondition(message = "the check did not wait for a checker") { fight.phase == FightPhase.PRE_LEADER_SETUP }
        val first = player("Tester1")
        fight.phase shouldBe FightPhase.POST_SCHEM_SETUP
        fight.win(null, "Test", LocalizedMessage("WIN_FIGHTLEADER"))
        fight.phase shouldBe FightPhase.SPECTATE

        // Tester2 may check as administrator
        val user = SteamwarUser.getOrCreate(UUID.nameUUIDFromBytes("OfflinePlayer:Tester2".toByteArray()), "Tester2") {}
        UserPerm.addPerm(user, UserPerm.ADMINISTRATION)
        val second = player("Tester2")
        fight.team(second) shouldBe null
        first.quit()
        fight.teams.blue.leader?.online shouldBe false

        second.command("/state")
        awaitCondition(message = "the state menu did not open") { second.openInventory.topInventory.size == 9 }
        // The first item goes back to the preparation
        second.click(0, Click.LEFT)
        awaitCondition(message = "the check did not go back to the preparation") { fight.phase == FightPhase.POST_SCHEM_SETUP }

        fight.teams.blue.leader?.player shouldBe second
        second.inventory.shouldContainItem(Material.LIME_DYE)
        fight.teams.blue.setReady(true)
        fight.phase shouldBe FightPhase.PRE_RUNNING

        // The checker that left does not count as alive, the death of the new checker ends the test
        fight.teams.blue.members.size shouldBe 1
        fight.phases.switchTo(FightPhase.RUNNING)
        second.health = 0.0
        awaitCondition(message = "the death of the checker did not end the test") { fight.phase == FightPhase.SPECTATE }
        fight.winner shouldBe fight.teams.red
    }

    test("a checker that died checks again when the check goes back to the preparation") {
        val checker = player("Tester2")
        checker.command("/state")
        awaitCondition(message = "the state menu did not open") { checker.openInventory.topInventory.size == 9 }
        checker.click(0, Click.LEFT)
        awaitCondition(message = "the check did not go back to the preparation") { fight.phase == FightPhase.POST_SCHEM_SETUP }
        fight.teams.blue.leader?.player shouldBe checker

        // A second checker helps, the test goes on while one of them lives
        val user = SteamwarUser.getOrCreate(UUID.nameUUIDFromBytes("OfflinePlayer:Tester3".toByteArray()), "Tester3") {}
        UserPerm.addPerm(user, UserPerm.ADMINISTRATION)
        val helper = player("Tester3")
        fight.teams.blue.addMember(helper)
        fight.teams.blue.setReady(true)
        fight.phases.switchTo(FightPhase.RUNNING)
        helper.health = 0.0
        awaitCondition(message = "the helper did not die") { fight.teams.blue[helper]?.alive == false }
        fight.phase shouldBe FightPhase.RUNNING

        // Straight back to the preparation, without ending the test
        checker.command("/state")
        awaitCondition(message = "the state menu did not open") { checker.openInventory.topInventory.size == 9 }
        checker.click(0, Click.LEFT)
        awaitCondition(message = "the check did not go back to the preparation") { fight.phase == FightPhase.POST_SCHEM_SETUP }
        fight.teams.blue[helper]?.alive shouldBe true
        fight.teams.blue.alivePlayers shouldBe 2
    }
})
