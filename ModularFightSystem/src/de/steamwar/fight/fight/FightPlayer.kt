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

package de.steamwar.fight.fight

import de.steamwar.fight.countdown.FightCountdown
import de.steamwar.fight.event.BoardingEvent
import de.steamwar.fight.event.TeamDeathEvent
import de.steamwar.fight.kit.Kit
import de.steamwar.gamecore.message.LocalizedMessage
import de.steamwar.gamecore.team.TeamMember
import de.steamwar.sql.SteamwarUser
import net.md_5.bungee.api.ChatMessageType
import org.bukkit.Bukkit
import org.bukkit.Sound
import org.bukkit.entity.Player
import java.util.UUID

/**
 * A player in a team of the fight. Players that died or left during the fight stay in their team as out.
 */
class FightPlayer internal constructor(val team: FightTeam, player: Player) : TeamMember {

    private val fight = team.fight

    override val uuid: UUID = player.uniqueId
    val userId: Int = SteamwarUser.get(uuid)!!.getId()
    val name: String = player.name

    private var lastPlayer: Player = player

    /** The player, also after a reconnect. Offline players keep the last instance. */
    val player: Player
        get() = Bukkit.getPlayer(uuid)?.also { lastPlayer = it } ?: lastPlayer

    val online: Boolean
        get() = Bukkit.getPlayer(uuid) != null

    var kit: Kit = fight.kits.byName(fight.config.Kits.MemberDefault) ?: fight.kits.kits.first()

    var kills = 0
        private set

    var alive = true
        private set

    private var boardingCountdown: FightCountdown? = null

    val isLeader: Boolean
        get() = team.leader == this

    /** The player may board the schematic of the other team */
    val canBoard: Boolean
        get() = boardingCountdown?.let { !it.running } ?: false

    /**
     * Gives the kit to the player, replacing the hotbar.
     */
    fun giveKit() {
        val player = player
        fight.hotbars.service.clear(player)
        player.closeInventory()
        kit.give(player)
    }

    internal fun revive() {
        alive = true
    }

    fun addKill() {
        kills++
    }

    /**
     * The player died or left during the fight.
     */
    fun setOut() {
        alive = false
        stopBoardingCountdown()
        Bukkit.getPluginManager().callEvent(TeamDeathEvent(this))
    }

    /**
     * Starts the countdown until the player may board, if the game mode has boarding stages. The time already fought
     * counts.
     */
    internal fun startBoardingCountdown() {
        val stages = fight.config.EnterStages
        if (kit.enterStage !in stages.indices) return

        var time = stages[kit.enterStage]
        fight.timeOverCountdown?.let { time -= it.elapsed }

        val countdown = FightCountdown(
            fight, time.coerceAtLeast(0), LocalizedMessage("ENTERN_COUNTDOWN"), Sound.BLOCK_NOTE_BLOCK_PLING,
            audience = { listOfNotNull(Bukkit.getPlayer(uuid)) }, mainCountdown = false,
        ) {
            Bukkit.getPluginManager().callEvent(BoardingEvent(this))
            Bukkit.getPlayer(uuid)?.let { fight.message.sendPrefixless("ENTERN_ALLOWED", it, ChatMessageType.ACTION_BAR) }
        }
        boardingCountdown = countdown
        countdown.start()
    }

    internal fun stopBoardingCountdown() {
        boardingCountdown?.stop()
        boardingCountdown = null
    }

    override fun toString() = name
}
