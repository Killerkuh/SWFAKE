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
package de.steamwar.checkserver

import de.steamwar.command.SWCommand
import de.steamwar.fight.fight.Fight
import de.steamwar.fight.fight.FightPhase
import de.steamwar.fight.fight.FightTeam
import de.steamwar.gamecore.message.LocalizedMessage
import de.steamwar.inventory.SWInventory
import de.steamwar.message.Message
import org.bukkit.Material
import org.bukkit.entity.Player

/**
 * Moves the check between the phases of the fight: the checker tests the schematic as often as needed.
 */
class StateCommand(private val fight: Fight, private val messages: Message) : SWCommand("state") {

    init {
        message = messages
    }

    @Register(description = ["STATE_HELP"])
    fun open(player: Player) {
        val inventory = SWInventory(player, 9, messages.parse("STATE_TITLE", player))
        var slot = 0
        listOf(FightPhase.POST_SCHEM_SETUP, FightPhase.PRE_RUNNING, FightPhase.RUNNING).forEach { phase ->
            inventory.setItem(slot++, Material.GLASS, messages.parse("STATE_${phase.name}", player)) { switchTo(player, phase) }
        }
        fight.teams.forEach { team ->
            inventory.setItem(slot++, Material.GLASS, messages.parse("STATE_SPECTATE_WIN", player, team.coloredName)) { end(player, team) }
        }
        inventory.setItem(slot, Material.GLASS, messages.parse("STATE_SPECTATE_TIE", player)) { end(player, null) }
        inventory.setCallback(-999) { player.closeInventory() }
        inventory.open()
    }

    private fun switchTo(player: Player, phase: FightPhase) {
        player.closeInventory()
        if (fight.phase == FightPhase.SPECTATE) prepareNextTest()
        fight.phases.switchTo(phase)
    }

    /**
     * The fight does not restart on a check server, the checker is revived and unready for the next test.
     */
    private fun prepareNextTest() {
        fight.teams.forEach { team ->
            team.members.filter { it.online && !it.alive }.forEach { team.addMember(it.player, silent = true) }
            if (team.ready) team.setReady(false)
        }
    }

    private fun end(player: Player, winner: FightTeam?) {
        player.closeInventory()
        fight.win(winner, "Check", LocalizedMessage("WIN_FIGHTLEADER"))
    }
}
