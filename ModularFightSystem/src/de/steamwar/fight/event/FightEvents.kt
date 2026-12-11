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

package de.steamwar.fight.event

import de.steamwar.fight.fight.FightPlayer
import org.bukkit.event.Event
import org.bukkit.event.HandlerList

/**
 * A player joined a team, or was revived in it.
 */
class TeamSpawnEvent(val fightPlayer: FightPlayer) : Event() {

    override fun getHandlers() = handlerList

    companion object {
        @JvmStatic
        val handlerList = HandlerList()
    }
}

/**
 * A player of a team died or left during the fight, the player stays in the team as out.
 */
class TeamDeathEvent(val fightPlayer: FightPlayer) : Event() {

    override fun getHandlers() = handlerList

    companion object {
        @JvmStatic
        val handlerList = HandlerList()
    }
}

/**
 * A player was removed from a team.
 */
class TeamLeaveEvent(val fightPlayer: FightPlayer) : Event() {

    override fun getHandlers() = handlerList

    companion object {
        @JvmStatic
        val handlerList = HandlerList()
    }
}

/**
 * A player may now board the schematic of the other team.
 */
class BoardingEvent(val fightPlayer: FightPlayer) : Event() {

    override fun getHandlers() = handlerList

    companion object {
        @JvmStatic
        val handlerList = HandlerList()
    }
}

/**
 * The fight was saved in the database with the id.
 */
class FightSavedEvent(val fightId: Int) : Event() {

    override fun getHandlers() = handlerList

    companion object {
        @JvmStatic
        val handlerList = HandlerList()
    }
}
