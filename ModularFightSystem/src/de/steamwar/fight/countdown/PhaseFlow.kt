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

package de.steamwar.fight.countdown

import de.steamwar.fight.fight.Fight
import de.steamwar.fight.fight.FightPhase
import de.steamwar.gamecore.lifecycle.ServerLifecycle
import de.steamwar.gamecore.message.LocalizedMessage
import de.steamwar.gamecore.phase.PhaseFeature
import de.steamwar.gamecore.phase.phases
import de.steamwar.gamecore.world.ArenaReset
import org.bukkit.Bukkit
import org.bukkit.GameMode
import org.bukkit.Sound

/**
 * Moves the fight through its phases: the countdowns of the phases, the kits at the start, spectating after the fight
 * and the reset for the next fight.
 */
class PhaseFlow(private val fight: Fight) {

    private val times = fight.config.Times

    init {
        if (fight.settings.runsItself) {
            countdown(FightPhase.PRE_SCHEM_SETUP, times.PreSchemPasteDuration, "PRE_SCHEM_COUNTDOWN", Sound.BLOCK_NOTE_BLOCK_PLING) {
                fight.phases.switchTo(FightPhase.POST_SCHEM_SETUP)
            }
            if (fight.settings.limitedSetup) {
                countdown(FightPhase.POST_SCHEM_SETUP, times.SetupDuration, "POST_SCHEM_COUNTDOWN", null) {
                    fight.phases.switchTo(FightPhase.PRE_RUNNING)
                }
            }
            countdown(FightPhase.PRE_RUNNING, times.PreFightDuration, "PRE_RUNNING_COUNTDOWN", Sound.BLOCK_NOTE_BLOCK_PLING, showLevel = true) {
                fight.phases.switchTo(FightPhase.RUNNING)
            }
            if (!fight.config.Arena.Leaveable) {
                countdown(FightPhase.PRE_LEADER_SETUP, times.NoPlayersOnlineDuration, "SHUTDOWN_COUNTDOWN", null) { Bukkit.shutdown() }
            }

            fight.phases.onEnter(phases(FightPhase.PRE_SCHEM_SETUP)) { fight.playSound(Sound.BLOCK_NOTE_BLOCK_PLING, 100.0f, 2.0f) }
            fight.phases.onEnter(phases(FightPhase.POST_SCHEM_SETUP)) { giveLeaderHotbars() }
            fight.phases.bind(FightPhase.INGAME, Kits())
            fight.phases.bind(phases(FightPhase.RUNNING), Boarding())
            fight.phases.bind(phases(FightPhase.SPECTATE), Spectate())
        }

        val spectateDuration = fight.settings.spectateDuration ?: times.SpectatorDuration
        // An event fight is played once, its result must not be overwritten by another fight
        if (fight.settings.restartAfterFight && fight.event == null) {
            countdown(FightPhase.SPECTATE, spectateDuration, "SPECTATE_COUNTDOWN", Sound.BLOCK_NOTE_BLOCK_PLING) {
                fight.phases.switchTo(FightPhase.PRE_LEADER_SETUP)
            }
            fight.phases.onLeave(FightPhase.SCHEMATIC_PASTED) {
                // A tick later: the hiders handle the phase change first
                Bukkit.getScheduler().runTask(fight.plugin, Runnable { resetArena() })
            }
            fight.phases.onEnter(phases(FightPhase.PRE_LEADER_SETUP)) {
                Bukkit.getScheduler().runTask(fight.plugin, Runnable { fight.teams.forEach { it.reset() } })
            }
        } else {
            countdown(FightPhase.SPECTATE, spectateDuration, "SHUTDOWN_COUNTDOWN", Sound.BLOCK_NOTE_BLOCK_PLING) {
                ServerLifecycle.staggeredShutdown(fight.plugin)
            }
        }
    }

    private fun countdown(phase: FightPhase, duration: Int, appendix: String, sound: Sound?, showLevel: Boolean = false, onFinish: () -> Unit) {
        fight.phases.bind(phases(phase), object : PhaseFeature {
            private var countdown: FightCountdown? = null

            override fun enable() {
                countdown = FightCountdown(fight, duration, LocalizedMessage(appendix), sound, showLevel, onFinish = onFinish).also { it.start() }
            }

            override fun disable() {
                countdown?.stop()
                countdown = null
            }
        })
    }

    private fun giveLeaderHotbars() {
        fight.teams.forEach { team ->
            team.leader?.takeIf { it.online }?.let { fight.hotbars.leaderNotReady.give(it.player, fight.hotbars.service) }
        }
    }

    private fun resetArena() {
        ArenaReset.reset(
            fight.world,
            fight.arena.region,
            removeEntity = { !fight.config.Arena.Leaveable || fight.arena.region.contains(it.location) },
            beforeResend = { fight.hiders.arenaReset() },
        )
    }

    /**
     * The fighters get their kits when the fight starts, and lose them afterwards.
     */
    private inner class Kits : PhaseFeature {
        override fun enable() {
            fight.teams.flatMap { it.members }.filter { it.online }.forEach { it.giveKit() }
        }

        override fun disable() {
            fight.teams.flatMap { it.members }.filter { it.online }.forEach { it.player.inventory.clear() }
        }
    }

    /**
     * The fighters may board the other schematic once the time of their boarding stage passed.
     */
    private inner class Boarding : PhaseFeature {
        override fun enable() {
            fight.teams.flatMap { it.members }.filter { it.alive }.forEach { it.startBoardingCountdown() }
        }

        override fun disable() {
            fight.teams.flatMap { it.members }.forEach {
                val boarded = it.canBoard
                it.stopBoardingCountdown()
                if (boarded) fight.hiders.boardingEnded(it)
            }
        }
    }

    /**
     * After the fight, the fighters watch from their spawn.
     */
    private inner class Spectate : PhaseFeature {
        override fun enable() {
            fight.teams.forEach { team ->
                team.members.filter { it.online }.forEach {
                    it.player.gameMode = GameMode.SPECTATOR
                    it.player.teleport(team.spawn)
                }
            }
        }

        override fun disable() {
            fight.teams.flatMap { it.members }.filter { it.online }.forEach { it.player.gameMode = GameMode.SURVIVAL }
        }
    }
}
