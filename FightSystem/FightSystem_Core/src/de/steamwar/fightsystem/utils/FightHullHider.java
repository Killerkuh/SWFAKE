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

package de.steamwar.fightsystem.utils;

import de.steamwar.entity.REntity;
import de.steamwar.fightsystem.Config;
import de.steamwar.fightsystem.FightSystem;
import de.steamwar.fightsystem.events.TeamDeathEvent;
import de.steamwar.fightsystem.fight.Fight;
import de.steamwar.fightsystem.fight.FightPlayer;
import de.steamwar.fightsystem.fight.FightTeam;
import de.steamwar.fightsystem.listener.Recording;
import de.steamwar.fightsystem.states.FightState;
import de.steamwar.fightsystem.states.StateDependentListener;
import de.steamwar.fightsystem.states.StateDependentTask;
import de.steamwar.hullhider.Hull;
import de.steamwar.hullhider.HullHider;
import de.steamwar.hullhider.Viewers;
import de.steamwar.techhider.ObfuscationConfig;
import lombok.Getter;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.Objects;
import java.util.function.BiConsumer;

/**
 * Fight specific part of the hull hider: one hull per team schematic region, and who may view which hull.
 */
public class FightHullHider {

    private final HullHider<FightTeam> hullHider = new HullHider<>(true);
    // Shared with the TechHiderWrapper
    @Getter
    private final ObfuscationConfig obfuscation = ObfuscationConfig.of(Config.GameModeConfig.Techhider);

    public FightHullHider() {
        if (!TechHiderWrapper.ENABLED) return;

        Fight.teams().forEach(team -> {
            Region region = team.getSchemRegion();
            hullHider.addHull(team, new Hull(FightSystem.getPlugin(), Config.world, region.toHullRegion(), region.getMinY() != Config.PlayerRegion.getMinY(), obfuscation, new Viewers.HiddenByDefault()));
        });

        new StateDependentListener(TechHiderWrapper.ENABLED, FightState.All, new MembershipListener());
        new StateDependentListener(TechHiderWrapper.ENABLED, FightState.Schem, hullHider);
        new StateDependentTask(TechHiderWrapper.ENABLED, FightState.Schem, this::onTick, 0, 1);
    }

    public void initialize(FightTeam team) {
        if (!TechHiderWrapper.ENABLED) return;
        hullHider.initialize(team);
    }

    public void fill(FightTeam team, boolean visible) {
        if (!TechHiderWrapper.ENABLED) return;
        hullHider.fill(team, visible);
    }

    public void fillAll(boolean visible) {
        hullHider.fillAll(visible);
    }

    public void forEachHull(BiConsumer<FightTeam, Hull> consumer) {
        hullHider.forEach(consumer);
    }

    // Registered in every state: players must be hidden from the hulls by default, no matter when they join.
    private class MembershipListener implements Listener {
        @EventHandler(priority = EventPriority.HIGH)
        public void onJoin(PlayerJoinEvent e) {
            updatePlayer(e.getPlayer());
        }

        @EventHandler
        public void onLeave(PlayerQuitEvent e) {
            hullHider.forgetViewer(e.getPlayer());
        }

        // A dead player loses the right to see the enemy hull again
        @EventHandler
        public void onTeamDeath(TeamDeathEvent e) {
            e.getFightPlayer().ifPlayer(player -> {
                updatePlayer(player);
                FightSystem.getTechHider().reloadChunks(player, Fight.getOpposite(e.getFightPlayer().getTeam()).getExtendRegion(), Region.EMPTY);
            });
        }
    }

    public void updatePlayer(Player player) {
        if (!TechHiderWrapper.ENABLED) return;

        FightTeam team = Fight.getPlayerTeam(player);
        FightPlayer fp = Fight.getFightPlayer(player);
        hullHider.forEach((hullTeam, hull) -> {
            if (Config.isReferee(player) || hullTeam == team || (fp != null && fp.canSeeOpponent())) {
                hullHider.addViewer(player, hullTeam);
            } else {
                hullHider.removeViewer(player, hullTeam);
            }
        });
    }

    public void blockUpdate(Block block, BlockData changedData) {
        hullHider.blockUpdate(block, changedData);
    }

    public boolean isBlockHidden(Player player, int x, int y, int z) {
        return hullHider.isBlockHidden(player, x, y, z);
    }

    public boolean isEntityHidden(Player player, int entityId) {
        return hullHider.isEntityHidden(player, entityId);
    }

    private void onTick() {
        Recording.iterateOverEntities(Objects::nonNull, hullHider::checkEntity);
        hullHider.sendUncoveredBlocks();
    }

    public void updateREntity(REntity e) {
        hullHider.updateREntity(e);
    }

    public void despawnREntity(REntity e) {
        hullHider.despawnREntity(e);
    }
}
