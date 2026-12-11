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
        val nextTest = fight.phase == FightPhase.SPECTATE
        if (nextTest || phase == FightPhase.POST_SCHEM_SETUP) {
            // Checkers that died in the last test check again
            reviveFighters()
            val blue = fight.teams.blue
            val leaderLeft = blue.leader?.online != true
            // A checker that left would count as alive in the next test. Blue gets one new leader, keeping the kits
            fight.teams.forEach { it.removeOfflineMembers(promote = it != blue || !leaderLeft) }
            if (leaderLeft) seatChecker(player)
            if (blue.leader == null) blue.members.firstOrNull()?.let { blue.setLeader(it, true) }
            // Back in the preparation the checker readies again to start the fight
            fight.teams.filter { it.ready }.forEach { it.setReady(false) }
        }
        fight.phases.switchTo(phase)
        // Leaving the fight cleared the inventories, the leader got their hotbar with the phase
        if (phase == FightPhase.POST_SCHEM_SETUP) giveMemberHotbars()
    }

    /**
     * The checker of the last test may have left after it, the checker that goes on leads blue to ready the next test.
     */
    private fun seatChecker(player: Player) {
        val blue = fight.teams.blue
        val team = fight.team(player)
        if (team != null && team != blue) return
        if (team == null) blue.addMember(player)
        blue[player]?.let { if (!it.isLeader) blue.setLeader(it, false) }
    }

    private fun giveMemberHotbars() {
        fight.teams.flatMap { it.members }.filter { it.online && !it.isLeader }.forEach {
            fight.hotbars.member.give(it.player, fight.hotbars.service)
        }
    }

    /**
     * The fight does not restart on a check server, the checkers are revived for the next test.
     */
    private fun reviveFighters() {
        fight.teams.forEach { team ->
            team.members.filter { it.online && !it.alive }.forEach { team.addMember(it.player, silent = true) }
        }
    }

    private fun end(player: Player, winner: FightTeam?) {
        player.closeInventory()
        fight.win(winner, "Check", LocalizedMessage("WIN_FIGHTLEADER"))
    }
}
