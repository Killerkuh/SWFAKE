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
package de.steamwar.replayplayer

import de.chaoscaot.assayer.*
import de.steamwar.fight.ModularFightSystem
import de.steamwar.fight.event.FightSavedEvent
import de.steamwar.fight.fight.FightPhase
import de.steamwar.fight.fight.FightTeam
import de.steamwar.gamecore.config.WorldConfig
import de.steamwar.gamecore.lifecycle.ServerLifecycle
import de.steamwar.gamecore.message.LocalizedMessage
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.WorldCreator
import org.bukkit.WorldType
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerQuitEvent
import java.io.File
import java.nio.file.Files
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

private val fight get() = ModularFightSystem.fight

/** Where the spec stores the replays of the saved fights, the production servers store them in /mnt/storage/replays */
private val replays: File = Files.createTempDirectory("replays").toFile()

/**
 * Stores the recording of a saved fight like the ReplayRecorder does on the production servers, before it tries to
 * move it to the storage the test server does not have.
 */
private val storeReplay = object : Listener {}

/** A location inside the area of the team, at its side facing the other team */
private fun FightTeam.frontLocation(world: World): Location {
    val region = area.extend
    val other = opposite.area.extend
    val z = if (other.minZ > region.minZ) region.maxZ - 2 else region.minZ + 1
    return Location(world, region.minX + region.sizeX / 2.0, -58.0, z.toDouble())
}

private suspend fun TestContext.awaitLeaderSetup() =
    awaitCondition(message = "the fight did not return to the leader setup") { fight.phase == FightPhase.PRE_LEADER_SETUP }

class ReplayRoundTripSpec : PaperSpec({
    beforeAll {
        // The server stops when the last player leaves, the replay is played after the fighters left
        PlayerQuitEvent.getHandlerList().registeredListeners
            .filter { it.listener is ServerLifecycle.ShutdownWhenEmpty }
            .forEach { PlayerQuitEvent.getHandlerList().unregister(it.listener) }

        // The arena is reset from the world in the folder backup, the test world has none. Created on the first reset
        // it would be a normal world, a flat one like the test world resets the arena to what it was.
        WorldCreator(world.name + "/backup").type(WorldType.FLAT).createWorld()?.let { Bukkit.unloadWorld(it, true) }

        server.pluginManager.registerEvent(FightSavedEvent::class.java, storeReplay, EventPriority.LOWEST, { _, event ->
            val recording = WorldConfig.file("recording.recording")
            if (event is FightSavedEvent && recording.exists()) {
                Files.move(recording.toPath(), File(replays, "${event.fightId}.replay").toPath())
            }
        }, harness)
    }

    afterAll {
        HandlerList.unregisterAll(storeReplay)
        replays.deleteRecursively()
    }

    test("ReplayPlayer leaves the fight alone without a replay") {
        plugin("ReplayPlayer").isEnabled shouldBe true
        plugin("ReplayRecorder").isEnabled shouldBe true
        fight.settings.runsItself shouldBe true
        fight.settings.saveStatistics shouldBe true
    }

    test("a recorded fight is replayed in the reset arena", timeout = 2.minutes) {
        awaitLeaderSetup()
        val first = player("Tester1")
        val second = player("Tester2")
        fight.phase shouldBe FightPhase.PRE_SCHEM_SETUP
        val placed = fight.teams.blue.frontLocation(world)
        placed.block.type shouldBe Material.AIR

        fight.phases.switchTo(FightPhase.POST_SCHEM_SETUP)
        fight.phases.switchTo(FightPhase.PRE_RUNNING)
        fight.phases.switchTo(FightPhase.RUNNING)
        val block = setBlock(placed, Material.EMERALD_BLOCK)
        awaitTicks(5)

        // The recording is closed when the fight ends and stored once the fight is saved, a tick later
        val saved = expectEvent<FightSavedEvent> { fight.win(null, "Test", LocalizedMessage("WIN_FIGHTLEADER")) }
        val replay = File(replays, "${saved.fightId}.replay")
        replay.exists() shouldBe true

        first.quit()
        second.quit()
        fight.phases.switchTo(FightPhase.PRE_LEADER_SETUP)
        awaitCondition(message = "the arena was not reset") { block.type == Material.AIR }

        var ended = false
        // The replay ends with the fight it shows: the result is shown and that fight is saved too
        expectEvent<FightSavedEvent>(timeout = 30.seconds) {
            ReplayProcessor(fight, FileSource(replay)) { ended = true }
            awaitCondition(timeout = 15.seconds, message = "the replay did not place the block") { block.type == Material.EMERALD_BLOCK }
            awaitCondition(timeout = 15.seconds, message = "the replay did not end") { ended }
        }
        fight.phase shouldBe FightPhase.SPECTATE

        fight.phases.switchTo(FightPhase.PRE_LEADER_SETUP)
        awaitLeaderSetup()
    }
})
