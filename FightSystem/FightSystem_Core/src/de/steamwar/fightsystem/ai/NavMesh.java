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

import de.steamwar.entity.RBlockDisplay;
import de.steamwar.entity.REntity;
import de.steamwar.entity.REntityServer;
import de.steamwar.fightsystem.ArenaMode;
import de.steamwar.fightsystem.Config;
import de.steamwar.fightsystem.FightSystem;
import de.steamwar.fightsystem.fight.FightTeam;
import de.steamwar.fightsystem.states.FightState;
import de.steamwar.fightsystem.states.OneShotStateDependent;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.NumberConversions;
import org.bukkit.util.Transformation;
import org.bukkit.util.VoxelShape;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public class NavMesh {

    private static final double PLAYER_FALL_DISTANCE = 3;
    private static final double PLAYER_JUMP_HEIGHT = 1.25;
    private static final double PLAYER_HEIGHT = 1.8;
    private static final Cuboid PLAYER_SHADOW = new Cuboid(0.2, 0, 0.2, 0.6, 1, 0.6);

    private static final Set<Pos> RELATIVE_BLOCKS = new HashSet<>();
    protected static final BlockData PATH_BLOCK = Material.LIME_STAINED_GLASS.createBlockData();

    static {
        for (int y = (int) -Math.ceil(PLAYER_FALL_DISTANCE); y <= Math.ceil(PLAYER_JUMP_HEIGHT); y++) {
            RELATIVE_BLOCKS.add(new Pos(-1, y, 0));
            RELATIVE_BLOCKS.add(new Pos(1, y, 0));
            RELATIVE_BLOCKS.add(new Pos(0, y, -1));
            RELATIVE_BLOCKS.add(new Pos(0, y, 1));
        }
        RELATIVE_BLOCKS.add(new Pos(0, 1, 0));
        RELATIVE_BLOCKS.add(new Pos(0, -1, 0));
    }

    private FightTeam fightTeam;
    private REntityServer server = new REntityServer();

    private Map<Pos, Pos> walkable = new HashMap<>();
    private Map<Pos, Set<Pos>> connections = new HashMap<>(); // Reverse connections!

    @Getter
    private boolean ready = false;

    public NavMesh(FightTeam fightTeam) {
        this.fightTeam = fightTeam;

        new OneShotStateDependent(ArenaMode.All, FightState.PostSchemSetup, () -> {
            Bukkit.getOnlinePlayers().forEach(server::addPlayer);

            Bukkit.getScheduler().runTaskLater(FightSystem.getPlugin(), () -> {
                long time = System.currentTimeMillis();

                fightTeam.getExtendRegion().forEach((x, y, z) -> {
                    if (y < fightTeam.getSchemRegion().getMinY()) return;
                    calculatePosition(new Pos(x, y, z), walkable);
                });

                walkable.values().forEach(this::checkNeighbouring);

                System.out.println("NavMesh initialized in " + (System.currentTimeMillis() - time) + " ms");
                ready = true;
            }, 20);
        });
        new OneShotStateDependent(ArenaMode.All, FightState.Spectate, () -> {
            ready = false;
        });
    }

    private void calculatePosition(Pos pos, Map<Pos, Pos> walkable) {
        Block block = Config.world.getBlockAt(pos.x, pos.y, pos.z);
        // Air is not walkable
        if (block.isPassable()) return;

        // Ignore Ladders from floor calculation!
        if (block.getType() != Material.LADDER) {
            // Floor Position
            pos.floor = playerCollisionMax(block.getCollisionShape());
            // If no walkable block remove
            if (pos.floor == 0) return;
        } else {
            pos.floor = 0.5;
        }

        // Ceiling Position
        pos.ceiling = fightTeam.getExtendRegion().getMaxY() - pos.y;
        for (int y = pos.y + 1; y <= fightTeam.getExtendRegion().getMaxY() + 3; y++) {
            block = Config.world.getBlockAt(pos.x, y, pos.z);
            if (block.isPassable()) continue;
            double min = playerCollisionMin(block.getCollisionShape());
            if (min >= 1.0) continue;
            pos.ceiling = y + min - pos.y;
            break;
        }
        // If player cannot fit remove
        if (pos.ceiling - pos.floor < PLAYER_HEIGHT) return;

        walkable.put(pos, pos);
    }

    @RequiredArgsConstructor
    private static class Pos {
        private final int x;
        private final int y;
        private final int z;
        private double floor = 0;
        private double ceiling = 0;

        @Override
        public String toString() {
            return x + "," + y + "(" + floor + ".." + ceiling + ")" + "," + z;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Pos)) return false;
            Pos pos = (Pos) o;
            return x == pos.x && y == pos.y && z == pos.z;
        }

        @Override
        public int hashCode() {
            return Objects.hash(x, y, z);
        }

        public Pos add(Pos pos) {
            return new Pos(x + pos.x, y + pos.y, z + pos.z);
        }

        public WorldCoordinate toWorld() {
            return new WorldCoordinate(x, y + floor, z);
        }

        public double floorPosition() {
            return y + floor;
        }

        public double ceilingPosition() {
            return y + ceiling;
        }
    }

    private double playerCollisionMax(VoxelShape voxelShape) {
        List<Double> yList = voxelShape.getBoundingBoxes().stream()
                .flatMap(boundingBox -> Stream.of(boundingBox.getMinY(), boundingBox.getMaxY()))
                .sorted()
                .collect(Collectors.toList());

        double collisionY = 0;
        for (double y : yList) {
            if (voxelShape.getBoundingBoxes()
                    .stream()
                    .noneMatch(boundingBox -> collides(y, boundingBox))) {
                collisionY = y;
                break;
            }
        }

        return collisionY;
    }

    private double playerCollisionMin(VoxelShape voxelShape) {
        List<Double> yList = voxelShape.getBoundingBoxes().stream()
                .flatMap(boundingBox -> Stream.of(boundingBox.getMinY(), boundingBox.getMaxY()))
                .sorted(Comparator.reverseOrder())
                .collect(Collectors.toList());

        double collisionY = 1.5;
        for (double y : yList) {
            if (voxelShape.getBoundingBoxes()
                    .stream()
                    .noneMatch(boundingBox -> collides(y - 1, boundingBox))) {
                collisionY = y;
                break;
            }
        }

        return collisionY;
    }

    private boolean collides(double y, BoundingBox boundingBox) {
        Cuboid second = new Cuboid(boundingBox.getMinX(), boundingBox.getMinY(), boundingBox.getMinZ(), boundingBox.getWidthX(), boundingBox.getHeight(), boundingBox.getWidthZ());
        return PLAYER_SHADOW.setY(y).intersects(second);
    }

    @AllArgsConstructor
    private static class Cuboid {
        private double x;
        private double y;
        private double z;
        private double dx;
        private double dy;
        private double dz;

        public boolean intersects(Cuboid cuboid) {
            double minx = x - cuboid.dx;
            double miny = y - cuboid.dy;
            double minz = z - cuboid.dz;
            double maxx = minx + dx + cuboid.dx;
            double maxy = miny + dy + cuboid.dy;
            double maxz = minz + dz + cuboid.dz;
            return maxx > cuboid.x && maxy > cuboid.y && maxz > cuboid.z && minx < cuboid.x && miny < cuboid.y && minz < cuboid.z;
        }

        public Cuboid setY(double y) {
            return new Cuboid(x, y, z, dx, dy, dz);
        }
    }

    public void update(WorldCoordinate coordinate) {
        final int px = coordinate.getBlockX();
        final int py = coordinate.getBlockY();
        final int pz = coordinate.getBlockZ();

        for (int x = -2; x <= 2; x++) {
            for (int z = -2; z <= 2; z++) {
                for (int y = fightTeam.getSchemRegion().getMinY(); y <= py + 2; y++) {
                    Pos current = new Pos(px + x, y, pz + z);
                    walkable.remove(current);
                    calculatePosition(current, walkable);
                }
            }
        }

        walkable.values().forEach(this::checkNeighbouring);
    }

    private void checkNeighbouring(Pos pos) {
        for (Set<Pos> value : connections.values()) {
            value.remove(pos);
        }

        for (Pos relative : RELATIVE_BLOCKS) {
            Pos other = walkable.get(pos.add(relative));
            if (other == null) continue;

            Block thisBlock = Config.world.getBlockAt(pos.x, pos.y, pos.z);
            Block otherBlock = Config.world.getBlockAt(other.x, other.y, other.z);

            if (thisBlock.getType() != Material.LADDER && otherBlock.getType() == Material.LADDER) {
                if ((relative.x != 0 || relative.z != 0) && pos.y != other.y) continue;
            } else {
                // Check if jumpable vertical distance
                if (other.floorPosition() - pos.floorPosition() > PLAYER_JUMP_HEIGHT) continue;
                // Check if Ceiling is high enough for player walking down!
                if (other.ceilingPosition() < pos.floorPosition() + PLAYER_HEIGHT) continue;
            }

            connections.computeIfAbsent(other, __ -> new LinkedHashSet<>()).add(pos);
        }
    }

    private Pos toPos(WorldCoordinate coordinate) {
        Pos pos = new Pos(coordinate.getBlockX(), coordinate.getBlockY(), coordinate.getBlockZ());
        if (walkable.containsKey(pos)) return walkable.get(pos);
        pos = new Pos(pos.x, pos.y - 1, pos.z);
        if (walkable.containsKey(pos)) return walkable.get(pos);
        return null;
    }

    public boolean isWalkable(WorldCoordinate coordinate) {
        Pos pos = new Pos(coordinate.getBlockX(), NumberConversions.floor(coordinate.getY() - 0.0625), coordinate.getBlockZ());
        return walkable.containsKey(pos);
    }

    public List<WorldCoordinate> walkable() {
        return walkable.values().stream().map(Pos::toWorld).collect(Collectors.toList());
    }

    public List<WorldCoordinate> pathToNearest(WorldCoordinate fromCoordinate, WorldCoordinate toCoordinate) {
        Pos to = toPos(toCoordinate);
        if (walkable.containsKey(to)) return path(toPos(fromCoordinate), to);

        Pos closestTo = walkable.values()
                .stream()
                .filter(pos -> {
                    double distance = pos.toWorld().distanceSquared(toCoordinate);
                    return distance < AI.INTERACTION_RANGE * AI.INTERACTION_RANGE && distance > 1.5 * 1.5;
                })
                .min(Comparator.comparing(pos -> pos.toWorld().distanceSquared(toCoordinate)))
                .orElse(null);

        if (closestTo == null) {
            return Collections.emptyList();
        }
        return path(toPos(fromCoordinate), closestTo);
    }

    public List<WorldCoordinate> path(WorldCoordinate fromCoordinate, WorldCoordinate toCoordinate) {
        Pos from = toPos(fromCoordinate);
        Pos to = toPos(toCoordinate);
        return path(from, to);
    }

    private List<WorldCoordinate> path(Pos from, Pos to) {
        server.getEntities().forEach(REntity::die);

        if (from == null || to == null) {
            return Collections.emptyList();
        }
        if (from.equals(to)) {
            return Collections.emptyList();
        }

        List<Pos> checking = new ArrayList<>(Arrays.asList(to));
        Map<Pos, Pos> route = new HashMap<>();
        while (!checking.isEmpty()) {
            Set<Pos> toCheck = new HashSet<>();
            for (Pos pos : checking) {
                boolean foundFrom = false;
                Set<Pos> successors = connections.get(pos);
                if (successors == null) {
                    return Collections.emptyList();
                }
                for (Pos p : successors) {
                    if (route.containsKey(p)) continue;
                    route.put(p, pos);
                    toCheck.add(p);
                    foundFrom = p.equals(from);
                    if (foundFrom) break;
                }

                if (foundFrom) {
                    List<Pos> path = new ArrayList<>();
                    path.add(from);

                    while (path.get(path.size() - 1) != to) {
                        path.add(route.get(path.get(path.size() - 1)));
                    }

                    for (int i = 0; i < path.size(); i++) {
                        path.set(i, walkable.get(path.get(i)));
                    }

                    int i = 0;
                    while (i < path.size() - 1) {
                        Pos current = path.get(i);
                        Pos next = path.get(i + 1);

                        if (current.floorPosition() > next.floorPosition() + 1) {
                            Pos between = new Pos(next.x, current.y, next.z);
                            between.floor = current.floor;
                            path.add(i + 1, between);
                            i++;
                        }
                        i++;
                    }

                    List<WorldCoordinate> coordinates = path.stream().skip(1).map(Pos::toWorld).collect(Collectors.toList());
                    coordinates.forEach(coordinate -> {
                        RBlockDisplay block = new RBlockDisplay(server, coordinate.toLocation(Config.world));
                        block.setBlock(PATH_BLOCK);
                        block.setTransform(new Transformation(new Vector3f(0, 0, 0), new AxisAngle4f(0, 0, 0, 0), new Vector3f(1, 0.001F, 1), new AxisAngle4f(0, 0, 0, 0)));
                    });

                    coordinates.forEach(vector -> vector.add(0.5, 0, 0.5));
                    return coordinates;
                }
            }

            checking.clear();
            checking.addAll(toCheck);
        }

        return Collections.emptyList();
    }
}
