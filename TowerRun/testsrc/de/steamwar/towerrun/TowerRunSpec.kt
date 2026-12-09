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
package de.steamwar.towerrun

import de.chaoscaot.assayer.*
import de.steamwar.towerrun.game.TowerRunGame
import de.steamwar.towerrun.game.TowerRunPlayer
import de.steamwar.towerrun.listener.GlobalListener
import de.steamwar.towerrun.state.GameState
import de.steamwar.towerrun.state.GameStates
import org.bukkit.ChatColor
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerQuitEvent
import kotlin.time.Duration.Companion.seconds

class TowerRunSpec : PaperSpec({
    beforeAll {
        // TowerRun stops the server when the last player leaves, the specs need it after their players left
        val towerRun = plugin("TowerRun")
        PlayerQuitEvent.getHandlerList().registeredListeners
            .filter { it.listener is GlobalListener }
            .forEach { PlayerQuitEvent.getHandlerList().unregister(it) }
        // The player handling of the removed GlobalListener.onPlayerQuit without the shutdown
        towerRun.server.pluginManager.registerEvents(object : Listener {
            @EventHandler
            fun onQuit(event: PlayerQuitEvent) {
                TowerRunGame.remove(TowerRunPlayer.get(event.player))
                TowerRunPlayer.remove(event.player)
            }
        }, towerRun)
    }

    fun message(player: Player, key: String, vararg params: Any) =
        ChatColor.stripColor(TowerRun.getMessage().parse(key, player, *params))!!

    fun Player.alive() = TowerRunGame.isAlive(TowerRunPlayer.get(this))

    // Without a backup world the end countdown stops the server after 30 seconds, the specs reset the game themselves.
    // The reset runs without players online, so the lobby countdown starts over.
    suspend fun TestContext.startRound(): Pair<Player, Player> {
        if (GameState.getCurrentState() != GameStates.WAITING) TowerRunGame.reset()
        val first = player()
        val second = player()
        awaitCondition(timeout = 10.seconds, message = "the lobby countdown starts the game, state ${GameState.getCurrentState()} alive ${TowerRunGame.PLAYERS_ALIVE.map { it.player().name }}") {
            GameState.getCurrentState() == GameStates.RUNNING
        }
        return first to second
    }

    test("TowerRun enables") {
        plugin("TowerRun").isEnabled shouldBe true
    }

    test("a joining player waits at the tower spawn") {
        val player = player()
        eventually {
            player.alive() shouldBe true
            player.gameMode shouldBe GameMode.SURVIVAL
            player.location.y shouldBe -40.0
        }
        GameState.getCurrentState() shouldBe GameStates.WAITING
    }

    test("the lobby countdown starts the game with enough players") {
        val (first, second) = startRound()
        eventually {
            first.messages() shouldContainMessage message(first, "GAME_START")
            second.messages() shouldContainMessage message(second, "GAME_START")
        }
        first.alive() shouldBe true
        second.alive() shouldBe true
        // The lava every laveSpace blocks at lavaY in the tower region, on bedrock
        blockAt(-10, -50, -10).type shouldBe Material.LAVA
        blockAt(-10, -51, -10).type shouldBe Material.BEDROCK
        blockAt(-7, -50, -10).type shouldBe Material.LAVA
    }

    test("the last remaining player wins") {
        val (winner, loser) = startRound()

        loser.quit()
        eventually {
            GameState.getCurrentState() shouldBe GameStates.END
            winner.gameMode shouldBe GameMode.SPECTATOR
            winner.messages() shouldContainMessage message(winner, "GAME_WIN", winner.name)
        }
    }

    test("the destroyable blocks can be broken while running") {
        val (player, _) = startRound()
        val planks = player.location.block.getRelative(0, 1, 0)
        planks.type = Material.OAK_PLANKS
        val stone = player.location.block.getRelative(1, 1, 0)
        stone.type = Material.STONE

        player.breakBlock(planks) shouldBe true
        player.breakBlock(stone) shouldBe false
        planks.type shouldBe Material.AIR
        stone.type shouldBe Material.STONE
    }
})
