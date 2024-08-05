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
import de.steamwar.fightsystem.Config;
import de.steamwar.fightsystem.ai.AI;
import lombok.AllArgsConstructor;
import lombok.Getter;
import org.bukkit.Material;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Dropper;
import org.bukkit.block.data.*;
import org.bukkit.block.data.type.Comparator;
import org.bukkit.block.data.type.Observer;
import org.bukkit.block.data.type.*;
import org.bukkit.util.Vector;

import java.util.*;
import java.util.stream.Collectors;

public class LixfelCircuit {
    private final Map<Vector, Component> grid = new HashMap<>();

    public LixfelCircuit(AI ai, LixfelPathplanner pathplanner, Clipboard clipboard) {
        for(BlockVector3 block : clipboard.getRegion()) {
            BlockData data = getData(clipboard, block);
            Set<BlockVector3> sources = getSources(clipboard, block, data);

            //TODO other triggers without sources
            if(!sources.isEmpty() || data instanceof Switch || data instanceof NoteBlock || data instanceof TripwireHook || data instanceof Lectern || data.getMaterial().name().endsWith("PRESSURE_PLATE"))
                grid.put(pathplanner.clipboardToSchem(block), new Component(sources.stream().map(pathplanner::clipboardToSchem).collect(Collectors.toSet()), data));
        }

        for(Vector block : grid.keySet())
            Config.world.getBlockAt(ai.translate(block).add(0, ai.getTeam().getExtendRegion().getSizeY(), 0)).setType(Material.STONE);
        for(Map.Entry<Vector, Component> entry : grid.entrySet())
            if(entry.getValue().isOpenEnd())
                Config.world.getBlockAt(ai.translate(entry.getKey()).add(0, ai.getTeam().getExtendRegion().getSizeY(), 0)).setType(Material.GLASS);

        Map<Vector, Map<Integer, List<Vector>>> cannonMap = new HashMap<>();
        for (Map.Entry<Vector, Component> openEndEntry : grid.entrySet()) {
            Component openEnd = openEndEntry.getValue();
            if(!openEnd.isOpenEnd())
                continue;

            List<DelayedPos> list = new ArrayList<>();
            fillTriggers(ai, new HashSet<>(), list, openEndEntry.getKey(), 0);

            for(DelayedPos pos : list) {
                cannonMap.computeIfAbsent(pos.pos, p -> new HashMap<>()).computeIfAbsent(pos.delay, delay -> new ArrayList<>()).add(openEndEntry.getKey());
            }
        }

        for(Map.Entry<Vector, Map<Integer, List<Vector>>> entry : cannonMap.entrySet()) {
            Map<Integer, List<Vector>> ends = entry.getValue();
            List<Vector> propellants = null;
            List<Vector> projectiles = new ArrayList<>();
            int visited = 0;
            for(int time = 0; time < 100; time++) {
                List<Vector> step = ends.get(time);
                if(step == null)
                    continue;

                if(propellants == null) {
                    //if(step.size() >= 4)
                        propellants = step;
                } else {
                    projectiles.addAll(step);
                }

                visited++;
                if(visited == ends.size())
                    break;
            }

            if(propellants != null /*&& !projectiles.isEmpty()*/) {
                Config.world.getBlockAt(ai.translate(entry.getKey()).add(0, ai.getTeam().getExtendRegion().getSizeY(), 0)).setType(Material.RED_WOOL);
                for(Vector propellant : propellants)
                    Config.world.getBlockAt(ai.translate(propellant).add(0, ai.getTeam().getExtendRegion().getSizeY(), 0)).setType(Material.GREEN_WOOL);
                for(Vector projectile : projectiles)
                    Config.world.getBlockAt(ai.translate(projectile).add(0, ai.getTeam().getExtendRegion().getSizeY(), 0)).setType(Material.BLUE_WOOL);
            }
        }
    }

    private void fillTriggers(AI ai, Set<Vector> seen, List<DelayedPos> list, Vector pos, int delay) {
        if(!seen.add(pos))
            return;

        Component component = grid.get(pos);
        if(component == null)
            return;

        Config.world.getBlockAt(ai.translate(pos).add(0, ai.getTeam().getExtendRegion().getSizeY(), 0)).setType(Material.GREEN_STAINED_GLASS);
        delay += component.delay();
        if(component.isTrigger())
            list.add(new DelayedPos(pos, delay));

        for(Vector source : component.getSources())
            fillTriggers(ai, seen, list, source, delay);
    }

    private static final BlockVector3[] directNeighbours = new BlockVector3[]{BlockVector3.UNIT_X, BlockVector3.UNIT_Y, BlockVector3.UNIT_Z, BlockVector3.UNIT_MINUS_X, BlockVector3.UNIT_MINUS_Y, BlockVector3.UNIT_MINUS_Z};
    private Set<BlockVector3> getSources(Clipboard clipboard, BlockVector3 block, BlockData data) {
        Set<BlockVector3> sources = new HashSet<>();

        if(data instanceof Observer) {
            BlockFace face = ((Directional) data).getFacing();
            BlockVector3 source = block.add(face.getModX(), face.getModY(), face.getModZ());
            BlockData sourceData = getData(clipboard, source);
            if(sourceData instanceof AnaloguePowerable || sourceData instanceof Powerable || sourceData instanceof Lightable || sourceData instanceof Hopper || sourceData instanceof Piston || sourceData instanceof TechnicalPiston || data instanceof Dispenser || data instanceof Dropper || sourceData.getMaterial().isAir() || sourceData.getMaterial() == Material.TNT)
                sources.add(source);
        } else if (data instanceof Repeater || data instanceof RedstoneWallTorch) {
            BlockFace face = ((Directional) data).getFacing(); //TODO correct directions?
            powers(clipboard, block, sources, BlockVector3.at(face.getModX(), face.getModY(), face.getModZ()));
        } else if (data instanceof Comparator) {
            BlockFace face = ((Directional) data).getFacing();
            BlockVector3 neighbour = BlockVector3.at(face.getModX(), face.getModY(), face.getModZ());
            powers(clipboard, block, sources, neighbour);
            powersDirectly(clipboard, block, sources, BlockVector3.at(face.getModZ(), 0, face.getModX()), BlockVector3.at(-face.getModZ(), 0, -face.getModX()));
            BlockVector3 source = block.add(neighbour);
            BlockData sourceData = getData(clipboard, source);
            if(sourceData instanceof Furnace || sourceData instanceof Chest || sourceData instanceof NoteBlock || sourceData instanceof Lectern || sourceData instanceof Hopper)
                sources.add(source);
        } else if (data instanceof RedstoneWire) {
            powers(clipboard, block, sources, directNeighbours);
            powersRedstone(clipboard, block, sources, BlockVector3.at(-1, -1, 0), BlockVector3.at(1, -1, 0), BlockVector3.at(0, -1, -1), BlockVector3.at(0, -1, 1));
        } else if (data instanceof Piston) {
            BlockFace face = ((Directional) data).getFacing();
            for (BlockVector3 neighbour : directNeighbours)
                if (neighbour.getX() != face.getModX() || neighbour.getY() != face.getModY() || neighbour.getZ() != face.getModZ())
                    powers(clipboard, block, sources, neighbour);

            powers(clipboard, block, sources, BlockVector3.at(0, 2, 0));
        } else if (data instanceof Powerable || data instanceof Dispenser || data instanceof Dropper || data.getMaterial().isAir() || data.getMaterial() == Material.TNT || data.getMaterial().name().endsWith("PRESSURE_PLATE")) {
            powers(clipboard, block, sources, directNeighbours);
        } else if (data.getMaterial() == Material.REDSTONE_TORCH) {
            powers(clipboard, block, sources, BlockVector3.UNIT_MINUS_Y);
        }

        sources.remove(block);
        return sources;
    }

    private void powers(Clipboard clipboard, BlockVector3 block, Set<BlockVector3> sources, BlockVector3... eligibleNeighbours) {
        for(BlockVector3 neighbour : eligibleNeighbours) {
            BlockVector3 source = block.add(neighbour);
            if(powers(clipboard, source, block))
                sources.add(source);
        }
    }

    private boolean powers(Clipboard clipboard, BlockVector3 block, BlockVector3 target) {
        BlockData data = getData(clipboard, block);
        if(data.getMaterial().isOccluding() || data.getMaterial() == Material.REDSTONE_LAMP) {
            for (BlockVector3 neighbour : directNeighbours) {
                BlockVector3 source = block.add(neighbour);
                if(powersDirectly(source, getData(clipboard, source), block))
                    return true;
            }
        }

        return powersDirectly(block, data, target);
    }

    private void powersDirectly(Clipboard clipboard, BlockVector3 block, Set<BlockVector3> sources, BlockVector3... eligibleNeighbours) {
        for(BlockVector3 neighbour : eligibleNeighbours) {
            BlockVector3 source = block.add(neighbour);
            if(powersDirectly(source, getData(clipboard, source), block))
                sources.add(source);
        }
    }

    private boolean powersDirectly(BlockVector3 block, BlockData data, BlockVector3 target) {
        if(data instanceof Comparator || data instanceof Repeater || data instanceof Observer) {
            BlockFace face = ((Directional)data).getFacing().getOppositeFace();
            return target.equals(block.add(face.getModX(), face.getModY(), face.getModZ()));
        }

        return powersRedstone(block, data, target) || data.getMaterial() == Material.REDSTONE_BLOCK || data instanceof RedstoneWallTorch || data instanceof Switch || data instanceof TripwireHook || data.getMaterial() == Material.REDSTONE_TORCH;
    }

    private void powersRedstone(Clipboard clipboard, BlockVector3 block, Set<BlockVector3> sources, BlockVector3... eligibleNeighbours) {
        for(BlockVector3 neighbour : eligibleNeighbours) {
            BlockVector3 source = block.add(neighbour);
            if(powersRedstone(source, getData(clipboard, source), block))
                sources.add(source);
        }
    }

    private boolean powersRedstone(BlockVector3 block, BlockData data, BlockVector3 target) {
        if (!(data instanceof RedstoneWire))
            return false;

        RedstoneWire wire = (RedstoneWire) data;
        BlockVector3 delta = target.subtract(block);
        for(BlockFace face : wire.getAllowedFaces()) {
            if(face.getModX() != delta.getX() || face.getModZ() != delta.getZ())
                continue;

            RedstoneWire.Connection connection = wire.getFace(face);
            return connection == RedstoneWire.Connection.UP || (delta.getY() == 0 && connection == RedstoneWire.Connection.SIDE);
        }
        return false;
    }

    private BlockData getData(Clipboard clipboard, BlockVector3 v) {
        if (!clipboard.getRegion().contains(v))
            return Material.AIR.createBlockData();

        return BukkitAdapter.adapt(clipboard.getBlock(v));
    }

    @AllArgsConstructor
    private static class DelayedPos {
        Vector pos;
        int delay;
    }

    @Getter
    @AllArgsConstructor
    private static class Component {
        private final Set<Vector> sources;
        private final BlockData data;

        public int delay() {
            if(data instanceof Repeater)
                return ((Repeater)data).getDelay();
            if(data instanceof Observer || data instanceof Piston || data instanceof Comparator)
                return 1;
            return 0;
        }

        public boolean isOpenEnd() {
            Material material = data.getMaterial();
            return material.isAir() || material == Material.TNT || material == Material.DISPENSER;
        }

        public boolean isTrigger() {
            //TODO "open" observer
            return data instanceof Switch || data instanceof NoteBlock || data instanceof TripwireHook || data instanceof Lectern || data.getMaterial().name().endsWith("PRESSURE_PLATE");
        }
    }
}
