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

import de.steamwar.core.CraftbukkitWrapper;
import de.steamwar.fightsystem.ArenaMode;
import de.steamwar.fightsystem.Config;
import de.steamwar.fightsystem.events.BoardingEvent;
import de.steamwar.fightsystem.events.TeamLeaveEvent;
import de.steamwar.fightsystem.events.TeamSpawnEvent;
import de.steamwar.fightsystem.fight.Fight;
import de.steamwar.fightsystem.fight.FightPlayer;
import de.steamwar.fightsystem.fight.FightTeam;
import de.steamwar.fightsystem.states.FightState;
import de.steamwar.fightsystem.states.StateDependent;
import de.steamwar.fightsystem.states.StateDependentListener;
import de.steamwar.techhider.AccessPrivilegeProvider;
import de.steamwar.techhider.AccessPrivilegeProvider.ForPlayer;
import de.steamwar.techhider.ObfuscationConfig;
import de.steamwar.techhider.TechHider;
import lombok.Getter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.Arrays;
import java.util.concurrent.ConcurrentHashMap;

public class TechHiderWrapper extends StateDependent implements Listener {

    public static final boolean ENABLED = !Config.OnlyPublicSchematics && Config.mode != ArenaMode.CHECK && Config.GameModeConfig.Techhider.Active;

    private static final Region[] NO_REGIONS = new Region[0];

    @Getter
    private final ConcurrentHashMap<Player, Region[]> hiddenRegion = new ConcurrentHashMap<>();
    private final FightHullHider hullHider;

    public TechHiderWrapper(FightHullHider hullHider) {
        super(ENABLED, FightState.All);

        this.hullHider = hullHider;

        new StateDependentListener(ENABLED, FightState.All, this);
        register();
    }

    @Override
    public void enable() {
        new TechHider(newProvider(hullHider.getObfuscation()));
    }

    private AccessPrivilegeProvider newProvider(ObfuscationConfig obfuscation) {
        return new AccessPrivilegeProvider() {
            @Override
            public ForPlayer forPlayer(Player p) {
                return new FightPlayerAccess(p, getHiddenRegions(p), obfuscation);
            }

            @Override
            public boolean isPlayerPrivilegedToPerformAction(Player p) {
                return p.getGameMode() != GameMode.SPECTATOR;
            }
        };
    }

    /**
     * Snapshot of what one player may access, taken once per outgoing packet on the netty thread.
     */
    private class FightPlayerAccess implements ForPlayer {
        private final Player player;
        private final Region[] hiddenRegions;
        private final ObfuscationConfig obfuscation;

        private FightPlayerAccess(Player player, Region[] hiddenRegions, ObfuscationConfig obfuscation) {
            this.player = player;
            this.hiddenRegions = hiddenRegions;
            this.obfuscation = obfuscation;
        }

        private boolean isHidden(int blockX, int blockY, int blockZ) {
            for (Region region : hiddenRegions) {
                if (region.inRegion(blockX, blockY, blockZ)) return true;
            }
            return false;
        }

        @Override
        public Player getPlayer() {
            return player;
        }

        @Override
        public boolean canAccessAllDataWithinChunk(int chunkX, int chunkZ) {
            // Hulls the player may not see lie within the hidden regions, everything outside of them is not critical
            return Arrays.stream(hiddenRegions).allMatch(region -> region.chunkOutside(chunkX, chunkZ));
        }

        @Override
        public boolean canAccessPosition(int blockX, int blockY, int blockZ) {
            return !hullHider.isBlockHidden(player, blockX, blockY, blockZ);
        }

        @Override
        public boolean canAccessBlock(int blockX, int blockY, int blockZ, Block block) {
            return !isHidden(blockX, blockY, blockZ) || !obfuscation.hidesBlock(block);
        }

        @Override
        public boolean canAccessBlockState(int blockX, int blockY, int blockZ, BlockState blockState) {
            return !isHidden(blockX, blockY, blockZ) || !obfuscation.hidesBlockState(blockState);
        }

        @Override
        public boolean canAccessEntity(int entityId) {
            return !hullHider.isEntityHidden(player, entityId);
        }

        @Override
        public boolean canAccessBlockEntity(int blockX, int blockY, int blockZ, BlockEntityType<?> type) {
            return !isHidden(blockX, blockY, blockZ) || !obfuscation.hidesBlockEntity(type);
        }

        @Override
        public BlockState getObfuscation(int blockX, int blockY, int blockZ) {
            return obfuscation.getObfuscationState();
        }
    }

    @Override
    public void disable() {
        hiddenRegion.clear();
    }

    @EventHandler
    public void teamJoin(TeamSpawnEvent e) {
        e.getFightPlayer().ifPlayer(player -> hiddenRegion.put(player, getHiddenRegions(player)));
    }

    @EventHandler
    public void boarding(BoardingEvent e) {
        e.getFightPlayer().ifPlayer(player -> hiddenRegion.put(player, getHiddenRegions(player)));
    }

    @EventHandler
    public void teamLeave(TeamLeaveEvent e) {
        e.getFightPlayer().ifPlayer(player -> {
            if (player.isOnline()) {
                hiddenRegion.put(player, getHiddenRegions(player));
            }
        });
    }

    @EventHandler
    public void playerQuit(PlayerQuitEvent e) {
        Player player = e.getPlayer();
        hiddenRegion.remove(player);
    }

    public void reloadChunks(Player player, Region region, Region exclusion) {
        if (!ENABLED || !FightState.Schem.contains(FightState.getFightState()) || !player.isOnline()) return;

        region.forEachChunk((chunkX, chunkZ) -> {
            if (exclusion.chunkOutside(chunkX, chunkZ)) {
                CraftbukkitWrapper.sendChunk(player, chunkX, chunkZ);
            }
        });
    }

    private Region[] getHiddenRegions(Player player) {
        if (Config.isReferee(player)) return NO_REGIONS;

        // Single lookup: runs on netty threads, the player can leave the team at any time
        FightPlayer fightPlayer = Fight.getFightPlayer(player);
        if (fightPlayer == null) {
            // Spectators: both teams, the rest of the arena contains nothing critical
            return Fight.teams().stream().map(FightTeam::getExtendRegion).toArray(Region[]::new);
        }

        if (fightPlayer.canSeeOpponent()) return NO_REGIONS;

        return new Region[]{Fight.getOpposite(fightPlayer.getTeam()).getExtendRegion()};
    }
}
