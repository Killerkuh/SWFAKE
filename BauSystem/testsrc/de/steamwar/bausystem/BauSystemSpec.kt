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

package de.steamwar.bausystem

import de.chaoscaot.assayer.*
import de.steamwar.bausystem.region.Region
import de.steamwar.bausystem.region.flags.Flag
import de.steamwar.bausystem.region.flags.FreezeMode
import de.steamwar.bausystem.region.flags.TNTMode
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientboundBundlePacket
import net.minecraft.network.protocol.game.ClientboundGameEventPacket
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket
import net.minecraft.world.level.GameType
import org.bukkit.ChatColor
import org.bukkit.GameMode
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.entity.TNTPrimed
import org.bukkit.event.entity.EntityExplodeEvent
import org.bukkit.potion.PotionEffectType

/** The owner of the test Bauwelt, the world is named after the id of this user in the test database */
private const val OWNER = "Tester1"

private suspend inline fun <reified T : Packet<*>> Player.received(): List<T> = receivedPackets().flatMap { packet ->
    if (packet is ClientboundBundlePacket) packet.subPackets().toList() else listOf(packet)
}.filterIsInstance<T>()

/** A message of BauSystem as the player sees it, the server language is German */
private fun message(player: Player, key: String, vararg params: Any): String =
    ChatColor.stripColor(BauSystem.MESSAGE.parse(key, player, *params))!!

private fun globalRegion(location: Location) = Region.getRegion(location).regionData

class BauSystemSpec : PaperSpec({
    test("BauSystem enables") {
        plugin("BauSystem").isEnabled shouldBe true
    }

    test("the owner joins") {
        val player = player(OWNER)
        player.isOnline shouldBe true
    }

    describe("utility commands") {
        test("/time sets the time of the world") {
            val player = player(OWNER)
            player.command("time 6000")
            world.time shouldBe 6000L
            player.command("time 18000")
            world.time shouldBe 18000L
        }

        test("/speed sets the fly and walk speed") {
            val player = player(OWNER)
            player.command("speed 5")
            player.flySpeed shouldBe 0.5f
            player.walkSpeed shouldBe 0.6f
            player.command("speed default")
            player.flySpeed shouldBe 0.1f
        }

        test("/nv toggles night vision") {
            val player = player(OWNER)
            player.command("nv")
            player.hasPotionEffect(PotionEffectType.NIGHT_VISION) shouldBe true
            player.command("nv")
            player.hasPotionEffect(PotionEffectType.NIGHT_VISION) shouldBe false
        }

        test("/gm switches between creative and spectator") {
            val player = player(OWNER) { gameMode = GameMode.CREATIVE }
            player.command("gm")
            player.gameMode shouldBe GameMode.SPECTATOR
            player.command("gm")
            player.gameMode shouldBe GameMode.CREATIVE
            player.command("gm survival")
            player.gameMode shouldBe GameMode.SURVIVAL
        }

        test("/skull gives the head of a player") {
            val player = player(OWNER)
            player.command("skull SteamWar")
            player.inventory.shouldContainItem(Material.PLAYER_HEAD)
        }

        test("/noclip shows the client spectator while the player stays in creative") {
            val player = player(OWNER)
            player.clearReceived()
            player.command("noclip")

            player.gameMode shouldBe GameMode.CREATIVE
            eventually {
                player.received<ClientboundGameEventPacket>().any { it.event == ClientboundGameEventPacket.CHANGE_GAME_MODE && it.param == 1f } shouldBe true
                player.received<ClientboundPlayerInfoUpdatePacket>().flatMap { it.entries() }
                    .any { it.profileId() == player.uniqueId && it.gameMode() == GameType.SPECTATOR } shouldBe true
            }

            // Leaving noclip shows creative again
            player.clearReceived()
            player.command("gm")
            eventually {
                player.received<ClientboundPlayerInfoUpdatePacket>().flatMap { it.entries() }
                    .any { it.profileId() == player.uniqueId && it.gameMode() == GameType.CREATIVE } shouldBe true
            }
        }
    }

    describe("warps") {
        test("/warp add saves the location to teleport back to") {
            val player = player(OWNER)
            val warpLocation = player.location.clone()
            player.command("warp add Startpunkt")

            player.teleport(warpLocation.clone().add(30.0, 5.0, 30.0))
            player.command("warp Startpunkt")

            eventually { player.location.distance(warpLocation) shouldBeLessThan 0.01 }
        }

        test("/warp add rejects reserved names") {
            val player = player(OWNER)
            player.command("warp add list")
            eventually { player.messages() shouldContainMessage message(player, "WARP_NAME_RESERVED", "list") }
        }
    }

    describe("region flags") {
        test("/tnt off keeps TNT from destroying blocks") {
            val player = player(OWNER)
            onCleanup { globalRegion(player.location).set(Flag.TNT, TNTMode.ALLOW) }
            // Next to the player, the TNT has to be in a ticking chunk
            val target = player.location.block.location.add(10.0, 0.0, 10.0)

            player.command("tnt off")
            globalRegion(target).get(Flag.TNT).getWithDefault() shouldBe TNTMode.DENY
            setBlock(target, Material.STONE)
            // The chunks around a player who just joined take a few ticks until their entities tick
            val denied = spawn<TNTPrimed>(target.clone().add(1.5, 0.0, 0.5)) { it.fuseTicks = 0 }
            awaitCondition(message = "the TNT did not explode") { !denied.isValid }
            blockAt(target.blockX, target.blockY, target.blockZ) shouldBeType Material.STONE

            player.command("tnt on")
            globalRegion(target).get(Flag.TNT).getWithDefault() shouldBe TNTMode.ALLOW
            val explosions = recordEvents<EntityExplodeEvent>()
            val allowed = spawn<TNTPrimed>(target.clone().add(1.5, 0.0, 0.5)) { it.fuseTicks = 0 }
            awaitCondition(message = "the TNT did not explode") { !allowed.isValid }
            explosions.shouldHaveFired(1)
            blockAt(target.blockX, target.blockY, target.blockZ) shouldBeType Material.AIR
        }

        test("/freeze turns primed TNT back into TNT blocks") {
            val player = player(OWNER)
            onCleanup { globalRegion(player.location).set(Flag.FREEZE, FreezeMode.INACTIVE) }
            val target = player.location.block.location.add(-10.0, 0.0, -10.0)

            player.command("freeze")
            globalRegion(target).get(Flag.FREEZE).getWithDefault() shouldBe FreezeMode.ACTIVE
            world.spawn(target, TNTPrimed::class.java)
            awaitTicks(3)

            blockAt(target.blockX, target.blockY, target.blockZ) shouldBeType Material.TNT
            world.getEntitiesByClass(TNTPrimed::class.java).shouldBeEmpty()
        }

        test("players who are no members of the Bauwelt may not change them") {
            val guest = player("Gast")
            guest.command("tnt off")

            eventually { guest.messages() shouldContainMessage message(guest, "NO_PERMISSION") }
            globalRegion(guest.location).get(Flag.TNT).getWithDefault() shouldBe TNTMode.ALLOW
        }
    }
})
