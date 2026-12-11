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

package de.steamwar.fight.wincondition

import de.steamwar.fight.countdown.FightCountdown
import de.steamwar.fight.event.TeamDeathEvent
import de.steamwar.fight.fight.Fight
import de.steamwar.fight.fight.FightPhase
import de.steamwar.fight.fight.FightTeam
import de.steamwar.gamecore.message.LocalizedMessage
import de.steamwar.gamecore.phase.PhaseFeature
import de.steamwar.gamecore.phase.phases
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.Sound
import org.bukkit.block.Block
import org.bukkit.block.data.Waterlogged
import org.bukkit.entity.EntityType
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.entity.EntityExplodeEvent
import org.bukkit.event.entity.EntitySpawnEvent

/**
 * A win condition that shows its state per team in the boss bar.
 */
interface DisplayedWinCondition {
    fun display(team: FightTeam): LocalizedMessage
}

/**
 * The win conditions of the game mode. Win conditions of special game modes are not supported, the fight runs
 * without them.
 */
class WinConditions(private val fight: Fight) {

    private val displayed = mutableListOf<DisplayedWinCondition>()

    /** The share of destroyed blocks per team, if the game mode counts it */
    var percent: PercentWinCondition? = null
        private set

    private val params = fight.config.WinConditionParams

    init {
        if (fight.settings.runsItself) {
            fight.config.WinConditions.forEach { name ->
                when (name) {
                    "TIMEOUT" -> timeout { fight.win(null, "Timeout", LocalizedMessage("WIN_TIME_OVER")) }
                    "HEART_RATIO_TIMEOUT" -> timeout { comparisonWin("HeartTimeout", "WIN_MORE_HEALTH") { it.heartRatio } }
                    "PERCENT_TIMEOUT" -> timeout { comparisonWin("PercentTimeout", "WIN_LESS_DAMAGE") { -percentWinCondition().percent(it) } }
                    "ALL_DEAD" -> fight.phases.listener(FightPhase.INGAME, AllDead())
                    "CAPTAIN_DEAD" -> fight.phases.listener(FightPhase.INGAME, CaptainDead())
                    "PERCENT_SYSTEM" -> displayed += percentWinCondition()
                    "TIME_TECH_KO" -> fight.phases.bind(phases(FightPhase.RUNNING), TimeTechKO())
                    "WATER_TECH_KO" -> displayed += BlocksTechKO("BAR_WATER", ::isWater)
                    else -> fight.plugin.logger.warning("Win condition $name is not supported, it is ignored")
                }
            }
            if (fight.event != null) fight.phases.onEnter(phases(FightPhase.PRE_RUNNING)) { teamsOffline() }
        }
    }

    /**
     * What the win conditions show in the boss bar for the team.
     */
    fun displays(team: FightTeam) = displayed.map { it.display(team) }

    private fun percentWinCondition() = percent ?: PercentWinCondition().also { percent = it }

    /**
     * The fight ends after the timeout time of the game mode.
     */
    private fun timeout(timeOver: () -> Unit) {
        fight.phases.bind(phases(FightPhase.RUNNING), object : PhaseFeature {
            private var countdown: FightCountdown? = null

            override fun enable() {
                val started = FightCountdown(fight, params.TimeoutTime, LocalizedMessage("RUNNING_COUNTDOWN"), Sound.BLOCK_NOTE_BLOCK_BASS, onFinish = timeOver)
                countdown = started
                fight.timeOverCountdown = started
                started.start()
            }

            // The stopped countdown stays in the fight, the statistics save the time that was left
            override fun disable() {
                countdown?.stop()
                countdown = null
            }
        })
    }

    /**
     * The team with the highest value wins, a draw if both are equal.
     */
    private fun comparisonWin(reason: String, winMessage: String, value: (FightTeam) -> Double) {
        val blue = value(fight.teams.blue)
        val red = value(fight.teams.red)
        when {
            blue > red -> fight.win(fight.teams.blue, reason, LocalizedMessage(winMessage, fight.teams.blue.coloredName))
            red > blue -> fight.win(fight.teams.red, reason, LocalizedMessage(winMessage, fight.teams.red.coloredName))
            else -> fight.win(null, reason, LocalizedMessage("WIN_TIME_OVER"))
        }
    }

    /**
     * In events, a team without players loses when the fight starts.
     */
    private fun teamsOffline() {
        val offline = fight.teams.filter { team -> team.members.none { it.online } }
        when (offline.size) {
            2 -> fight.win(null, "TeamOffline", LocalizedMessage("WIN_OFFLINE_BOTH"))
            1 -> fight.win(offline[0].opposite, "TeamOffline", LocalizedMessage("WIN_OFFLINE", offline[0].coloredName))
        }
    }

    /**
     * Ends the fight after the event that decided it, so the recording and the other listeners still see it.
     */
    private fun winNextTick(winner: FightTeam?, reason: String, subtitle: LocalizedMessage) {
        Bukkit.getScheduler().runTask(fight.plugin, Runnable { fight.win(winner, reason, subtitle) })
    }

    private inner class AllDead : Listener {
        @EventHandler
        fun onTeamDeath(event: TeamDeathEvent) {
            val team = event.fightPlayer.team
            if (team.alivePlayers == 0) winNextTick(team.opposite, "AllDead", LocalizedMessage("WIN_ALL_DEAD", team.prefix))
        }
    }

    private inner class CaptainDead : Listener {
        @EventHandler
        fun onTeamDeath(event: TeamDeathEvent) {
            val leader = event.fightPlayer
            if (!leader.isLeader) return
            winNextTick(leader.team.opposite, "LeaderDead", LocalizedMessage("WIN_LEADER_DEAD", leader.team.prefix + leader.name))
        }
    }

    /**
     * Counts the blocks destroyed by TNT in each schematic, a team loses when the share reaches the percent of the game
     * mode.
     */
    inner class PercentWinCondition : DisplayedWinCondition, Listener {

        private val totalBlocks = HashMap<FightTeam, Int>()
        private val currentBlocks = HashMap<FightTeam, Int>()
        private val countAnyBlock = HashMap<FightTeam, Boolean>()

        init {
            fight.phases.onEnter(phases(FightPhase.RUNNING)) { fight.teams.forEach(::count) }
            fight.phases.listener(phases(FightPhase.RUNNING), this)
        }

        private fun counts(block: Block, team: FightTeam) = countAnyBlock[team] == true || (block.type in params.Blocks) == params.BlocksWhitelist

        private fun count(team: FightTeam) {
            var total = 0
            team.pasteRegion.forEachBlock { x, y, z -> if ((fight.world.getBlockAt(x, y, z).type in params.Blocks) == params.BlocksWhitelist) total++ }
            // A schematic without counted blocks (like a dirt block): every block counts
            countAnyBlock[team] = total == 0
            if (total == 0) total = team.pasteRegion.volume
            totalBlocks[team] = total
            currentBlocks[team] = total
        }

        fun percent(team: FightTeam): Double {
            val total = totalBlocks[team] ?: return 0.0
            val current = currentBlocks[team] ?: return 0.0
            if (current >= total) return 0.0
            return (total - current) * 100 / total.toDouble()
        }

        override fun display(team: FightTeam) =
            LocalizedMessage("BAR_PERCENT", team.prefix + Math.round(10000.0 * (1.0 - percent(team) / params.PercentWin)) / 100.0)

        private fun boardingTime(): Boolean {
            val firstStage = fight.config.EnterStages.firstOrNull() ?: return false
            val elapsed = fight.timeOverCountdown?.elapsed ?: return false
            return elapsed >= firstStage
        }

        @EventHandler
        fun onEntityExplode(event: EntityExplodeEvent) {
            if (event.entityType != EntityType.TNT) return
            val team = fight.teams.firstOrNull { it.extendRegion.contains(event.entity.location) } ?: return
            if (!params.PercentEntern && boardingTime()) return

            val destroyed = event.blockList().count { counts(it, team) }
            currentBlocks[team] = (currentBlocks[team] ?: 0) - destroyed

            if (percent(team) >= params.PercentWin) winNextTick(team.opposite, "Percent", LocalizedMessage("WIN_PERCENT", team.coloredName))
        }
    }

    /**
     * A team loses once its schematic has none of the blocks left, checked every ten seconds.
     */
    private inner class BlocksTechKO(private val barMessage: String, private val matches: (Block) -> Boolean) : DisplayedWinCondition {

        private val blocks = HashMap<FightTeam, MutableList<Block>>()

        init {
            fight.phases.onEnter(FightPhase.INGAME) { fight.teams.forEach(::find) }
            fight.phases.task(FightPhase.INGAME, 200, 200) { fight.teams.forEach(::check) }
        }

        private fun find(team: FightTeam) {
            val found = mutableListOf<Block>()
            team.extendRegion.forEachBlock { x, y, z -> fight.world.getBlockAt(x, y, z).takeIf(matches)?.let(found::add) }
            blocks[team] = found
        }

        private fun check(team: FightTeam) {
            val teamBlocks = blocks[team] ?: return
            // A schematic without these blocks can not lose by them
            if (teamBlocks.isEmpty()) return

            teamBlocks.removeIf { !matches(it) }
            if (teamBlocks.isEmpty()) fight.win(team.opposite, "WaterTechKO", LocalizedMessage("WIN_TECHKO", team.coloredName))
        }

        override fun display(team: FightTeam) = LocalizedMessage(barMessage, team.prefix + (blocks[team]?.size ?: 0))
    }

    /**
     * A team that does not hit the other schematic with TNT for the tech KO time loses.
     */
    private inner class TimeTechKO : PhaseFeature, Listener {

        private val halfTime = params.TechKoTime / 2
        private val spawnedBy = HashMap<Int, FightTeam>()
        private val idleTime = HashMap<FightTeam, Int>()
        private val countdowns = HashMap<FightTeam, FightCountdown>()
        private var task: org.bukkit.scheduler.BukkitTask? = null

        override fun enable() {
            fight.teams.forEach { idleTime[it] = halfTime }
            org.bukkit.Bukkit.getPluginManager().registerEvents(this, fight.plugin)
            task = org.bukkit.Bukkit.getScheduler().runTaskTimer(fight.plugin, Runnable { tick() }, 20, 20)
        }

        override fun disable() {
            org.bukkit.event.HandlerList.unregisterAll(this)
            task?.cancel()
            task = null
            spawnedBy.clear()
            idleTime.clear()
            countdowns.values.forEach { it.stop() }
            countdowns.clear()
        }

        private fun tick() {
            idleTime.keys.toList().forEach { team ->
                val time = idleTime.getValue(team) - 1
                idleTime[team] = time
                if (time == 0) {
                    val countdown = FightCountdown(fight, halfTime, LocalizedMessage("TECHKO_COUNTDOWN", team.coloredName), Sound.BLOCK_NOTE_BLOCK_PLING, mainCountdown = false) {
                        fight.win(team.opposite, "TechKO", LocalizedMessage("WIN_TECHKO", team.coloredName))
                    }
                    countdowns[team] = countdown
                    countdown.start()
                }
            }
        }

        @EventHandler
        fun onSpawn(event: EntitySpawnEvent) {
            if (event.entityType != EntityType.TNT) return
            fight.teams.firstOrNull { it.extendRegion.contains(event.location) }?.let { spawnedBy[event.entity.entityId] = it }
        }

        @EventHandler
        fun onExplode(event: EntityExplodeEvent) {
            if (event.entityType != EntityType.TNT) return
            val spawner = spawnedBy.remove(event.entity.entityId) ?: return
            if (spawner.opposite.extendRegion.contains(event.location)) {
                idleTime[spawner] = halfTime
                countdowns.remove(spawner)?.stop()
            }
        }
    }

    private companion object {
        fun isWater(block: Block): Boolean {
            if (block.type == Material.WATER) return true
            return (block.blockData as? Waterlogged)?.isWaterlogged == true
        }
    }
}
