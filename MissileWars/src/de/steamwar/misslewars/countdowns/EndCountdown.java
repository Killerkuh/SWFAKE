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

package de.steamwar.misslewars.countdowns;

import de.steamwar.gamecore.phase.PhaseFeature;
import de.steamwar.gamecore.region.Region;
import de.steamwar.gamecore.world.ArenaReset;
import de.steamwar.linkage.Linked;
import de.steamwar.misslewars.*;
import kotlin.Unit;
import org.bukkit.Bukkit;
import org.bukkit.scheduler.BukkitTask;

import java.util.EnumSet;

@Linked
public class EndCountdown implements PhaseFeature {

    private BukkitTask task;

    public EndCountdown() {
        MissileWars.getPhases().bind(EnumSet.of(FightState.END), this);
    }

    @Override
    public void enable() {
        if (Config.isEvent()) {
            task = Bukkit.getScheduler().runTaskLater(MissileWars.getPlugin(), this::stop, 200);
        } else {
            task = Bukkit.getScheduler().runTaskLater(MissileWars.getPlugin(), this::restart, Config.EndTime);
        }
    }

    private void restart() {
        // Every chunk the arena touches, up to the chunk of the maximum coordinate rounded up
        Region chunks = new Region(Config.ArenaMinX, 0, Config.ArenaMinZ, Config.ArenaMaxX + 15, 0, Config.ArenaMaxZ + 15);
        ArenaReset.INSTANCE.reset(Bukkit.getWorlds().get(0), chunks, entity -> true, () -> Unit.INSTANCE);
        MissileWars.waiting();
    }

    private void stop() {
        //Staggered kick to prevent lobby overloading
        if (Bukkit.getOnlinePlayers().isEmpty()) {
            Bukkit.shutdown();
            return;
        }

        Bukkit.getOnlinePlayers().iterator().next().kickPlayer(null);
        Bukkit.getScheduler().runTaskLater(MissileWars.getPlugin(), this::stop, 10);
    }

    @Override
    public void disable() {
        if (task != null && !task.isCancelled()) task.cancel();
    }
}
