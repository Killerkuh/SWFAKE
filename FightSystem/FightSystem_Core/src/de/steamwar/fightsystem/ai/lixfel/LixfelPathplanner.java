/*
 *   This file is a part of the SteamWar software.
 *
 *   Copyright (C) 2024  SteamWar.de-Serverteam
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

package de.steamwar.fightsystem.ai.lixfel;

import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.extent.clipboard.Clipboard;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.Region;
import de.steamwar.fightsystem.Config;
import de.steamwar.fightsystem.ai.AI;
import de.steamwar.fightsystem.utils.WorldeditWrapper;
import org.bukkit.Material;
import org.bukkit.block.Banner;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.*;
import org.bukkit.util.Vector;

import java.util.*;
import java.util.function.Supplier;
import java.util.stream.Collectors;

public class LixfelPathplanner {

    private static final double INTERACTION_RANGE = AI.INTERACTION_RANGE - 0.05;

    private static double blockHeight(Clipboard clipboard, BlockVector3 vector) {
        BlockData data = BukkitAdapter.adapt(clipboard.getFullBlock(vector));
        Material material = data.getMaterial();
        if(material.isOccluding())
            return 1.0;

        if(material.isSolid()) {
            if(material.isInteractable()) {
                if(data instanceof Stairs)
                    return 1.0;
                else if(data instanceof Fence)
                    return 1.5;
                else if(data instanceof Bed)
                    return 0.5625;
                else if(data instanceof TrapDoor)
                    return -1.0;
            } else {
                if(data instanceof Slab)
                    return ((Slab)data).getType() == Slab.Type.BOTTOM ? 0.5 : 1.0;
                else if(data instanceof Wall)
                    return 1.5;
                else if(data instanceof Banner || material.name().endsWith("PRESSURE_PLATE"))
                    return 0.0;

                return 1.0;
            }
        } else {
            if(material == Material.LADDER || material == Material.SCAFFOLDING)
                return -1.0;
            else if(material.name().endsWith("_CARPET"))
                return 0.0625;
        }

        return 0.0;
    }

    private static Vector toBukkit(BlockVector3 vector, double height) {
        return new Vector(vector.getX() + 0.5, vector.getY() + height, vector.getZ() + 0.5);
    }

    private final AI ai;
    private final BlockVector3 diff;
    private final Set<Vector> ladders = new HashSet<>();
    private final Map<Vector, List<Vector>> neighbours = new HashMap<>();

    public LixfelPathplanner(AI ai, Clipboard clipboard) {
        this.ai = ai;

        Vector clipboardToSchem = new Vector(Config.BluePasteRegion.getSizeX(), Config.BluePasteRegion.getSizeY(), Config.BluePasteRegion.getSizeZ())
                .subtract(WorldeditWrapper.impl.getDimensions(clipboard))
                .multiply(0.5)
                .add(new Vector(Config.PreperationArea, 0, Config.PreperationArea));
        diff = clipboard.getRegion().getMinimumPoint().subtract(clipboardToSchem.getBlockX(), clipboardToSchem.getBlockY(), clipboardToSchem.getBlockZ());

        fillWalkable(clipboard);
    }

    private void fillWalkable(Clipboard clipboard) {
        List<Vector> walkable = new ArrayList<>();
        Region region = clipboard.getRegion();
        clipboard.getRegion().forEach(vector -> {
            BlockVector3 below = vector.subtract(0, 1, 0);
            BlockVector3 above = vector.add(0, 1, 0);

            double aboveHeight = region.contains(above) ? blockHeight(clipboard, above) : 0.0;
            if(aboveHeight > 0.0)
                return;

            double belowHeight = region.contains(below) ? blockHeight(clipboard, below) : 0.0;
            double height = blockHeight(clipboard, vector);
            if(height == 0.0 && Math.abs(belowHeight) < 1.0)
                return;

            if(height >= 1.0 && region.contains(above))
                return;

            Vector block = toBukkit(vector.subtract(diff), Math.max(height, 0.0));
            walkable.add(block);
            if(height < 0.0)
                ladders.add(block);
        });

        for(Vector vector : walkable) {
            neighbours.put(vector, walkable.stream().filter(neighbour -> neighbouring(neighbour, vector)).filter(neighbour -> neighbour != vector).collect(Collectors.toList()));
        }
    }

    public Vector clipboardToSchem(BlockVector3 vector) {
        return toBukkit(vector.subtract(diff), 0.0);
    }

    public boolean isLadder(Vector vector) {
        return ladders.contains(vector);
    }

    public void addPosition(Vector vector) {
        List<Vector> n = neighbours.keySet().stream().filter(neighbour -> neighbouring(neighbour, vector)).collect(Collectors.toList());
        neighbours.put(vector, new ArrayList<>(n));

        for(Vector neighbour : n) {
            neighbours.computeIfPresent(neighbour, (neighBour, list) -> {
                list.add(vector);
                return list;
            });
        }
    }

    public void removePosition(Vector vector) {
        ladders.remove(vector);
        List<Vector> n = neighbours.remove(vector);
        if(n == null)
            return;

        for(Vector neighbour : n) {
            neighbours.computeIfPresent(neighbour, (neighBour, list) -> {
                list.remove(vector);
                return list;
            });
        }
    }

    public PlanResult inRange(double rating, Vector target, Supplier<PlanResult> plan) {
        return inRangeAndTime(rating, 0, target, plan);
    }

    public PlanResult inRangeAndTime(double rating, int time, Vector target, Supplier<PlanResult> plan) {
        Vector position = ai.getPosition();
        double eyeHeight = ai.getEntity().getEyeHeight();
        boolean inRange = new Vector(0, eyeHeight, 0).add(position).distance(target) <= INTERACTION_RANGE;
        if(inRange)
            return time <= 0 ? plan.get() : PlanResult.EMPTY;

        List<Vector> path = new ArrayList<>(planToRange(position, new Vector(0, -eyeHeight, 0).add(target), INTERACTION_RANGE));
        if(path.isEmpty() || time > path.size()*AI.MOVEMENT_DELAY)
            return PlanResult.EMPTY;

        return new PlanResult(rating, () -> ai.move(path.get(0)));
    }

    public List<Vector> planToAnywhere(Vector start, Vector destination) {
        Vector intermediate = neighbours.keySet().stream().filter(vector -> neighbouring(vector, destination)).findAny().orElse(null);

        if(intermediate == null)
            return Collections.emptyList();

        List<Vector> plan = new ArrayList<>(plan(start, Collections.singletonList(intermediate)));
        plan.add(destination);

        return plan;
    }

    public List<Vector> planToRange(Vector start, Vector destination, double range) {
        return plan(start, neighbours.keySet().stream().filter(vector -> vector.distance(destination) <= range).collect(Collectors.toList()));
    }

    private List<Vector> plan(Vector start, List<Vector> destinations) {
        for(Vector destination : destinations)
            if(neighbouring(start, destination))
                return Collections.singletonList(destination);

        Map<Vector, Vector> approach = new HashMap<>();
        Set<Vector> checking = new HashSet<>(destinations);

        while(!checking.isEmpty()) {
            Set<Vector> toCheck = new HashSet<>();
            for(Vector current : checking) {
                Vector firstStep = neighbours.get(current).stream()
                        .filter(vector -> !approach.containsKey(vector))
                        .filter(next -> {
                            approach.put(next, current);
                            toCheck.add(next);
                            return neighbouring(next, start);
                        })
                        .findAny().orElse(null);

                if(firstStep != null) {
                    List<Vector> path = new ArrayList<>();
                    path.add(firstStep);

                    while(!destinations.contains(path.get(path.size()-1))) {
                        path.add(approach.get(path.get(path.size()-1)));
                    }

                    return path;
                }
            }
            checking = toCheck;
        }

        return Collections.emptyList();
    }

    private boolean neighbouring(Vector a, Vector b) {
        return Math.abs(a.getX() - b.getX()) <= 1 && Math.abs(a.getY() - b.getY()) <= 1 && Math.abs(a.getZ() - b.getZ()) <= 1;
    }
}
