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
package de.steamwar.bausystem.features.tpslimit;

import com.destroystokyo.paper.event.server.ServerTickEndEvent;
import de.steamwar.bausystem.mixin.RegionTickFreezeHook;
import de.steamwar.bausystem.region.Point;
import de.steamwar.bausystem.region.Region;
import de.steamwar.bausystem.utils.TickManager;
import de.steamwar.linkage.Linked;
import de.steamwar.linkage.api.Disable;
import de.steamwar.linkage.api.Enable;
import it.unimi.dsi.fastutil.objects.ObjectLinkedOpenCustomHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.ticks.LevelChunkTicks;
import net.minecraft.world.ticks.LevelTicks;
import net.minecraft.world.ticks.ScheduledTick;
import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.craftbukkit.entity.CraftEntity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.world.EntitiesUnloadEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Freezes the ticks of single regions: entities (except players), scheduled block and fluid ticks (redstone,
 * observers, ...), block events (pistons) and block entities (moving pistons, hoppers, ...). A frozen region can step
 * ticks while the rest of the server runs on.
 * <p>
 * Scheduled ticks of a frozen region are taken out of the world with the time left until they trigger and scheduled
 * again when the region runs, so the region keeps its timing. Frozen entities keep their position; their velocity and
 * gravity are stored and replaced by none, so clients don't move them either.
 */
@Linked
public class RegionTickFreeze extends RegionTickFreezeHook implements Enable, Disable, Listener {

    private final Map<Region, FrozenRegion> regions = new HashMap<>();
    private final Map<Entity, FrozenEntity> frozenEntities = new HashMap<>();
    private ServerLevel level;

    @Override
    public void enable() {
        level = ((CraftWorld) Bukkit.getWorlds().get(0)).getHandle();
        RegionTickFreezeHook.hook = this;
    }

    @Override
    public void disable() {
        new ArrayList<>(regions.keySet()).forEach(this::unfreeze);
        frozenEntities.forEach((entity, frozen) -> frozen.resume(entity));
        frozenEntities.clear();
        RegionTickFreezeHook.hook = null;
    }

    public boolean isFrozen(Region region) {
        return regions.containsKey(region);
    }

    /** Freezes the region or lets it run again, returns whether it is frozen now */
    public boolean toggle(Region region) {
        if (isFrozen(region)) {
            unfreeze(region);
            return false;
        }

        FrozenRegion frozen = new FrozenRegion(region);
        regions.put(region, frozen);
        frozen.halt();
        return true;
    }

    /** Lets a frozen region run for the given number of ticks, returns false if the region is not frozen */
    public boolean step(Region region, int ticks) {
        FrozenRegion frozen = regions.get(region);
        if (frozen == null) return false;

        boolean halted = frozen.isHalted();
        frozen.steps = ticks;
        if (halted) frozen.release();
        return true;
    }

    private void unfreeze(Region region) {
        FrozenRegion frozen = regions.remove(region);
        if (frozen.isHalted()) frozen.release();
    }

    @EventHandler
    public void onTickEnd(ServerTickEndEvent event) {
        if (!frozenEntities.isEmpty()) frozenEntities.keySet().removeIf(Entity::isRemoved);
        if (!TickManager.impl.isGameRunning()) return;

        for (FrozenRegion frozen : regions.values()) {
            if (frozen.isHalted()) continue;

            frozen.steps--;
            if (frozen.isHalted()) frozen.halt();
        }
    }

    // Unloaded entities get saved, so they must not be saved without their velocity and gravity
    @EventHandler
    public void onEntitiesUnload(EntitiesUnloadEvent event) {
        if (frozenEntities.isEmpty()) return;

        event.getEntities().forEach(bukkitEntity -> {
            Entity entity = ((CraftEntity) bukkitEntity).getHandle();
            FrozenEntity frozen = frozenEntities.remove(entity);
            if (frozen != null) frozen.resume(entity);
        });
    }

    @Override
    public boolean isFrozen(Level level, BlockPos pos) {
        return !regions.isEmpty() && level == this.level && haltedRegionAt(pos) != null;
    }

    @Override
    public boolean isEntityFrozen(Entity entity) {
        // Like vanilla: players and what they ride keep running
        boolean frozen = isFrozen(entity.level(), entity.blockPosition()) && !(entity instanceof Player) && entity.countPlayerPassengers() == 0;
        if (frozen) {
            frozenEntities.computeIfAbsent(entity, FrozenEntity::stop);
        } else if (!frozenEntities.isEmpty()) {
            FrozenEntity stopped = frozenEntities.remove(entity);
            if (stopped != null) stopped.resume(entity);
        }
        return frozen;
    }

    @Override
    public boolean holdTick(LevelTicks<?> ticks, ScheduledTick<?> tick) {
        if (regions.isEmpty() || !isLevelTicks(ticks)) return false;

        FrozenRegion frozen = haltedRegionAt(tick.pos());
        if (frozen == null) return false;

        frozen.hold(ticks, tick);
        return true;
    }

    @Override
    public boolean isTickHeld(LevelTicks<?> ticks, BlockPos pos, Object type) {
        if (regions.isEmpty() || !isLevelTicks(ticks)) return false;

        FrozenRegion frozen = haltedRegionAt(pos);
        return frozen != null && frozen.heldTicks(ticks).contains(ScheduledTick.probe(type, pos));
    }

    private boolean isLevelTicks(LevelTicks<?> ticks) {
        return ticks == level.getBlockTicks() || ticks == level.getFluidTicks();
    }

    private FrozenRegion haltedRegionAt(BlockPos pos) {
        for (FrozenRegion frozen : regions.values()) {
            if (frozen.isHalted() && frozen.box.isInside(pos)) return frozen;
        }
        return null;
    }

    private class FrozenRegion {

        private final BoundingBox box;
        /** Held back block and fluid ticks, their trigger tick is relative to the tick they got held back */
        private final Map<LevelTicks<?>, Set<ScheduledTick<?>>> heldTicks = new HashMap<>();
        /** Ticks left to step, the region is halted at 0 */
        private int steps = 0;

        private FrozenRegion(Region region) {
            Point min = region.getArea().getMinPoint(false);
            Point max = region.getArea().getMaxPoint(false);
            box = new BoundingBox(min.getX(), min.getY(), min.getZ(), max.getX(), max.getY(), max.getZ());
        }

        private boolean isHalted() {
            return steps == 0;
        }

        private Set<ScheduledTick<?>> heldTicks(LevelTicks<?> ticks) {
            return heldTicks.computeIfAbsent(ticks, t -> new ObjectLinkedOpenCustomHashSet<>(ScheduledTick.UNIQUE_TICK_HASH));
        }

        private void hold(LevelTicks<?> ticks, ScheduledTick<?> tick) {
            heldTicks(ticks).add(new ScheduledTick<>(tick.type(), tick.pos(), tick.triggerTick() - level.getGameTime(), tick.priority(), tick.subTickOrder()));
        }

        /** Takes the scheduled ticks of the region out of the world */
        private void halt() {
            halt(level.getBlockTicks());
            halt(level.getFluidTicks());
        }

        private <T> void halt(LevelTicks<T> ticks) {
            List<ScheduledTick<T>> scheduled = new ArrayList<>();
            for (int chunkX = SectionPos.blockToSectionCoord(box.minX()); chunkX <= SectionPos.blockToSectionCoord(box.maxX()); chunkX++) {
                for (int chunkZ = SectionPos.blockToSectionCoord(box.minZ()); chunkZ <= SectionPos.blockToSectionCoord(box.maxZ()); chunkZ++) {
                    LevelChunkTicks<T> container = ticks.allContainers.get(ChunkPos.asLong(chunkX, chunkZ));
                    if (container != null) container.getAll().filter(tick -> box.isInside(tick.pos())).forEach(scheduled::add);
                }
            }
            ticks.clearArea(box);
            scheduled.forEach(tick -> hold(ticks, tick));
        }

        /** Schedules the held back ticks again */
        private void release() {
            heldTicks.forEach(this::release);
            heldTicks.clear();
        }

        @SuppressWarnings("unchecked")
        private <T> void release(LevelTicks<T> ticks, Set<ScheduledTick<?>> held) {
            long gameTime = level.getGameTime();
            for (ScheduledTick<?> tick : held) {
                ticks.schedule(new ScheduledTick<>((T) tick.type(), tick.pos(), gameTime + tick.triggerTick(), tick.priority(), tick.subTickOrder()));
            }
        }
    }

    private record FrozenEntity(Vec3 velocity, boolean noGravity) {

        private static FrozenEntity stop(Entity entity) {
            FrozenEntity frozen = new FrozenEntity(entity.getDeltaMovement(), entity.isNoGravity());
            entity.setDeltaMovement(Vec3.ZERO);
            entity.setNoGravity(true);
            entity.hurtMarked = true;
            return frozen;
        }

        /** Restores velocity and gravity, keeping what got added (e.g. by explosions) while frozen */
        private void resume(Entity entity) {
            entity.setDeltaMovement(velocity.add(entity.getDeltaMovement()));
            entity.setNoGravity(noGravity);
            entity.hurtMarked = true;
        }
    }
}
