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

package de.steamwar.bausystem.features.transwarp;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.projectile.SmallFireball;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RedstoneTorchBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ComparatorBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.entity.JukeboxBlockEntity;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.ticks.ScheduledTick;
import net.minecraft.world.ticks.TickPriority;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityRemoveEvent;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Replaces the tick state of a region with a result, on the main thread between two ticks
 * (BauSystem/TRANSWARP.md, "Loading a result").
 */
final class SnapshotLoader {

    private static final int BLOCK_FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_SKIP_ALL_SIDEEFFECTS;

    private final ServerLevel level;
    private final BoundingBox box;
    private final Snapshot result;
    private final ComponentJson components;
    private final long gameShift;
    private final long serverShift;
    private BlockState[] palette;

    private SnapshotLoader(ServerLevel level, BoundingBox box, Snapshot result) {
        this.level = level;
        this.box = box;
        this.result = result;
        this.components = new ComponentJson(level.registryAccess());
        this.gameShift = level.getGameTime() - result.gameTime();
        this.serverShift = MinecraftServer.currentTick - result.serverTick();
    }

    /** Throws IllegalArgumentException before changing anything if the result does not fit the region or the server */
    static void load(ServerLevel level, BoundingBox box, Snapshot result) {
        new SnapshotLoader(level, box, result).load();
    }

    private record PendingTick(boolean fluid, Object type, BlockPos pos, long triggerTick, TickPriority priority, long subTickOrder) {
    }

    private record PendingBlockEvent(BlockPos pos, Block block, int paramA, int paramB) {
    }

    private void load() {
        if (!result.min().equals(new BlockPos(box.minX(), box.minY(), box.minZ())) || result.sizeX() != box.getXSpan()
                || result.sizeY() != box.getYSpan() || result.sizeZ() != box.getZSpan()) {
            throw new IllegalArgumentException("The result does not cover the region");
        }

        // Resolve everything first, a broken result must not leave a half loaded region
        palette = new BlockState[result.palette().size()];
        for (int i = 0; i < palette.length; i++) {
            palette[i] = parseState(result.palette().get(i));
        }
        for (int state : result.blocks()) {
            stateAt(state);
        }
        List<BlockEntity> blockEntities = new ArrayList<>(result.blockEntities().size());
        for (Snapshot.BlockEntity blockEntity : result.blockEntities()) {
            blockEntities.add(blockEntity(blockEntity));
        }
        List<PendingTick> ticks = new ArrayList<>();
        for (Snapshot.Tick tick : result.blockTicks()) {
            ticks.add(pendingTick(tick, false, BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse(tick.type()))));
        }
        for (Snapshot.Tick tick : result.fluidTicks()) {
            ticks.add(pendingTick(tick, true, BuiltInRegistries.FLUID.getOptional(ResourceLocation.parse(tick.type()))));
        }
        List<PendingBlockEvent> blockEvents = new ArrayList<>(result.blockEvents().size());
        for (Snapshot.BlockEvent event : result.blockEvents()) {
            Block block = BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse(event.block()))
                    .orElseThrow(() -> new IllegalArgumentException("Unknown block " + event.block()));
            blockEvents.add(new PendingBlockEvent(event.pos(), block, event.paramA(), event.paramB()));
        }
        List<Entity> entities = new ArrayList<>(result.entities().size());
        for (Snapshot.Entity entity : result.entities()) {
            entities.add(entity(entity));
        }

        // 1. Remove the simulated state, players and visual entities stay
        for (Entity entity : SnapshotCapture.entitiesIn(level, box)) {
            if (SnapshotCapture.isSimulated(entity)) entity.discard(EntityRemoveEvent.Cause.PLUGIN);
        }
        level.getBlockTicks().clearArea(box);
        level.getFluidTicks().clearArea(box);
        level.blockEvents.removeIf(event -> box.isInside(event.pos()));
        if (level.redstoneUpdateInfos != null) level.redstoneUpdateInfos.removeIf(toggle -> box.isInside(toggle.pos));
        List<BlockPos> removed = new ArrayList<>();
        for (LevelChunk chunk : SnapshotCapture.chunksIn(level, box)) {
            for (BlockEntity blockEntity : chunk.getBlockEntities().values()) {
                if (box.isInside(blockEntity.getBlockPos()) && SnapshotCapture.isTransferred(blockEntity)) removed.add(blockEntity.getBlockPos());
            }
        }
        removed.forEach(level::removeBlockEntity);

        // 2. Blocks without updates, onPlace or drops
        int i = 0;
        for (int y = box.minY(); y <= box.maxY(); y++) {
            for (int z = box.minZ(); z <= box.maxZ(); z++) {
                for (int x = box.minX(); x <= box.maxX(); x++) {
                    BlockState state = palette[result.blocks()[i++]];
                    if (level.getChunk(x >> 4, z >> 4).getBlockState(x, y, z) != state) {
                        level.setBlock(new BlockPos(x, y, z), state, BLOCK_FLAGS);
                    }
                }
            }
        }

        // 3. Block entities in order, so their tickers are appended in that order. Removing first drops the ticker
        // setBlock may have created, which would otherwise be rebound in place.
        for (BlockEntity blockEntity : blockEntities) {
            level.removeBlockEntity(blockEntity.getBlockPos());
            level.setBlockEntity(blockEntity);
        }

        // 4.-6. Shifted ticks, renumbered from Paper's subTickCount in their order
        ticks.sort(Comparator.comparingLong(PendingTick::subTickOrder));
        for (PendingTick tick : ticks) {
            long subTickOrder = level.nextSubTickCount();
            if (tick.fluid()) {
                level.getFluidTicks().schedule(new ScheduledTick<>((Fluid) tick.type(), tick.pos(), tick.triggerTick(), tick.priority(), subTickOrder));
            } else {
                level.getBlockTicks().schedule(new ScheduledTick<>((Block) tick.type(), tick.pos(), tick.triggerTick(), tick.priority(), subTickOrder));
            }
        }
        for (PendingBlockEvent event : blockEvents) {
            level.blockEvent(event.pos(), event.block(), event.paramA(), event.paramB());
        }
        if (!result.torchToggles().isEmpty() && level.redstoneUpdateInfos == null) level.redstoneUpdateInfos = new ArrayDeque<>();
        for (Snapshot.TorchToggle toggle : result.torchToggles()) {
            level.redstoneUpdateInfos.add(new RedstoneTorchBlock.Toggle(toggle.pos(), toggle.when() + gameShift));
        }

        // 7. Entities in order with fresh ids
        for (Entity entity : entities) {
            level.addFreshEntity(entity, CreatureSpawnEvent.SpawnReason.CUSTOM);
        }
    }

    private BlockState parseState(String state) {
        try {
            return BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK, state, false).blockState();
        } catch (CommandSyntaxException e) {
            throw new IllegalArgumentException("Unknown block state " + state, e);
        }
    }

    private BlockState stateAt(int index) {
        if (index < 0 || index >= palette.length) throw new IllegalArgumentException("Palette index out of range: " + index);
        return palette[index];
    }

    private BlockState stateAt(BlockPos pos) {
        if (!box.isInside(pos)) throw new IllegalArgumentException("Outside of the region: " + pos);
        return stateAt(result.blocks()[result.index(pos.getX() - box.minX(), pos.getY() - box.minY(), pos.getZ() - box.minZ())]);
    }

    private PendingTick pendingTick(Snapshot.Tick tick, boolean fluid, Optional<?> type) {
        if (type.isEmpty()) throw new IllegalArgumentException("Unknown tick type " + tick.type());
        if (!box.isInside(tick.pos())) throw new IllegalArgumentException("Tick outside of the region: " + tick.pos());
        return new PendingTick(fluid, type.get(), tick.pos(), tick.triggerTick() + gameShift, TickPriority.byValue(tick.priority()), tick.subTickOrder());
    }

    private BlockEntity blockEntity(Snapshot.BlockEntity data) {
        BlockPos pos = data.pos();
        BlockState state = stateAt(pos);
        BlockEntity blockEntity = switch (data) {
            case Snapshot.MovingPiston piston -> {
                PistonMovingBlockEntity entity = new PistonMovingBlockEntity(pos, state, stateAt(piston.movedState()),
                        Direction.from3DDataValue(piston.direction()), piston.extending(), piston.isSourcePiston());
                entity.progress = piston.progress();
                entity.progressO = piston.progressO();
                entity.lastTicked = piston.lastTicked() + gameShift;
                yield entity;
            }
            case Snapshot.Comparator comparator -> {
                ComparatorBlockEntity entity = new ComparatorBlockEntity(pos, state);
                entity.setOutputSignal(comparator.output());
                yield entity;
            }
            case Snapshot.Container container -> container(pos, state, container);
        };
        if (!blockEntity.getType().isValid(state)) throw new IllegalArgumentException("Block entity does not fit the block at " + pos);
        return blockEntity;
    }

    // Filled before it has a level: Container.setItem would update comparators through setChanged otherwise
    private BlockEntity container(BlockPos pos, BlockState state, Snapshot.Container data) {
        BlockEntity blockEntity = state.getBlock() instanceof EntityBlock block ? block.newBlockEntity(pos, state) : null;
        if (blockEntity == null || !SnapshotCapture.CONTAINERS.contains(blockEntity.getType())) {
            throw new IllegalArgumentException("No container at " + pos);
        }
        Container container = (Container) blockEntity;
        if (container.getContainerSize() != data.slots().size()) throw new IllegalArgumentException("Wrong slot count at " + pos);
        for (int slot = 0; slot < data.slots().size(); slot++) {
            ItemStack stack = item(data.slots().get(slot));
            if (blockEntity instanceof JukeboxBlockEntity jukebox) {
                jukebox.setSongItemWithoutPlaying(stack, 0);
            } else {
                container.setItem(slot, stack);
            }
        }
        if (blockEntity instanceof HopperBlockEntity hopper) {
            hopper.cooldownTime = data.cooldownTime();
            hopper.tickedGameTime = data.tickedGameTime() + gameShift;
        }
        return blockEntity;
    }

    private ItemStack item(Snapshot.Item data) {
        if (data.id().isEmpty()) return ItemStack.EMPTY;
        Item item = BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(data.id()))
                .orElseThrow(() -> new IllegalArgumentException("Unknown item " + data.id()));
        return new ItemStack(item.builtInRegistryHolder(), data.count(), components.decode(data.components()));
    }

    private Entity entity(Snapshot.Entity data) {
        Entity entity = switch (data.kind()) {
            case Snapshot.ItemEntity kind -> {
                ItemEntity item = new ItemEntity(EntityType.ITEM, level);
                item.setItem(item(kind.item()));
                item.age = kind.age();
                item.pickupDelay = kind.pickupDelay();
                item.health = kind.health();
                item.despawnRate = kind.despawnRate();
                yield item;
            }
            case Snapshot.FallingBlock kind -> {
                FallingBlockEntity fallingBlock = new FallingBlockEntity(EntityType.FALLING_BLOCK, level);
                fallingBlock.blockState = stateAt(kind.state());
                fallingBlock.time = kind.time();
                fallingBlock.dropItem = kind.dropItem();
                fallingBlock.cancelDrop = kind.cancelDrop();
                fallingBlock.hurtEntities = kind.hurtEntities();
                fallingBlock.fallDamagePerDistance = kind.fallDamagePerDistance();
                fallingBlock.fallDamageMax = kind.fallDamageMax();
                fallingBlock.setStartPos(kind.startPos());
                yield fallingBlock;
            }
            case Snapshot.PrimedTnt kind -> {
                PrimedTnt tnt = new PrimedTnt(EntityType.TNT, level);
                tnt.setFuse(kind.fuse());
                tnt.explosionPower = kind.explosionPower();
                yield tnt;
            }
            case Snapshot.SmallFireball kind -> {
                SmallFireball fireball = new SmallFireball(EntityType.SMALL_FIREBALL, level);
                fireball.accelerationPower = kind.accelerationPower();
                yield fireball;
            }
        };

        entity.setPos(data.pos());
        entity.setBoundingBox(new AABB(data.minX(), data.minY(), data.minZ(), data.maxX(), data.maxY(), data.maxZ()));
        entity.xo = entity.xOld = data.oldPos().x;
        entity.yo = entity.yOld = data.oldPos().y;
        entity.zo = entity.zOld = data.oldPos().z;
        entity.setDeltaMovement(data.delta());
        entity.fallDistance = data.fallDistance();
        entity.fluidHeight.put(FluidTags.WATER, data.waterHeight());
        entity.fluidHeight.put(FluidTags.LAVA, data.lavaHeight());
        entity.tickCount = data.tickCount();
        entity.setRemainingFireTicks(data.remainingFireTicks());
        entity.onGround = data.flag(Snapshot.ON_GROUND);
        entity.horizontalCollision = data.flag(Snapshot.HORIZONTAL_COLLISION);
        entity.verticalCollision = data.flag(Snapshot.VERTICAL_COLLISION);
        entity.verticalCollisionBelow = data.flag(Snapshot.VERTICAL_COLLISION_BELOW);
        entity.onGroundNoBlocks = data.flag(Snapshot.ON_GROUND_NO_BLOCKS);
        entity.noPhysics = data.flag(Snapshot.NO_PHYSICS);
        entity.firstTick = data.flag(Snapshot.FIRST_TICK);
        entity.wasTouchingWater = data.flag(Snapshot.WAS_TOUCHING_WATER);
        entity.isTemporarilyActive = data.temporarilyActive();
        entity.mainSupportingBlockPos = Optional.ofNullable(data.supportingBlock());
        entity.activatedTick = data.activatedTick() + serverShift;
        entity.activatedImmunityTick = data.activatedImmunityTick() + serverShift;
        entity.movementThisTick.clear();
        for (Snapshot.Movement movement : data.movements()) {
            entity.movementThisTick.add(new Entity.Movement(movement.from(), movement.to(), movement.axisIndependent()));
        }
        entity.stuckSpeedMultiplier = data.stuckSpeedMultiplier();
        entity.pistonDeltas[0] = data.pistonDeltas().x;
        entity.pistonDeltas[1] = data.pistonDeltas().y;
        entity.pistonDeltas[2] = data.pistonDeltas().z;
        entity.pistonDeltasGameTime = data.pistonDeltasGameTime() + gameShift;
        return entity;
    }
}
