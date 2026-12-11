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

package de.steamwar.misslewars;

import de.steamwar.gamecore.info.FightInfoReporter;
import de.steamwar.gamecore.info.FightInfoReporterKt;
import de.steamwar.gamecore.info.GameInfo;
import de.steamwar.gamecore.lifecycle.ServerLifecycle;
import de.steamwar.gamecore.phase.PhaseMachine;
import de.steamwar.gamecore.team.TeamPair;
import de.steamwar.linkage.AbstractLinker;
import de.steamwar.linkage.SpigotLinker;
import de.steamwar.misslewars.items.CustomItem;
import de.steamwar.misslewars.items.Missile;
import de.steamwar.misslewars.slowmo.SlowMoRunner;
import de.steamwar.network.NetworkSender;
import de.steamwar.network.packets.common.FightEndsPacket;
import de.steamwar.sql.SteamwarUser;
import org.bukkit.*;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

public class MissileWars extends JavaPlugin {
    private static MissileWars plugin;
    private static TeamPair<MWTeam> teams; //red has South side -> spawns missles towards north
    private static PhaseMachine<FightState> phases;

    /**
     * create teams, ect
     */
    @Override
    public void onLoad() {
        plugin = this;
    }

    @Override
    public void onEnable() {
        phases = new PhaseMachine<>(this, FightState.WAITING);
        teams = new TeamPair<>(
                new MWTeam(Config.TeamBlueColor, Config.BlueSpawn, Config.TeamBlueName, Config.BluePortalZ),
                new MWTeam(Config.TeamRedColor, Config.RedSpawn, Config.TeamRedName, Config.RedPortalZ)
        );

        ServerLifecycle.INSTANCE.applyArenaMap();

        SpigotLinker spigotLinker = new SpigotLinker(this, null) {
            @Override
            protected void linkObject(Object any) {
                // No Init needed for MissileWars!
            }
        };
        try {
            spigotLinker.link();
        } catch (AbstractLinker.LinkException e) {
            e.printStackTrace();
            Bukkit.shutdown();
            return;
        }

        Missile.init();
        CustomItem.init();

        ServerLifecycle.INSTANCE.shutdownWhenEmpty(this);
        blueLeader = Config.BlueLeader != null ? SteamwarUser.get(Config.BlueLeader).getId() : 0;
        redLeader = Config.RedLeader != null ? SteamwarUser.get(Config.RedLeader).getId() : 0;
        new FightInfoReporter(this, MissileWars::gameInfo).start();

        Bukkit.getWorlds().forEach(world -> {
            world.setGameRule(GameRule.KEEP_INVENTORY, true);
            world.setGameRule(GameRule.MOB_GRIEFING, true);
            world.setGameRule(GameRule.DO_TILE_DROPS, false);
        });

        // TODO: Enable Item Dropping, and the own team can pick them up! Add config value for that?
    }

    public static void waiting() {
        if (getFightState() == FightState.END) {
            phases.switchTo(FightState.WAITING);

            SlowMoRunner.resetSlowMoTime();

            Set<UUID> uuidList = Bukkit.getOnlinePlayers().stream().map(Entity::getUniqueId).collect(Collectors.toSet());
            if (!uuidList.contains(Config.RedLeader) || !uuidList.contains(Config.BlueLeader)) {
                Config.RedLeader = null;
                Config.BlueLeader = null;
            }

            getRedTeam().reset();
            getBlueTeam().reset();
        }
    }

    /**
     * call to change fightstate from WAITING to INGAME
     */
    static void startRound() {
        if (getFightState() != FightState.WAITING) // anti dual-call
            return;
        FightScoreboard.startTime();
        phases.switchTo(FightState.FIGHTING);
    }

    /**
     * Fight beenden
     *
     * @param reason Grund fürs ende
     * @param winner Gewinner (oder null)
     */
    public static void end(WinReasons reason, MWTeam winner) {
        if (getFightState() == FightState.END) //verhindern dass es mehrfach gecallt wird
            return;
        phases.switchTo(FightState.END);

        for (Player player : Bukkit.getOnlinePlayers()) {
            player.playSound(player.getLocation(), Sound.ENTITY_ENDER_DRAGON_DEATH, 100f, 1f);
            player.setGameMode(GameMode.SPECTATOR);
        }

        byte ergebnis = winner == getBlueTeam() ? (byte) 1 : (byte) 2;
        if (Config.isEvent()) {
            Config.EventKampf.setErgebnis(ergebnis);
        }
        if (Config.isEvent() || Config.isChallenge()) {
            FightEndsPacket packet = FightEndsPacket.builder().gameMode("MissileWars").duration((int) ((System.currentTimeMillis() - FightScoreboard.getStartTime()) / 1000)).win(ergebnis).bluePlayers(getBlueTeam().getPlayers().stream().map(Player::getUniqueId).map(SteamwarUser::get).map(SteamwarUser::getId).collect(Collectors.toList())).redPlayers(getRedTeam().getPlayers().stream().map(Player::getUniqueId).map(SteamwarUser::get).map(SteamwarUser::getId).collect(Collectors.toList())).blueSchem(-1).redSchem(-1).build();
            NetworkSender.send(packet);
        }

        switch (reason) {
            case PORTAL_DESTROYED:
                Bukkit.getServer().broadcastMessage(winner.getColoredName() + ChatColor.RESET + " §7hat das gegnerische Portal zerstört");
                break;
            case NO_ENEMY:
            default:
                Bukkit.getServer().broadcastMessage("§7Team " + winner.getColoredName() + ChatColor.RESET + " §7hat aufgrund fehlenden Gegners gewonnen");
                break;
        }
    }

    // The lobby gets the leaders the server was started with
    private static int blueLeader;
    private static int redLeader;

    private static GameInfo gameInfo() {
        if (Config.test()) {
            return null;
        }

        int countdown = FightScoreboard.getStartTime() == 0 ? 0 : (int) ((System.currentTimeMillis() - FightScoreboard.getStartTime()) / 1000);
        return new GameInfo(
                "missilewars",
                Bukkit.getWorlds().get(0).getName(),
                getBlueTeam().getColoredName(),
                getRedTeam().getColoredName(),
                getFightState().name().toLowerCase(),
                countdown,
                blueLeader,
                redLeader,
                0,
                0,
                userIds(getBlueTeam()),
                userIds(getRedTeam()),
                Bukkit.getServer().getName()
        );
    }

    private static List<Integer> userIds(MWTeam team) {
        return team.getPlayers().stream().map(FightInfoReporterKt::getUserId).filter(Objects::nonNull).collect(Collectors.toList());
    }

    public static MissileWars getPlugin() {
        return plugin;
    }

    public static PhaseMachine<FightState> getPhases() {
        return phases;
    }

    public static FightState getFightState() {
        return phases.getCurrent();
    }

    public static TeamPair<MWTeam> getTeams() {
        return teams;
    }

    public static MWTeam getRedTeam() {
        return teams.getRed();
    }

    public static MWTeam getBlueTeam() {
        return teams.getBlue();
    }

    public static MWTeam getTeam(Player p) {
        return teams.of(p);
    }

    public static MWTeam getInvitation(Player p) {
        for (MWTeam team : teams) {
            if (team.hasInvite(p)) return team;
        }
        return null;
    }

    public static void leave(Player p) {
        for (MWTeam team : teams) {
            team.leave(p);
        }
    }

}
