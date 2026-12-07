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

package de.steamwar.fightsystem

import de.chaoscaot.assayer.*
import de.steamwar.fightsystem.fight.Fight
import de.steamwar.fightsystem.fight.FightTeam
import de.steamwar.fightsystem.listener.Shutdown
import de.steamwar.fightsystem.states.FightState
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
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.entity.Player
import org.bukkit.event.player.PlayerQuitEvent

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
    val region = extendRegion
    val other = Fight.getOpposite(this).extendRegion
    val z = if (other.minZ > region.minZ) region.maxZ - 2 else region.minZ + 1
    return Location(world, region.minX + region.sizeX / 2.0 + offset, -58.0, z.toDouble())
}

private fun BlockPos.isAt(location: Location) = x == location.blockX && y == location.blockY && z == location.blockZ

private suspend fun TestContext.awaitLeaderSetup() =
    awaitCondition(message = "the fight did not return to the leader setup") { FightState.getFightState() == FightState.PRE_LEADER_SETUP }

class FightSystemSpec : PaperSpec({
    // FightSystem stops when the last player leaves, the specs need the server after their players left
    beforeAll {
        PlayerQuitEvent.getHandlerList().registeredListeners
            .filter { it.listener is Shutdown }
            .forEach { PlayerQuitEvent.getHandlerList().unregister(it.listener) }
    }

    test("FightSystem enables") {
        plugin("FightSystem").isEnabled shouldBe true
    }

    describe("teams") {
        test("the first two players lead the teams") {
            awaitLeaderSetup()
            val first = player("Tester1")
            val firstTeam = Fight.getPlayerTeam(first).shouldNotBeNull()
            firstTeam.isPlayerLeader(first) shouldBe true
            FightState.getFightState() shouldBe FightState.PRE_LEADER_SETUP

            val second = player("Tester2")
            val secondTeam = Fight.getPlayerTeam(second).shouldNotBeNull()
            secondTeam shouldBe Fight.getOpposite(firstTeam)
            secondTeam.isPlayerLeader(second) shouldBe true
            FightState.getFightState() shouldBe FightState.PRE_SCHEM_SETUP
        }

        test("leaders get the item to choose their schematic") {
            awaitLeaderSetup()
            val leader = player("Tester1")
            Fight.getPlayerTeam(leader).shouldNotBeNull()
            leader.inventory.shouldContainItem(Material.CAULDRON)
        }

        test("the fight returns to the leader setup when a leader leaves") {
            awaitLeaderSetup()
            player("Tester1")
            val second = player("Tester2")
            FightState.getFightState() shouldBe FightState.PRE_SCHEM_SETUP

            second.quit()

            awaitLeaderSetup()
        }
    }

    describe("tech hider") {
        test("hides the blocks in the area of the other team") {
            awaitLeaderSetup()
            val teams = Fight.teams().toList()
            val hidden = teams.associateWith { it.frontLocation(world, 0) }
            hidden.values.forEach { setBlock(it, Material.REDSTONE_BLOCK) }

            val player = player("Tester1")
            val own = Fight.getPlayerTeam(player).shouldNotBeNull()
            val enemy = Fight.getOpposite(own)

            eventually {
                player.clientBlock(hidden.getValue(own)).block shouldBe Blocks.REDSTONE_BLOCK
                player.clientBlock(hidden.getValue(enemy)).block shouldBe Blocks.END_STONE
            }
        }

        test("hides single blocks placed in the area of the other team") {
            awaitLeaderSetup()
            val player = player("Tester1")
            val own = Fight.getPlayerTeam(player).shouldNotBeNull()
            val ownBlock = own.frontLocation(world, 2)
            val enemyBlock = Fight.getOpposite(own).frontLocation(world, 2)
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
            val own = Fight.getPlayerTeam(player).shouldNotBeNull()
            val enemy = Fight.getOpposite(own)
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
})
