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

package de.steamwar.towerrun.game;

import de.steamwar.gamecore.region.Region;
import de.steamwar.gamecore.world.ArenaReset;
import de.steamwar.sql.SteamwarUser;
import de.steamwar.towerrun.TowerRun;
import de.steamwar.towerrun.config.Config;
import de.steamwar.towerrun.config.WorldConfig;
import de.steamwar.towerrun.state.GameStates;
import kotlin.Unit;
import lombok.experimental.UtilityClass;
import org.bukkit.*;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

@UtilityClass
public class TowerRunGame {
    public static final List<TowerRunPlayer> PLAYERS_ALIVE = new ArrayList<>();
    public static final List<TowerRunPlayer> PLAYERS_ESCAPED = new ArrayList<>();
    private static final World world = Bukkit.getWorlds().get(0);
    // The old reset rounded the maximum chunk up, the region resets up to the chunk of its maximum
    private static final Region MAP = new Region(WorldConfig.MAP_MIN_X, world.getMinHeight(), WorldConfig.MAP_MIN_Z, WorldConfig.MAP_MAX_X + 15, world.getMaxHeight(), WorldConfig.MAP_MAX_Z + 15);

    public static boolean isEscaped(TowerRunPlayer player) {
        return PLAYERS_ESCAPED.contains(player);
    }

    public static boolean isAlive(TowerRunPlayer player) {
        return PLAYERS_ALIVE.contains(player);
    }

    public static void prepareTowerOrStart() {
        if (TowerRun.getPhases().getCurrent() == GameStates.WAITING) {
            TowerRun.getPhases().switchTo(GameStates.GENERATING_TOWER);
            if (TowerRun.getTowerGenerator() == null) {
                start();
                return;
            }

            TowerRun.getTowerGenerator().generate();
        } else {
            throw new IllegalStateException("Game is already running!");
        }
    }

    public static void start() {
        if (TowerRun.getPhases().getCurrent() == GameStates.GENERATING_TOWER) {
            PLAYERS_ALIVE.forEach(p -> {
                p.reset();
                p.player().setGameMode(GameMode.SURVIVAL);
            });
            TowerRun.getPhases().switchTo(GameStates.RUNNING);
            generateLava();
            TowerRun.getMessage().broadcast("GAME_START");

            for (Location door : WorldConfig.DOORS) {
                door.getBlock().setType(Material.AIR);
                door.clone().add(0, 1, 0).getBlock().setType(Material.AIR);
            }
        } else {
            throw new IllegalStateException("Game is already running!");
        }
    }

    private static void generateLava() {
        for (int x = WorldConfig.MIN_TOWER.getBlockX(); x < WorldConfig.MAX_TOWER.getBlockX(); x += WorldConfig.LAVE_SPACE) {
            for (int z = WorldConfig.MIN_TOWER.getBlockZ(); z < WorldConfig.MAX_TOWER.getBlockZ(); z += WorldConfig.LAVE_SPACE) {
                Vector pos = new Vector(x, 0, z);
                if (Arrays.stream(WorldConfig.REGIONS).anyMatch(region -> region.contains(pos))) {
                    int offset = WorldConfig.LAVA_Y;
                    if (TowerRun.getTowerGenerator() != null) {
                        offset += TowerRun.getTowerGenerator().getHeight();
                    }
                    WorldConfig.MIN_TOWER.getWorld().getBlockAt(x, offset, z).setType(Material.LAVA, true);
                    WorldConfig.MIN_TOWER.getWorld().getBlockAt(x, offset - 1, z).setType(Material.BEDROCK, true);
                }
            }
        }
    }

    public static void remove(TowerRunPlayer towerRunPlayer) {
        PLAYERS_ALIVE.remove(towerRunPlayer);
        PLAYERS_ESCAPED.remove(towerRunPlayer);
    }

    public static void tie() {
        // A round ends once, even if a win condition triggers again while it ends
        if (TowerRun.getPhases().getCurrent() != GameStates.RUNNING) return;
        Bukkit.getOnlinePlayers().forEach(player -> player.setGameMode(GameMode.SPECTATOR));
        PLAYERS_ALIVE.clear();
        Bukkit.getOnlinePlayers().forEach(player -> player.sendTitle(TowerRun.getMessage().parse("GAME_TIE", player), "", 10, 70, 20));
        TowerRun.getPhases().switchTo(GameStates.END);

        if (Config.event()) {
            Config.EVENT_FIGHT.setErgebnis(3);
        }
    }

    public static void win(TowerRunPlayer tPlayer) {
        // A round ends once, even if a win condition triggers again while it ends
        if (TowerRun.getPhases().getCurrent() != GameStates.RUNNING) return;
        Bukkit.getOnlinePlayers().forEach(player -> player.setGameMode(GameMode.SPECTATOR));
        PLAYERS_ALIVE.clear();
        tPlayer.player().setGameMode(GameMode.SPECTATOR);
        TowerRun.getMessage().broadcast("GAME_WIN", tPlayer.player().getName());
        Bukkit.getOnlinePlayers().forEach(player -> {
            player.sendTitle(TowerRun.getMessage().parse("GAME_WIN", player, tPlayer.player().getName()), "", 10, 70, 20);
            player.playSound(player.getLocation(), Sound.ENTITY_ENDER_DRAGON_DEATH, 1, 1);
        });
        TowerRun.getPhases().switchTo(GameStates.END);

        if (Config.event()) {
            Config.EVENT_FIGHT.setErgebnis(SteamwarUser.get(tPlayer.player().getUniqueId()).getTeam() == Config.EVENT_TEAM_BLUE_ID ? 1 : 2);
        }
    }

    public static void reset() {
        PLAYERS_ALIVE.clear();
        PLAYERS_ESCAPED.clear();
        ArenaReset.INSTANCE.reset(world, MAP, entity -> true, () -> Unit.INSTANCE);
        TowerRun.getPhases().switchTo(GameStates.WAITING);
        Bukkit.getOnlinePlayers().forEach(player -> {
            if (TowerRun.getTowerGenerator() != null) {
                player.setGameMode(GameMode.SPECTATOR);
            } else {
                player.setGameMode(GameMode.SURVIVAL);
            }
            player.teleport(WorldConfig.SPAWN);
            PLAYERS_ALIVE.add(TowerRunPlayer.get(player));
        });
    }
}
