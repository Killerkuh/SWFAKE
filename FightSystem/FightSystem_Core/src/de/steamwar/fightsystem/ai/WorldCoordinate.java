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

package de.steamwar.fightsystem.ai;

import de.steamwar.fightsystem.fight.Fight;
import de.steamwar.fightsystem.fight.FightTeam;
import de.steamwar.fightsystem.utils.Region;
import lombok.AllArgsConstructor;
import lombok.Getter;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.util.NumberConversions;
import org.bukkit.util.Vector;

@Getter
@AllArgsConstructor
public class WorldCoordinate {
    private double x;
    private double y;
    private double z;

    public static WorldCoordinate from(Location location) {
        return new WorldCoordinate(location.getX(), location.getY(), location.getZ());
    }

    public static WorldCoordinate from(Vector vector) {
        return new WorldCoordinate(vector.getX(), vector.getY(), vector.getZ());
    }

    public int getBlockX() {
        return NumberConversions.floor(x);
    }

    public int getBlockY() {
        return NumberConversions.floor(y);
    }

    public int getBlockZ() {
        return NumberConversions.floor(z);
    }

    public double distanceSquared(WorldCoordinate coordinate) {
        return NumberConversions.square(x - coordinate.x) + NumberConversions.square(y - coordinate.y) + NumberConversions.square(z - coordinate.z);
    }

    public LocalCoordinate toLocal(FightTeam team) {
        // TODO: Fix the of by one blue/red
        Region extend = team.getExtendRegion();
        if (Fight.getUnrotated() == team) {
            return new LocalCoordinate(
                    x - extend.getMinX(),
                    y - team.getSchemRegion().getMinY(),
                    z - extend.getMinZ()
            );
        } else {
            return new LocalCoordinate(
                    extend.getMaxX() - x + 1,
                    y - team.getSchemRegion().getMinY(),
                    extend.getMaxZ() - z + 1
            );
        }
    }

    public WorldCoordinate add(WorldCoordinate worldCoordinate) {
        this.x += worldCoordinate.x;
        this.y += worldCoordinate.y;
        this.z += worldCoordinate.z;
        return this;
    }

    public WorldCoordinate add(double x, double y, double z) {
        this.x += x;
        this.y += y;
        this.z += z;
        return this;
    }

    public Vector toVector() {
        return new Vector(x, y, z);
    }

    public Location toLocation(World world) {
        return new Location(world, x, y, z);
    }

    @Override
    public String toString() {
        return "World{" + x + "," + y + "," + z + "}";
    }
}
