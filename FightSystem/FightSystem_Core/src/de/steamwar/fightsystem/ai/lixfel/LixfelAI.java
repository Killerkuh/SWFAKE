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
import de.steamwar.fightsystem.Config;
import de.steamwar.fightsystem.ai.AI;
import de.steamwar.fightsystem.fight.FightTeam;
import de.steamwar.fightsystem.states.FightState;
import de.steamwar.sql.SchematicNode;
import de.steamwar.sql.SteamwarUser;
import lombok.Setter;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Waterlogged;
import org.bukkit.util.Vector;

import java.util.*;
import java.util.function.Predicate;
import java.util.function.Supplier;

public class LixfelAI extends AI {

    private static final Vector CENTER_BLOCK = new Vector(0.5, 0.5, 0.5);

    private final Random random = new Random();

    private List<Supplier<PlanResult>> plans = new ArrayList<>();
    private LixfelPathplanner pathplanner;
    private LixfelCircuit circuit;
    private MovementEmergency movementEmergency;

    public LixfelAI(FightTeam team) {
        super(team, SteamwarUser.get("Lixfel.AI"));
        getEntity().setGlowing(true);
    }

    @Override
    public SchematicNode chooseSchematic() {
        List<SchematicNode> publics = SchematicNode.getAllSchematicsOfType(0, Config.SchematicType.toDB());
        return publics.stream().filter(s -> s.getName().equals("TheUnderground")).findAny().orElseGet(() -> publics.get(random.nextInt(publics.size())));
    }

    @Override
    public void schematic(Clipboard clipboard) {
        pathplanner = new LixfelPathplanner(this, clipboard);
        circuit = new LixfelCircuit(this, pathplanner, clipboard);
        movementEmergency = new MovementEmergency();

        //TODO low priority plan to reconnect split walkable grid
        plans = new ArrayList<>();
        plans.add(movementEmergency);
        //plans.add(new ReadyPlan());

        List<Vector> waterBlocks = findBlocks(clipboard, data -> data.getMaterial() == Material.WATER || (data instanceof Waterlogged && ((Waterlogged)data).isWaterlogged()));

        if(team.getSchematic() == 111476) { //MWG TheUnderground
            plans.add(new TimedInteraction(200.0, -1, new Vector(25.5, 15.5, 25.5)));
            plans.add(new TimedInteraction(210.0, 420, new Vector(21.5, 15.5, 24.5)));

            List<Cannon> cannons = new ArrayList<>(Arrays.asList(
                    new Cannon(new Vector(11.5,25.5,11.5), 10,23,14, 12,23,14, 10,23,12, 12,23,12, 12,24,15, 10,24,14, 12,23,15, 12,24,14, 11,24,12, 10,24,15, 12,24,12, 10,23,15, 10,24,12),
                    new Cannon(new Vector(39.5,25.5,11.5), 38,24,15, 38,23,12, 40,23,14, 40,24,12, 40,23,15, 40,24,14, 39,24,12, 38,23,14, 40,24,15, 40,23,12, 38,23,15, 38,24,12, 38,24,14),
                    new Cannon(new Vector(12.5,18.5,11.5), 13,17,15, 13,17,16, 13,18,16, 13,18,14, 14,18,14, 14,17,15, 14,17,16, 14,18,16, 13,17,14, 14,17,14, 13,18,15, 14,18,15),
                    new Cannon(new Vector(38.5,18.5,11.5), 37,18,14, 36,18,14, 36,17,15, 37,17,15, 37,18,15, 36,18,15, 36,17,14, 37,17,14, 36,17,16, 37,17,16, 36,18,16, 37,18,16),
                    new Cannon(new Vector(9.5,9.5,16.5), 10,11,17, 10,8,19, 10,8,17, 11,8,19, 11,8,15, 10,8,15, 12,8,15, 10,10,15, 12,7,19, 11,10,15, 12,8,19, 12,7,15, 11,7,15, 10,9,17, 11,9,19, 12,9,19, 10,9,19, 10,7,17, 11,7,19, 10,7,15, 10,7,19, 10,10,17, 12,9,15, 10,9,15, 11,9,15, 12,10,19, 11,10,19, 12,10,15, 10,6,17, 10,10,19),
                    new Cannon(null, 23,5,9, 23,6,9, 23,7,9, 23,8,9),
                    new Cannon(null, 27,5,9, 27,6,9, 27,7,9, 27,8,9)
            ));
            plans.addAll(cannons);
            assignWater(cannons, waterBlocks);
        }
    }

    @Override
    public void move(Vector pos) {
        movementEmergency.setPlannedPosition(pos);
        super.move(pos);
    }

    @Override
    protected void plan() {
        plans.stream().map(Supplier::get).filter(result -> result != PlanResult.EMPTY).max(Comparator.comparingDouble(PlanResult::getRating)).ifPresent(PlanResult::act);
    }

    private List<Vector> findBlocks(Clipboard clipboard, Predicate<BlockData> predicate) {
        List<Vector> blocks = new ArrayList<>();
        clipboard.getRegion().forEach(block -> {
            if(predicate.test(BukkitAdapter.adapt(clipboard.getBlock(block))))
                blocks.add(pathplanner.clipboardToSchem(block));
        });
        return blocks;
    }

    private void assignWater(List<Cannon> cannons, List<Vector> waterBlocks) {
        for(Vector water : waterBlocks) {
            cannons.stream().filter(cannon -> cannon.getTNTMinY() >= water.getBlockY()).min(Comparator.comparingDouble(c -> c.waterDistance(water))).ifPresent(cannon -> cannon.addWater(water.add(CENTER_BLOCK)));
        }
    }

    private class ReadyPlan implements Supplier<PlanResult> {
        @Override
        public PlanResult get() {
            return new PlanResult(Double.MIN_VALUE, () -> {
                setReady();
                plans.remove(this);
            });
        }
    }

    @Setter
    private class MovementEmergency implements Supplier<PlanResult> {
        private Vector plannedPosition;

        @Override
        public PlanResult get() {
            if(plannedPosition == null)
                return PlanResult.EMPTY;

            Vector position = getPosition();
            if(position.getY() >= plannedPosition.getY())
                return PlanResult.EMPTY;

            if(pathplanner.isLadder(plannedPosition) && getEntity().getVelocity().getY() >= -0.23)
                return PlanResult.EMPTY;

            pathplanner.removePosition(plannedPosition); //obviously not walkable anymore
            if(!getEntity().isOnGround()) {
                return new PlanResult(1000.0, () -> setTNT(position.subtract(new Vector(0, 1.0, 0))));
            } else {
                position.setX(position.getBlockX() + 0.5);
                position.setZ(position.getBlockZ() + 0.5);
                pathplanner.addPosition(position);
                setPlannedPosition(position);
                return PlanResult.EMPTY;
            }
        }
    }

    private class TimedInteraction implements Supplier<PlanResult> {

        private final double rating;
        private final int time;
        private final Vector vector;

        private int timeReference = 0;
        public TimedInteraction(double rating, int time, Vector vector) {
            this.rating = rating;
            this.vector = vector;
            this.time = time;
        }

        @Override
        public PlanResult get() {
            if(!FightState.ingame())
                timeReference = getEntity().getTicksLived();

            int timeRemaining = time - (getEntity().getTicksLived() - timeReference);
            return pathplanner.inRangeAndTime(rating, timeRemaining, vector, () -> new PlanResult(rating, () -> {
                interact(vector);
                plans.remove(this);
            }));
        }
    }

    private class Cannon implements Supplier<PlanResult> {
        private final List<Vector> water = new ArrayList<>();
        private final Vector activator;
        private final Map<Vector, Boolean> tnt = new HashMap<>();
        private final int minY;
        private int freeAt;
        private int lastCannonCheck = -1;

        public Cannon(Vector activator, int... tntpos) {
            this.activator = activator;

            for(int i = 0; i < tntpos.length; i+=3) {
                tnt.put(new Vector(tntpos[i], tntpos[i+1], tntpos[i+2]).add(CENTER_BLOCK), false);
            }

            minY = tnt.keySet().stream().min(Comparator.comparingInt(Vector::getBlockY)).orElse(new Vector()).getBlockY();
        }

        public int getTNTMinY() {
            return minY;
        }

        public void addWater(Vector vector) {
            water.add(vector);
        }

        public double waterDistance(Vector vector) {
            return tnt.keySet().stream().mapToDouble(t -> t.distance(vector)).min().orElse(Double.MAX_VALUE);
        }

        @Override
        public PlanResult get() {
            //TODO smarter ratings
            if(getEntity().getTicksLived() < freeAt || water.isEmpty())
                return PlanResult.EMPTY;

            if(lastCannonCheck < freeAt) {
                return new PlanResult(80.0, () -> {
                    Vector w = water.get(random.nextInt(water.size()));
                    BlockData data = getBlockData(w);
                    if(data.getMaterial() == Material.WATER || (data instanceof Waterlogged && ((Waterlogged)data).isWaterlogged()))
                        lastCannonCheck = freeAt;
                    else
                        water.remove(w);
                });
            }

            return tnt.entrySet().stream().filter(entry -> !entry.getValue()).map(entry -> pathplanner.inRangeAndTime(90.0, FightState.infight() ? 0 : 20*Config.PreFightDuration/AI.MOVEMENT_DELAY, entry.getKey(), () -> new PlanResult(100.0, () -> {
                setTNT(entry.getKey());
                entry.setValue(true);

                if(activator == null && tnt.values().stream().allMatch(b -> b))
                    fired();
            }))).max(Comparator.comparingDouble(PlanResult::getRating)).orElseGet(() -> {
                if(activator == null)
                    return PlanResult.EMPTY;

                return pathplanner.inRange(110.0, activator, () -> new PlanResult(120.0, () -> {
                    interact(activator);
                    fired();
                }));
            });
        }

        private void fired() {
            freeAt = getEntity().getTicksLived() + 80;
            for(Map.Entry<Vector, Boolean> entry : tnt.entrySet())
                entry.setValue(false);
        }
    }
}
