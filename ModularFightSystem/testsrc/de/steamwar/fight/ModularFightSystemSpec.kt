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
package de.steamwar.fight

import de.chaoscaot.assayer.*
import de.steamwar.fight.fight.FightPhase
import de.steamwar.fight.fight.FightTeam
import de.steamwar.gamecore.lifecycle.ServerLifecycle
import de.steamwar.gamecore.message.LocalizedMessage
import net.minecraft.core.BlockPos
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket
import net.minecraft.network.protocol.game.ClientboundBundlePacket
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket
import net.minecraft.server.MinecraftServer
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.chunk.LevelChunkSection
import net.minecraft.world.level.chunk.PalettedContainerFactory
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.WorldCreator
import org.bukkit.WorldType
import org.bukkit.entity.Player
import org.bukkit.event.player.PlayerQuitEvent
import kotlin.time.Duration.Companion.seconds

private val fight get() = ModularFightSystem.fight

private suspend inline fun <reified T : Packet<*>> Player.received(): List<T> = receivedPackets().flatMap { packet ->
    if (packet is ClientboundBundlePacket) packet.subPackets().toList() else listOf(packet)
}.filterIsInstance<T>()

/** The block the client of the player knows at the location, decoded from the last chunk packet it got */
private suspend fun Player.clientBlock(location: Location): BlockState {
    val chunkX = location.blockX shr 4
    val chunkZ = location.blockZ shr 4
    val packet = received<ClientboundLevelChunkWithLightPacket>().lastOrNull { it.x() == chunkX && it.z() == chunkZ }
        ?: fail("$name did not receive the chunk $chunkX, $chunkZ")

    val buffer = packet.chunkData().readBuffer
    val factory = PalettedContainerFactory.create(MinecraftServer.getServer().registryAccess())
    val sectionIndex = (location.blockY - location.world.minHeight) shr 4
    var section: LevelChunkSection? = null
    repeat(sectionIndex + 1) {
        section = LevelChunkSection(factory).apply { read(buffer) }
    }
    return section!!.getBlockState(location.blockX and 15, location.blockY and 15, location.blockZ and 15)
}

/** A location inside the area of the team, at its side facing the other team */
private fun FightTeam.frontLocation(world: World, offset: Int): Location {
    val region = area.extend
    val other = opposite.area.extend
    val z = if (other.minZ > region.minZ) region.maxZ - 2 else region.minZ + 1
    return Location(world, region.minX + region.sizeX / 2.0 + offset, -58.0, z.toDouble())
}

private fun BlockPos.isAt(location: Location) = x == location.blockX && y == location.blockY && z == location.blockZ

private suspend fun TestContext.awaitLeaderSetup() =
    awaitCondition(message = "the fight did not return to the leader setup") { fight.phase == FightPhase.PRE_LEADER_SETUP }

class ModularFightSystemSpec : PaperSpec({
    // The server stops when the last player leaves, the specs need the server after their players left
    beforeAll {
        PlayerQuitEvent.getHandlerList().registeredListeners
            .filter { it.listener is ServerLifecycle.ShutdownWhenEmpty }
            .forEach { PlayerQuitEvent.getHandlerList().unregister(it.listener) }

        // The arena is reset from the world in the folder backup, the test world has none. Created on the first reset
        // it would be a normal world, a flat one like the test world resets the arena to what it was.
        WorldCreator(world.name + "/backup").type(WorldType.FLAT).createWorld()?.let { Bukkit.unloadWorld(it, true) }
    }

    test("ModularFightSystem enables") {
        plugin("ModularFightSystem").isEnabled shouldBe true
    }

    describe("teams") {
        test("the first two players lead the teams") {
            awaitLeaderSetup()
            val first = player("Tester1")
            val firstTeam = fight.team(first).shouldNotBeNull()
            firstTeam.leader?.player shouldBe first
            fight.phase shouldBe FightPhase.PRE_LEADER_SETUP

            val second = player("Tester2")
            val secondTeam = fight.team(second).shouldNotBeNull()
            secondTeam shouldBe firstTeam.opposite
            secondTeam.leader?.player shouldBe second
            fight.phase shouldBe FightPhase.PRE_SCHEM_SETUP
        }

        test("leaders get the item to choose their schematic") {
            awaitLeaderSetup()
            val leader = player("Tester1")
            fight.team(leader).shouldNotBeNull()
            leader.inventory.shouldContainItem(Material.CAULDRON)
        }

        test("the fight returns to the leader setup when a leader leaves") {
            awaitLeaderSetup()
            player("Tester1")
            val second = player("Tester2")
            fight.phase shouldBe FightPhase.PRE_SCHEM_SETUP

            second.quit()

            awaitLeaderSetup()
        }
    }

    describe("join requests") {
        test("declining a request again leaves the next request of the player open") {
            awaitLeaderSetup()
            player("Tester1")
            player("Tester2")
            val spectator = player("Tester3")
            fight.team(spectator) shouldBe null
            val team = fight.teams.blue

            fight.joinRequests.request(spectator, team)
            val stale = fight.joinRequests[spectator].shouldNotBeNull()
            stale.decline()
            fight.joinRequests[spectator] shouldBe null

            // The leader declines the first request a second time from a menu opened before
            fight.joinRequests.request(spectator, team)
            val next = fight.joinRequests[spectator].shouldNotBeNull()
            stale.decline()
            (fight.joinRequests[spectator] === next) shouldBe true
            next.decline()
        }
    }

    describe("tech hider") {
        test("hides the blocks in the area of the other team") {
            awaitLeaderSetup()
            val hidden = fight.teams.associateWith { it.frontLocation(world, 0) }
            hidden.values.forEach { setBlock(it, Material.REDSTONE_BLOCK) }

            val player = player("Tester1")
            val own = fight.team(player).shouldNotBeNull()

            eventually {
                player.clientBlock(hidden.getValue(own)).block shouldBe Blocks.REDSTONE_BLOCK
                player.clientBlock(hidden.getValue(own.opposite)).block shouldBe Blocks.END_STONE
            }
        }

        test("hides single blocks placed in the area of the other team") {
            awaitLeaderSetup()
            val player = player("Tester1")
            val own = fight.team(player).shouldNotBeNull()
            val ownBlock = own.frontLocation(world, 2)
            val enemyBlock = own.opposite.frontLocation(world, 2)
            // Changes of chunks the client does not have yet come with the chunk
            eventually { player.clientBlock(ownBlock); player.clientBlock(enemyBlock) }
            player.clearReceived()

            // One change per tick and section, the server sends them as single block updates
            setBlock(ownBlock, Material.REDSTONE_BLOCK)
            awaitTicks(2)
            setBlock(enemyBlock, Material.REDSTONE_BLOCK)

            eventually {
                val updates = player.received<ClientboundBlockUpdatePacket>()
                (updates.lastOrNull { it.pos.isAt(ownBlock) } ?: fail("no update of the own block")).blockState.block shouldBe Blocks.REDSTONE_BLOCK
                (updates.lastOrNull { it.pos.isAt(enemyBlock) } ?: fail("no update of the enemy block")).blockState.block shouldBe Blocks.END_STONE
            }
        }

        test("hides blocks changed together in the area of the other team") {
            awaitLeaderSetup()
            val player = player("Tester1")
            val enemy = fight.team(player).shouldNotBeNull().opposite
            val hidden = enemy.frontLocation(world, 4)
            val visible = enemy.frontLocation(world, 5)
            eventually { player.clientBlock(hidden) }
            player.clearReceived()

            // Several changes in a section within a tick, the server sends them in one section update
            setBlock(hidden, Material.REDSTONE_BLOCK)
            setBlock(visible, Material.STONE)

            eventually {
                val states = mutableMapOf<BlockPos, BlockState>()
                player.received<ClientboundSectionBlocksUpdatePacket>().forEach { it.runUpdates { pos, state -> states[pos.immutable()] = state } }
                (states.entries.lastOrNull { it.key.isAt(hidden) } ?: fail("no update of the hidden block")).value.block shouldBe Blocks.END_STONE
                (states.entries.lastOrNull { it.key.isAt(visible) } ?: fail("no update of the visible block")).value.block shouldBe Blocks.STONE
            }
        }
    }

    describe("fight") {
        test("the fighters may board once their boarding stage started") {
            awaitLeaderSetup()
            val first = player("Tester1")
            player("Tester2")
            val fighter = fight.fightPlayer(first).shouldNotBeNull()

            fight.phases.switchTo(FightPhase.PRE_RUNNING)
            fight.phases.switchTo(FightPhase.RUNNING)
            fighter.canBoard shouldBe false
            awaitCondition(timeout = 5.seconds, message = "the fighter could not board") { fighter.canBoard }

            fight.win(null, "Test", LocalizedMessage("WIN_FIGHTLEADER"))
            fight.phase shouldBe FightPhase.SPECTATE
            fight.phases.switchTo(FightPhase.PRE_LEADER_SETUP)
        }

        test("the time running out after a deciding event keeps the winner") {
            awaitLeaderSetup()
            val first = player("Tester1")
            player("Tester2")
            val winner = fight.team(first).shouldNotBeNull()

            fight.phases.switchTo(FightPhase.PRE_RUNNING)
            fight.phases.switchTo(FightPhase.RUNNING)
            // The last fighter of the other team dies, the fight ends a tick later. The time runs out before.
            fight.decide(winner, "AllDead", LocalizedMessage("WIN_ALL_DEAD", winner.opposite.prefix))
            fight.win(null, "Timeout", LocalizedMessage("WIN_TIME_OVER"))
            fight.phase shouldBe FightPhase.RUNNING

            awaitCondition(timeout = 5.seconds, message = "the decided fight did not end") { fight.phase == FightPhase.SPECTATE }
            fight.winner shouldBe winner
            fight.winReason shouldBe "AllDead"
            fight.phases.switchTo(FightPhase.PRE_LEADER_SETUP)
        }
    }
})
