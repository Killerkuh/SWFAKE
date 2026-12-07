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

package de.steamwar.core

import com.comphenix.tinyprotocol.TinyProtocol
import de.chaoscaot.assayer.*
import de.steamwar.entity.*
import de.steamwar.sql.SteamwarUser
import io.netty.buffer.Unpooled
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.*
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.EntityType
import net.minecraft.world.phys.Vec3
import org.bukkit.entity.Player
import java.util.UUID
import java.util.function.BiFunction

/** The packets the player received, with the bundles unpacked */
private suspend fun Player.allPackets(): List<Packet<*>> = receivedPackets().flatMap { packet ->
    if (packet is ClientboundBundlePacket) packet.subPackets().toList() else listOf(packet)
}

private suspend inline fun <reified T : Packet<*>> Player.received(): List<T> = allPackets().filterIsInstance<T>()

/** A packet of the client to interact with (or attack) an entity, the packet has no public constructor */
private fun interactPacket(entityId: Int, attack: Boolean): ServerboundInteractPacket {
    val buffer = FriendlyByteBuf(Unpooled.buffer())
    buffer.writeVarInt(entityId)
    buffer.writeVarInt(if (attack) 1 else 0)
    if (!attack) buffer.writeEnum(InteractionHand.MAIN_HAND)
    buffer.writeBoolean(false)
    return ServerboundInteractPacket.STREAM_CODEC.decode(buffer)
}

/** Lets a packet arrive like one the client sent, through the netty pipeline and TinyProtocol */
private fun Player.sendFromClient(packet: Packet<*>) {
    val channel = TinyProtocol.instance.getChannel(this)
    channel.eventLoop().execute { channel.pipeline().fireChannelRead(packet) }
}

class SpigotCoreSpec : PaperSpec({
    test("SpigotCore and KotlinCore enable") {
        plugin("KotlinCore").isEnabled shouldBe true
        plugin("SpigotCore").isEnabled shouldBe true
    }

    test("Core reads the 1.21 version") {
        Core.getVersion() shouldBe 21
    }

    test("the mixin agent added the world key to ServerPlayer") {
        WorldIdentifier.set("test")
        Class.forName("net.minecraft.server.level.ServerPlayer").getField("steamwar\$worldKey").get(null).toString() shouldContain "steamwar:test"
    }

    test("a player joins") {
        val player = player()
        player.isOnline shouldBe true
    }

    test("a joining player becomes a SteamwarUser") {
        val player = player("NewPlayer")
        val user = SteamwarUser.get(player.uniqueId).shouldNotBeNull()
        user.userName shouldBe "NewPlayer"
    }

    describe("REntityServer") {
        test("spawns a fake player once for its viewers") {
            val player = player()
            val server = REntityServer()
            onCleanup { server.close() }
            server.addPlayer(player)

            val npc = RPlayer(server, UUID.randomUUID(), "Npc", player.location.add(2.0, 0.0, 0.0))

            eventually {
                player.received<ClientboundPlayerInfoUpdatePacket>().flatMap { it.entries() }.map { it.profile()?.name } shouldContain "Npc"
                val spawn = player.received<ClientboundAddEntityPacket>().single { it.id == npc.entityId }
                spawn.type shouldBe EntityType.PLAYER
                spawn.x shouldBe npc.x
            }
        }

        test("moves entities with relative moves and teleports them over long distances") {
            val player = player()
            val server = REntityServer()
            onCleanup { server.close() }
            server.addPlayer(player)
            val start = player.location.add(2.0, 0.0, 0.0)
            val entity = RArmorStand(server, start, RArmorStand.Size.NORMAL)
            eventually { player.received<ClientboundAddEntityPacket>().any { it.id == entity.entityId } shouldBe true }

            player.clearReceived()
            entity.move(start.clone().add(1.0, 0.5, -2.0))
            val move = eventually { player.received<ClientboundMoveEntityPacket.Pos>().single() }
            Vec3(move.xa / 4096.0, move.ya / 4096.0, move.za / 4096.0) shouldBe Vec3(1.0, 0.5, -2.0)

            player.clearReceived()
            // More than the 8 blocks a relative move can carry, but still in the view of the player
            entity.move(start.clone().add(9.0, 0.0, 0.0))
            val teleport = eventually { player.received<ClientboundEntityPositionSyncPacket>().single { it.id() == entity.entityId } }
            teleport.values().position() shouldBe Vec3(start.x + 9.0, start.y, start.z)
        }

        test("sends the text of text displays") {
            val player = player()
            val server = REntityServer()
            onCleanup { server.close() }
            server.addPlayer(player)
            val display = RTextDisplay(server, player.location.add(0.0, 2.0, 0.0))

            display.setText("Hallo SteamWar")

            eventually {
                val texts = player.received<ClientboundSetEntityDataPacket>().filter { it.id == display.entityId }
                    .flatMap { it.packedItems }.map { it.value.toString() }
                texts.any { it.contains("Hallo SteamWar") } shouldBe true
            }
        }

        test("removes hidden entities from the client") {
            val player = player()
            val server = REntityServer()
            onCleanup { server.close() }
            server.addPlayer(player)
            val entity = RArmorStand(server, player.location.add(2.0, 0.0, 0.0), RArmorStand.Size.SMALL)
            eventually { player.received<ClientboundAddEntityPacket>().any { it.id == entity.entityId } shouldBe true }

            entity.hide(true)

            eventually { player.received<ClientboundRemoveEntitiesPacket>().any { entity.entityId in it.entityIds } shouldBe true }
        }

        test("calls the callback of interactions the player clicks") {
            val player = player()
            val server = REntityServer()
            onCleanup { server.close() }
            server.addPlayer(player)
            val interaction = RInteraction(server, player.location.add(1.0, 0.0, 0.0))
            val actions = mutableListOf<REntityAction>()
            interaction.setCallback { clicker: Player, action: REntityAction ->
                clicker shouldBe player
                actions += action
            }
            eventually { player.received<ClientboundAddEntityPacket>().any { it.id == interaction.entityId } shouldBe true }

            player.sendFromClient(interactPacket(interaction.entityId, attack = false))
            awaitCondition(message = "the interaction was not reported") { actions.size == 1 }
            awaitTicks(2)
            player.sendFromClient(interactPacket(interaction.entityId, attack = true))
            awaitCondition(message = "the attack was not reported") { actions.size == 2 }

            actions shouldBe listOf(REntityAction.INTERACT, REntityAction.ATTACK)
        }
    }

    test("TinyProtocol filters the packets sent to players") {
        val player = player()
        val filter = BiFunction<Player, ClientboundSystemChatPacket, Any?> { _, packet ->
            if (packet.content.string.contains("geheim")) null else packet
        }
        TinyProtocol.instance.addFilter(ClientboundSystemChatPacket::class.java, filter)
        onCleanup { TinyProtocol.instance.removeFilter(ClientboundSystemChatPacket::class.java, filter) }

        player.sendMessage("geheim")
        player.sendMessage("öffentlich")

        eventually { player.messages() shouldContainMessage "öffentlich" }
        player.messages() shouldNotContainMessage "geheim"
    }
})
