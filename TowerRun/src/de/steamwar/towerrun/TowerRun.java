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

package de.steamwar.towerrun;

import de.steamwar.command.SWCommand;
import de.steamwar.gamecore.info.FightInfoReporter;
import de.steamwar.gamecore.info.GameInfo;
import de.steamwar.gamecore.lifecycle.ServerLifecycle;
import de.steamwar.gamecore.phase.PhaseMachine;
import de.steamwar.linkage.AbstractLinker;
import de.steamwar.linkage.SpigotLinker;
import de.steamwar.message.Message;
import de.steamwar.sql.SteamwarUser;
import de.steamwar.towerrun.config.Config;
import de.steamwar.towerrun.config.WorldConfig;
import de.steamwar.towerrun.countdowns.EndCountdown;
import de.steamwar.towerrun.countdowns.GameCountdown;
import de.steamwar.towerrun.countdowns.LobbyCountdown;
import de.steamwar.towerrun.game.TowerRunGame;
import de.steamwar.towerrun.game.TowerRunPlayer;
import de.steamwar.towerrun.generator.TowerGenerator;
import de.steamwar.towerrun.listener.GlobalListener;
import de.steamwar.towerrun.listener.IngameListener;
import de.steamwar.towerrun.listener.LobbyListener;
import de.steamwar.towerrun.listener.NotLobbyListener;
import de.steamwar.towerrun.state.GameStates;
import de.steamwar.towerrun.winconditions.WinCondition;
import lombok.Getter;
import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

public class TowerRun extends JavaPlugin {

    @Getter
    private static TowerRun instance;

    @Getter
    private static Message message;

    @Getter
    private static TowerGenerator towerGenerator = null;

    @Getter
    private static PhaseMachine<GameStates> phases;

    @Getter
    private static LobbyCountdown lobbyCountdown;

    @Getter
    private static GameCountdown gameCountdown;

    @Override
    public void onEnable() {
        instance = this;
        message = new Message("TowerRun", getClassLoader());
        phases = new PhaseMachine<>(this, GameStates.WAITING);

        if (WorldConfig.TOWER_GENERATOR_CONFIG != null) {
            towerGenerator = new TowerGenerator(WorldConfig.TOWER_GENERATOR_CONFIG);
        }

        ServerLifecycle.INSTANCE.applyArenaMap();

        bindPhases();
        ServerLifecycle.INSTANCE.shutdownWhenEmpty(this);
        if (!Config.test()) {
            new FightInfoReporter(this, TowerRun::gameInfo).start();
        }

        SpigotLinker spigotLinker = new SpigotLinker(this, message) {
            @Override
            protected void linkObject(Object any) {
                if (any instanceof SWCommand) {
                    ((SWCommand) any).setMessage(message);
                }
            }
        };

        try {
            spigotLinker.link();
        } catch (AbstractLinker.LinkException e) {
            e.printStackTrace();
            Bukkit.shutdown();
            return;
        }
    }

    /**
     * Binds the listeners and countdowns to the phases they run in. Listeners of the same phase and event priority are
     * called in the order they are bound here.
     */
    private void bindPhases() {
        Set<GameStates> running = EnumSet.of(GameStates.RUNNING);
        Set<GameStates> waiting = EnumSet.of(GameStates.WAITING);

        for (WinCondition winCondition : WorldConfig.WINCONDITIONS) {
            if (winCondition.isActive()) {
                phases.listener(running, winCondition);
            }
        }

        phases.bind(EnumSet.of(GameStates.END), new EndCountdown());
        gameCountdown = phases.bind(running, new GameCountdown());
        lobbyCountdown = phases.bind(waiting, new LobbyCountdown());

        phases.listener(EnumSet.allOf(GameStates.class), new GlobalListener());
        phases.bind(running, new IngameListener());
        phases.listener(waiting, new LobbyListener());
        phases.listener(EnumSet.complementOf(EnumSet.of(GameStates.WAITING)), new NotLobbyListener());
    }

    private static GameInfo gameInfo() {
        return new GameInfo(
                "towerrun",
                Bukkit.getWorlds().get(0).getName(),
                "§3Escaped",
                "§cAlive",
                phases.getCurrent().name().toLowerCase(),
                gameCountdown.getPlayTimeInSeconds(),
                0, 0, 0, 0,
                userIds(TowerRunGame.PLAYERS_ESCAPED),
                userIds(TowerRunGame.PLAYERS_ALIVE),
                Bukkit.getServer().getName()
        );
    }

    private static List<Integer> userIds(List<TowerRunPlayer> players) {
        return players.stream().map(player -> SteamwarUser.get(player.player().getUniqueId()).getId()).toList();
    }
}
