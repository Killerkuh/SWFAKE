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
import org.bukkit.Material
import org.bukkit.event.player.PlayerQuitEvent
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
})
