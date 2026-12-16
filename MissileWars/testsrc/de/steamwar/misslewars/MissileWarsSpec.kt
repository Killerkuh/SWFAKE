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
package de.steamwar.misslewars

import de.chaoscaot.assayer.*
import de.steamwar.misslewars.listener.ConnectionListener
import de.steamwar.misslewars.listener.WaitingListener
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerQuitEvent
import kotlin.time.Duration.Companion.seconds

class MissileWarsSpec : PaperSpec({
    beforeAll {
        // MissileWars stops the server when the last player leaves, the specs need it after their players left.
        // The state changes register the WaitingListener again, so its quit handler is removed every tick.
        val missileWars = plugin("MissileWars")
        missileWars.server.scheduler.runTaskTimer(missileWars, Runnable {
            PlayerQuitEvent.getHandlerList().registeredListeners
                .filter { it.listener is ConnectionListener || it.listener is WaitingListener }
                .forEach { PlayerQuitEvent.getHandlerList().unregister(it) }
        }, 0, 1)
        // The team handling of the removed ConnectionListener.onLeave without the shutdown
        missileWars.server.pluginManager.registerEvents(object : Listener {
            @EventHandler
            fun onQuit(event: PlayerQuitEvent) {
                MWTeam.removeInvitations(event.player)
                MissileWars.leave(event.player)
            }
        }, missileWars)
    }

    // The arena reset after a round generates the backup world of the test world, which takes a few seconds
    suspend fun TestContext.awaitWaiting() {
        awaitCondition(timeout = 30.seconds, message = "MissileWars is back in the waiting state") {
            MissileWars.getFightState() == FightState.WAITING
        }
        // Let the quit handler removal run after the state change registered the WaitingListener again
        awaitTicks(2)
    }

    fun Player.team() = MissileWars.getTeam(this)

    test("MissileWars enables") {
        plugin("MissileWars").isEnabled shouldBe true
    }

    test("the first player waits in a team") {
        awaitWaiting()
        val player = player()
        eventually {
            val team = player.team() ?: throw AssertionError("${player.name} is in no team")
            player.gameMode shouldBe GameMode.SURVIVAL
            player.inventory.getItem(0)?.type shouldBe Material.BOW
            player.location.distance(team.spawn) shouldBe 0.0
        }
        MissileWars.getFightState() shouldBe FightState.WAITING
    }

    test("a second player joins the other team and starts the round") {
        awaitWaiting()
        val first = player()
        val second = player()
        eventually {
            val firstTeam = first.team() ?: throw AssertionError("${first.name} is in no team")
            val secondTeam = second.team() ?: throw AssertionError("${second.name} is in no team")
            (firstTeam != secondTeam) shouldBe true
            MissileWars.getFightState() shouldBe FightState.FIGHTING
        }
    }

    test("the teams get items during the round") {
        awaitWaiting()
        val first = player()
        val second = player()
        awaitCondition(message = "the round starts") { MissileWars.getFightState() == FightState.FIGHTING }
        eventually {
            first.inventory.shouldContainItem(Material.ARROW)
            second.inventory.shouldContainItem(Material.ARROW)
        }
    }

    test("a team without players loses and the arena restarts") {
        awaitWaiting()
        val winner = player()
        val loser = player()
        awaitCondition(message = "the round starts") { MissileWars.getFightState() == FightState.FIGHTING }
        val winnerTeam = winner.team()!!

        loser.quit()
        eventually {
            MissileWars.getFightState() shouldBe FightState.END
            winner.gameMode shouldBe GameMode.SPECTATOR
            winner.messages() shouldContainMessage "hat aufgrund fehlenden Gegners gewonnen"
        }

        awaitWaiting()
        eventually {
            winner.team() shouldBe winnerTeam
            winner.gameMode shouldBe GameMode.SURVIVAL
        }
    }
})
