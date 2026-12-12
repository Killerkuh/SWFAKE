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

package de.steamwar.bausystem.features.region;

import com.destroystokyo.paper.event.server.ServerTickEndEvent;
import de.steamwar.bausystem.BauSystem;
import de.steamwar.bausystem.region.Region;
import de.steamwar.bausystem.region.RegionType;
import de.steamwar.bausystem.region.flags.Flag;
import de.steamwar.bausystem.region.flags.ProjectileStopperMode;
import de.steamwar.bausystem.utils.ScoreboardElement;
import de.steamwar.linkage.Linked;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntitySpawnEvent;

import java.util.*;

@Linked
public class ProjectileStopperListener implements Listener, ScoreboardElement {
    private Map<Entity, Region> entityMap = new HashMap<>();

    @EventHandler
    public void onTick(ServerTickEndEvent event) {
        entityMap.entrySet().removeIf(entityRegionEntry -> {
            if (entityRegionEntry.getKey().isDead()) return true;
            if (!entityRegionEntry.getValue().getArea().inRegion(entityRegionEntry.getKey().getLocation(), true) || (entityRegionEntry.getValue().getType() == RegionType.GLOBAL && entityRegionEntry.getValue() != Region.getRegion(entityRegionEntry.getKey().getLocation()))) {
                if (entityRegionEntry.getValue().getRegionData().get(Flag.PROJECTILE_STOPPER).isWithDefault(ProjectileStopperMode.ENABLED)) {
                    entityRegionEntry.getKey().remove();
                    return true;
                } else {
                    entityRegionEntry.setValue(Region.getRegion(entityRegionEntry.getKey().getLocation()));
                }
            }
            return false;
        });
    }

    @EventHandler
    public void onEntitySpawn(EntitySpawnEvent event) {
        if (!(event.getEntity() instanceof Projectile)) return;
        addEntity(event.getEntity());
    }

    private void addEntity(Entity entity) {
        Region region = Region.getRegion(entity.getLocation());
        entityMap.put(entity, region);
    }

    @Override
    public ScoreboardGroup getGroup() {
        return ScoreboardGroup.REGION;
    }

    @Override
    public int order() {
        return 2;
    }

    @Override
    public String get(Region region, Player p) {
        if (region.getRegionData().get(Flag.PROJECTILE_STOPPER).isWithDefault(ProjectileStopperMode.ENABLED)) return null;
        return "§e" + BauSystem.MESSAGE.parse(Flag.PROJECTILE_STOPPER.getChatValue(), p) + "§8: " + BauSystem.MESSAGE.parse(region.getRegionData().get(Flag.PROJECTILE_STOPPER).getWithDefault().getChatValue(), p);
    }
}
