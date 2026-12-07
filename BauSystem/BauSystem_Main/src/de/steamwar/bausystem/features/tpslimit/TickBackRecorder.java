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
import com.destroystokyo.paper.event.server.ServerTickStartEvent;
import de.steamwar.bausystem.BauSystem;
import de.steamwar.bausystem.mixin.BlockChangeListener;
import de.steamwar.bausystem.region.Point;
import de.steamwar.bausystem.region.Region;
import de.steamwar.bausystem.utils.TickManager;
import de.steamwar.bausystem.utils.bossbar.BauSystemBossbar;
import de.steamwar.bausystem.utils.bossbar.BossBarService;
import de.steamwar.core.CRIUSleepEvent;
import de.steamwar.linkage.Linked;
import de.steamwar.linkage.api.Disable;
import de.steamwar.linkage.api.Enable;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.ticks.LevelChunkTicks;
import net.minecraft.world.ticks.LevelTicks;
import net.minecraft.world.ticks.ScheduledTick;
import org.bukkit.Bukkit;
import org.bukkit.boss.BarColor;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityRemoveEvent;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Records every game tick of each region, so {@code /tick back} can rewind it and the game continues from there:
 * block changes (with block entities, moving pistons and comparator outputs), TNT and falling blocks, and scheduled
 * block and fluid ticks. Block changes between ticks (players, commands) are not recorded.
 */
@Linked
public class TickBackRecorder implements Listener, Enable, Disable, BlockChangeListener {

    /** Ticks a region can be rewound */
    private static final int MAX_TICKS = 600;
    /** Block changes kept per region, the oldest ticks are dropped above it */
    private static final int MAX_CHANGES = 1_000_000;
    /** Restores blocks without updating neighbours, dropping items or running placement logic */
    private static final int RESTORE_FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_SKIP_ALL_SIDEEFFECTS;

    private static final String BOSSBAR_KEY = "TickBack";

    private static final Map<Region, RegionRecording> recordings = new HashMap<>();
    /** Regions rewound since the game last ran, with the ticks they could be rewound at the first rewind */
    private static final Map<Region, Integer> rewoundRegions = new HashMap<>();

    private final ServerLevel level = ((CraftWorld) Bukkit.getWorlds().get(0)).getHandle();
    /** Whether the current tick is recorded: the game runs and the tick has started */
    private boolean inRecordedTick = false;

    /** Forgets the recorded ticks of the region, e.g. after a paste the recording does not know about */
    public static void clear(Region region) {
        RegionRecording recording = recordings.get(region);
        if (recording != null) {
            recording.clear();
        }
        hideBossbar(region);
    }

    @Override
    public void enable() {
        BlockChangeListener.Holder.listener = this;
    }

    @Override
    public void disable() {
        BlockChangeListener.Holder.listener = null;
        recordings.clear();
        new ArrayList<>(rewoundRegions.keySet()).forEach(TickBackRecorder::hideBossbar);
    }

    @EventHandler
    public void onCRIUSleep(CRIUSleepEvent event) {
        recordings.values().forEach(RegionRecording::clear);
        new ArrayList<>(rewoundRegions.keySet()).forEach(TickBackRecorder::hideBossbar);
    }

    // After other plugins' tick start actions (e.g. the simulator): they belong to the state a rewind restores
    @EventHandler(priority = EventPriority.MONITOR)
    public void onTickStart(ServerTickStartEvent event) {
        if (!TickManager.impl.willGameRunThisTick()) return;
        // The game runs again (step, rate, warp …), the rewind is over
        new ArrayList<>(rewoundRegions.keySet()).forEach(TickBackRecorder::hideBossbar);

        Region.getRegions().forEach(region -> recordings.computeIfAbsent(region, RegionRecording::new).startTick(level.getGameTime()));

        for (Entity entity : level.getAllEntities()) {
            EntitySnapshot snapshot;
            if (entity instanceof PrimedTnt tnt) {
                snapshot = new TntSnapshot(tnt.position(), tnt.getDeltaMovement(), tnt.onGround(), tnt.getFuse(), tnt.getBlockState(), tnt.explosionPower);
            } else if (entity instanceof FallingBlockEntity fallingBlock) {
                snapshot = FallingBlockSnapshot.of(fallingBlock);
            } else {
                continue;
            }

            RegionRecording recording = recordingAt(entity.blockPosition());
            if (recording != null) {
                recording.current.entities.add(snapshot);
            }
        }

        for (RegionRecording recording : recordings.values()) {
            recording.snapshotScheduledTicks(level);
        }
        inRecordedTick = true;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onTickEnd(ServerTickEndEvent event) {
        if (!inRecordedTick) return;
        inRecordedTick = false;
        recordings.values().forEach(RegionRecording::finishTick);
    }

    @Override
    public void beforeChange(ServerLevel level, BlockPos pos, BlockState state, BlockEntity blockEntity) {
        if (!inRecordedTick || level != this.level) return;

        RegionRecording recording = recordingAt(pos);
        if (recording == null || recording.current == null) return;
        recording.current.record(pos, state, blockEntity == null ? null : blockEntity.saveWithFullMetadata(level.registryAccess()));
    }

    /**
     * Restores the region to the start of the tick the given number of ticks ago, at most as far as recorded.
     *
     * @return the number of ticks rewound
     */
    public int rewind(Region region, int ticks) {
        RegionRecording recording = recordings.get(region);
        if (recording == null) return 0;

        int count = Math.min(ticks, recording.ticks.size());
        if (count == 0) return 0;
        int rewindable = rewoundRegions.computeIfAbsent(region, r -> recording.ticks.size());

        // A rewind during a tick (e.g. from a script) must not record its own changes
        boolean wasRecording = inRecordedTick;
        inRecordedTick = false;
        try {
            recording.current = null;
            TickEntry target = null;
            for (int i = 0; i < count; i++) {
                target = recording.ticks.pollLast();
                recording.changes -= target.changes.size();
                target.undo(level);
            }
            recording.restoreEntities(level, target);
            recording.restoreScheduledTicks(level, target);
        } finally {
            inRecordedTick = wasRecording;
        }
        showBossbar(region, recording.ticks.size(), rewindable);
        return count;
    }

    private static void showBossbar(Region region, int remaining, int rewindable) {
        for (Player player : Bukkit.getOnlinePlayers()) {
            BauSystemBossbar bossbar = BossBarService.instance.get(player, region, BOSSBAR_KEY);
            bossbar.setColor(BarColor.PURPLE);
            bossbar.setTitle(BauSystem.MESSAGE.parse("TICK_BACK_BOSSBAR", player, remaining, rewindable));
            bossbar.setProgress(remaining / (double) rewindable);
        }
    }

    private static void hideBossbar(Region region) {
        if (rewoundRegions.remove(region) == null) return;
        Bukkit.getOnlinePlayers().forEach(player -> BossBarService.instance.remove(player, region, BOSSBAR_KEY));
    }

    private RegionRecording recordingAt(BlockPos pos) {
        for (RegionRecording recording : recordings.values()) {
            if (recording.contains(pos)) return recording;
        }
        return null;
    }

    private static final class RegionRecording {

        private final Deque<TickEntry> ticks = new ArrayDeque<>();
        private final Point min;
        private final Point max;
        /** Block changes of all ticks */
        private int changes = 0;
        /** Tick currently recorded, null outside of ticks */
        private TickEntry current;

        private RegionRecording(Region region) {
            // Same bounds as Region.getRegion
            this.min = region.getArea().getMinPoint(false);
            this.max = region.getArea().getMaxPoint(false);
        }

        private boolean contains(BlockPos pos) {
            return pos.getX() >= min.getX() && pos.getX() <= max.getX()
                    && pos.getY() >= min.getY() && pos.getY() <= max.getY()
                    && pos.getZ() >= min.getZ() && pos.getZ() <= max.getZ();
        }

        private void startTick(long gameTime) {
            current = new TickEntry(gameTime);
            ticks.addLast(current);
        }

        private void finishTick() {
            if (current == null) return;
            current.recorded = null;
            changes += current.changes.size();
            current = null;

            while (ticks.size() > MAX_TICKS || (changes > MAX_CHANGES && ticks.size() > 1)) {
                changes -= ticks.pollFirst().changes.size();
            }
        }

        private void clear() {
            ticks.clear();
            changes = 0;
            current = null;
        }

        private void snapshotScheduledTicks(ServerLevel level) {
            if (current == null) return;
            for (int chunkX = min.getX() >> 4; chunkX <= max.getX() >> 4; chunkX++) {
                for (int chunkZ = min.getZ() >> 4; chunkZ <= max.getZ() >> 4; chunkZ++) {
                    LevelChunk chunk = level.getChunkIfLoaded(chunkX, chunkZ);
                    if (chunk == null) continue;
                    addScheduledTicks((LevelChunkTicks<Block>) chunk.getBlockTicks(), current.blockTicks);
                    addScheduledTicks((LevelChunkTicks<Fluid>) chunk.getFluidTicks(), current.fluidTicks);
                }
            }
        }

        private <T> void addScheduledTicks(LevelChunkTicks<T> chunkTicks, List<ScheduledTick<T>> target) {
            if (chunkTicks.count() == 0) return;
            chunkTicks.getAll().filter(tick -> contains(tick.pos())).forEach(target::add);
        }

        private void restoreEntities(ServerLevel level, TickEntry target) {
            List<Entity> toRemove = new ArrayList<>();
            for (Entity entity : level.getAllEntities()) {
                if ((entity instanceof PrimedTnt || entity instanceof FallingBlockEntity) && contains(entity.blockPosition())) {
                    toRemove.add(entity);
                }
            }
            toRemove.forEach(entity -> entity.discard(EntityRemoveEvent.Cause.PLUGIN));

            // Spawned in the recorded order, which is the order they tick in
            target.entities.forEach(snapshot -> snapshot.spawn(level));
        }

        private void restoreScheduledTicks(ServerLevel level, TickEntry target) {
            BoundingBox box = new BoundingBox(min.getX(), min.getY(), min.getZ(), max.getX(), max.getY(), max.getZ());
            level.getBlockTicks().clearArea(box);
            level.getFluidTicks().clearArea(box);
            reschedule(level, level.getBlockTicks(), target.blockTicks, target.gameTime);
            reschedule(level, level.getFluidTicks(), target.fluidTicks, target.gameTime);
        }

        private <T> void reschedule(ServerLevel level, LevelTicks<T> levelTicks, List<ScheduledTick<T>> scheduledTicks, long recordedGameTime) {
            // The game time does not go back, the ticks keep their delay and order
            long offset = level.getGameTime() - recordedGameTime;
            scheduledTicks.stream()
                    .sorted(ScheduledTick.DRAIN_ORDER)
                    .forEach(tick -> levelTicks.schedule(new ScheduledTick<>(tick.type(), tick.pos(), tick.triggerTick() + offset, tick.priority(), level.nextSubTickCount())));
        }
    }

    private static final class TickEntry {

        /** Game time at the start of the tick */
        private final long gameTime;
        private final List<EntitySnapshot> entities = new ArrayList<>();
        private final List<ScheduledTick<Block>> blockTicks = new ArrayList<>();
        private final List<ScheduledTick<Fluid>> fluidTicks = new ArrayList<>();
        /** First change of each position in this tick, i.e. its state at the start of the tick */
        private final List<BlockChange> changes = new ArrayList<>();
        /** Positions in {@link #changes}, only while the tick is recorded */
        private LongSet recorded = new LongOpenHashSet();

        private TickEntry(long gameTime) {
            this.gameTime = gameTime;
        }

        private void record(BlockPos pos, BlockState state, CompoundTag blockEntity) {
            if (recorded.add(pos.asLong())) {
                changes.add(new BlockChange(pos.asLong(), state, blockEntity));
            }
        }

        private void undo(ServerLevel level) {
            for (int i = changes.size() - 1; i >= 0; i--) {
                BlockChange change = changes.get(i);
                BlockPos pos = BlockPos.of(change.pos());
                level.setBlock(pos, change.state(), RESTORE_FLAGS);
                if (change.blockEntity() == null) continue;

                BlockEntity blockEntity = BlockEntity.loadStatic(pos, change.state(), change.blockEntity(), level.registryAccess());
                if (blockEntity != null) {
                    level.setBlockEntity(blockEntity);
                }
            }
        }
    }

    private record BlockChange(long pos, BlockState state, CompoundTag blockEntity) {
    }

    private interface EntitySnapshot {

        void spawn(ServerLevel level);
    }

    private record TntSnapshot(Vec3 position, Vec3 motion, boolean onGround, int fuse, BlockState blockState, float explosionPower) implements EntitySnapshot {

        @Override
        public void spawn(ServerLevel level) {
            PrimedTnt tnt = new PrimedTnt(EntityType.TNT, level);
            tnt.snapTo(position);
            tnt.setDeltaMovement(motion);
            tnt.setOnGround(onGround);
            tnt.setFuse(fuse);
            tnt.setBlockState(blockState);
            tnt.explosionPower = explosionPower;
            level.addFreshEntity(tnt, CreatureSpawnEvent.SpawnReason.CUSTOM);
        }
    }

    private record FallingBlockSnapshot(Vec3 position, Vec3 motion, boolean onGround, BlockState blockState, CompoundTag blockData, BlockPos startPos,
                                        int time, boolean dropItem, boolean cancelDrop, boolean hurtEntities, int fallDamageMax, float fallDamagePerDistance) implements EntitySnapshot {

        private static FallingBlockSnapshot of(FallingBlockEntity entity) {
            return new FallingBlockSnapshot(entity.position(), entity.getDeltaMovement(), entity.onGround(), entity.blockState,
                    entity.blockData == null ? null : entity.blockData.copy(), entity.getStartPos(), entity.time, entity.dropItem,
                    entity.cancelDrop, entity.hurtEntities, entity.fallDamageMax, entity.fallDamagePerDistance);
        }

        @Override
        public void spawn(ServerLevel level) {
            FallingBlockEntity entity = new FallingBlockEntity(EntityType.FALLING_BLOCK, level);
            entity.snapTo(position);
            entity.setDeltaMovement(motion);
            entity.setOnGround(onGround);
            entity.blockState = blockState;
            entity.blockData = blockData == null ? null : blockData.copy();
            entity.setStartPos(startPos);
            entity.time = time;
            entity.dropItem = dropItem;
            entity.cancelDrop = cancelDrop;
            entity.hurtEntities = hurtEntities;
            entity.fallDamageMax = fallDamageMax;
            entity.fallDamagePerDistance = fallDamagePerDistance;
            level.addFreshEntity(entity, CreatureSpawnEvent.SpawnReason.CUSTOM);
        }
    }
}
