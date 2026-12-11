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
import de.steamwar.gamecore.lifecycle.ServerLifecycle
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.scoreboard.Team
import kotlin.time.Duration.Companion.seconds

class MissileWarsSpec : PaperSpec({
    beforeAll {
        // MissileWars stops the server when the last player leaves, the specs need it after their players left
        PlayerQuitEvent.getHandlerList().registeredListeners
            .filter { it.listener is ServerLifecycle.ShutdownWhenEmpty }
            .forEach { PlayerQuitEvent.getHandlerList().unregister(it) }
    }

    // The arena reset after a round generates the backup world of the test world, which takes a few seconds
    suspend fun TestContext.awaitWaiting() {
        awaitCondition(timeout = 30.seconds, message = "MissileWars is back in the waiting state") {
            MissileWars.getFightState() == FightState.WAITING
        }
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

    test("the scoreboard team colors the player and keeps the name tags visible") {
        awaitWaiting()
        val player = player()
        eventually {
            val team = player.team() ?: throw AssertionError("${player.name} is in no team")
            team.scoreboardTeam.hasEntry(player.name) shouldBe true
            team.scoreboardTeam.getOption(Team.Option.NAME_TAG_VISIBILITY) shouldBe Team.OptionStatus.ALWAYS
            // The legacy display name ends with the color of the scoreboard team
            player.displayName.startsWith(team.prefix + player.name) shouldBe true
        }
        val team = player.team()!!
        player.quit()
        eventually {
            team.scoreboardTeam.hasEntry(player.name) shouldBe false
            (player in team) shouldBe false
        }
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
