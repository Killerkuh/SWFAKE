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

package de.steamwar.fight.command

import de.steamwar.command.SWCommand
import de.steamwar.fight.fight.Fight
import de.steamwar.fight.fight.FightPhase
import de.steamwar.fight.kit.KitMenu
import de.steamwar.gamecore.message.LocalizedMessage
import net.md_5.bungee.api.ChatMessageType
import org.bukkit.entity.Player

/**
 * A command of the fight that is only available in some phases.
 */
abstract class FightCommand(protected val fight: Fight, private val phases: Set<FightPhase>, command: String, vararg aliases: String) : SWCommand(command, *aliases) {

    init {
        message = fight.message
    }

    /**
     * Runs the action if the fight is in one of the phases of the command.
     */
    protected fun inPhase(player: Player, action: () -> Unit) {
        if (fight.phase in phases) {
            action()
        } else {
            fight.message.sendPrefixless("COMMAND_CURRENTLY_UNAVAILABLE", player, ChatMessageType.ACTION_BAR)
        }
    }
}

class ReadyCommand(fight: Fight) : FightCommand(fight, setOf(FightPhase.POST_SCHEM_SETUP), "ready") {
    @Register(description = ["READY_HELP"])
    fun ready(player: Player) = inPhase(player) { fight.actions.toggleReady(player) }
}

class LeaveCommand(fight: Fight) : FightCommand(fight, FightPhase.SETUP, "leave") {
    @Register(description = ["LEAVE_HELP"])
    fun leave(player: Player) = inPhase(player) { fight.actions.leave(player) }
}

class KitCommand(fight: Fight) : FightCommand(fight, FightPhase.SETUP, "kit") {
    @Register(description = ["KIT_HELP"])
    fun kit(player: Player, @OptionalValue("") query: String) = inPhase(player) { KitMenu.open(fight, player, query) }
}

/**
 * Leaders skip the countdowns. Servers that drive the fight themselves can replace what skipping does.
 */
class SkipCommand(fight: Fight) : FightCommand(fight, if (fight.settings.skipAction != null) FightPhase.ALL else FightPhase.TEAM_FIX, "skip") {
    @Register(description = ["SKIP_HELP"])
    fun skip(player: Player) = inPhase(player) { fight.settings.skipAction?.invoke(player) ?: fight.actions.toggleSkip(player) }
}

class RemoveCommand(fight: Fight) : FightCommand(fight, FightPhase.SETUP, "remove") {
    @Register(description = ["REMOVE_HELP"])
    fun remove(player: Player, member: Player) = inPhase(player) { fight.actions.kick(player, member.name) }
}

class RequestsCommand(fight: Fight) : FightCommand(fight, FightPhase.NOT_SPECTATE, "requests", "request") {
    @Register(description = ["REQUESTS_HELP"])
    fun requests(player: Player) = inPhase(player) {
        val fightPlayer = fight.fightPlayer(player)
        if (fightPlayer == null || !(fightPlayer.isLeader || fightPlayer.alive)) {
            fight.joinRequests.openRequestMenu(player)
        } else if (fight.actions.leader(player) != null) {
            fight.joinRequests.openDecisionMenu(player)
        }
    }
}

/**
 * A referee decides the event fight.
 */
class WinCommand(fight: Fight) : FightCommand(fight, FightPhase.INGAME, "win") {
    @Register(description = ["WIN_HELP"])
    fun win(player: Player, @StaticValue("tie", "Blue", "Red") winner: String) = inPhase(player) {
        if (!fight.isReferee(player)) {
            fight.message.sendPrefixless("NOT_FIGHTLEADER", player, ChatMessageType.ACTION_BAR)
            return@inPhase
        }

        val team = when (winner) {
            "Blue" -> fight.teams.blue
            "Red" -> fight.teams.red
            else -> null
        }
        fight.win(team, "Referee", LocalizedMessage("WIN_FIGHTLEADER"))
    }
}
