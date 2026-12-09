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

package de.steamwar.fightsystem.listener;

import de.steamwar.fightsystem.Config;
import de.steamwar.fightsystem.states.FightState;
import de.steamwar.fightsystem.states.StateDependentTask;
import de.steamwar.fightsystem.utils.Region;
import de.steamwar.linkage.Linked;
import net.minecraft.world.entity.projectile.hurtingprojectile.windcharge.WindCharge;
import org.bukkit.Location;

@Linked
public class WindchargeStopper {
    public WindchargeStopper() {
        canCrossMiddle = Config.GameModeConfig.Arena.WindchargesCanCrossMiddle;
        canLeaveRegion = Config.GameModeConfig.Arena.WindchargesCanLeaveRegion;
        limit = Config.GameModeConfig.Arena.WindchargeLimit;

        boolean enabled = limit >= 0 || !canCrossMiddle || !canLeaveRegion;

        new StateDependentTask(enabled, FightState.Running, this::run, 1, 1);
    }

    private static final int middleLine = Config.SpecSpawn.getBlockZ();
    private static final Class<?> windChargeClass = WindCharge.class;

    private final boolean canCrossMiddle;
    private final boolean canLeaveRegion;
    private final int limit;

    private int blueCount;
    private int redCount;

    private void run() {
        redCount = 0;
        blueCount = 0;

        Recording.iterateOverEntities(windChargeClass::isInstance, entity -> {
            Location location = entity.getLocation();
            Location nextlocation = location.clone().add(entity.getVelocity());

            if (!canCrossMiddle) {
                boolean passedMiddle = nextlocation.getBlockZ() >= middleLine && location.getBlockZ() <= middleLine ||
                        nextlocation.getBlockZ() <= middleLine && location.getBlockZ() >= middleLine;
                if (passedMiddle) {
                    entity.remove();
                    return;
                }
            }

            Region region = Config.BlueExtendRegion.inRegion(location) ? Config.BlueExtendRegion
                    : Config.RedExtendRegion.inRegion(location) ? Config.RedExtendRegion
                    : null;

            if (!canLeaveRegion) {
                if (region == null) {
                    entity.remove();
                    return;
                }
                if (!region.inRegion(nextlocation)) {
                    entity.remove();
                    return;
                }
            }

            if (limit >= 0 && region != null) {
                if (region == Config.BlueExtendRegion) {
                    if (++blueCount > limit) entity.remove();
                } else {
                    if (++redCount > limit) entity.remove();
                }
            }
        });
    }
}
