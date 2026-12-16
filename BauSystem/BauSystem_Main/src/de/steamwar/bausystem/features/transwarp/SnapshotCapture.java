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

import io.papermc.paper.configuration.WorldConfiguration;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Interaction;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.SmallFireball;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockEventData;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RedstoneTorchBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.ComparatorBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.ticks.LevelChunkTicks;
import net.minecraft.world.ticks.ScheduledTick;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/** Reads the tick state of a region from Paper, on the main thread between two ticks */
final class SnapshotCapture {

    /** Block entities sent as containers (BauSystem/TRANSWARP.md, "Block entities") */
    static final Set<BlockEntityType<?>> CONTAINERS = Set.of(BlockEntityType.CHEST, BlockEntityType.TRAPPED_CHEST,
            BlockEntityType.BARREL, BlockEntityType.SHULKER_BOX, BlockEntityType.HOPPER, BlockEntityType.DISPENSER,
            BlockEntityType.DROPPER, BlockEntityType.JUKEBOX);

    private final ServerLevel level;
    private final BoundingBox box;
    private final Map<BlockState, Integer> paletteIndex = new IdentityHashMap<>();
    private final List<String> palette = new ArrayList<>();
    private final ComponentJson components;

    private SnapshotCapture(ServerLevel level, BoundingBox box) {
        this.level = level;
        this.box = box;
        this.components = new ComponentJson(level.registryAccess());
    }

    /** A reason not to submit the region, as a message key with parameters */
    record Refusal(String message, Object... params) {
    }

    static boolean isSimulated(Entity entity) {
        EntityType<?> type = entity.getType();
        return type == EntityType.ITEM || type == EntityType.FALLING_BLOCK || type == EntityType.TNT || type == EntityType.SMALL_FIREBALL;
    }

    static boolean isTransferred(BlockEntity blockEntity) {
        return blockEntity instanceof PistonMovingBlockEntity || blockEntity instanceof ComparatorBlockEntity || CONTAINERS.contains(blockEntity.getType());
    }

    /** Entities whose position is in the box, in the order of ServerLevel.entityTickList */
    static List<Entity> entitiesIn(ServerLevel level, BoundingBox box) {
        List<Entity> entities = new ArrayList<>();
        level.entityTickList.forEach(entity -> {
            if (!entity.isRemoved() && contains(box, entity.position())) entities.add(entity);
        });
        return entities;
    }

    static boolean contains(BoundingBox box, Vec3 pos) {
        return pos.x >= box.minX() && pos.x < box.maxX() + 1
                && pos.y >= box.minY() && pos.y < box.maxY() + 1
                && pos.z >= box.minZ() && pos.z < box.maxZ() + 1;
    }

    static List<LevelChunk> chunksIn(ServerLevel level, BoundingBox box) {
        List<LevelChunk> chunks = new ArrayList<>();
        for (int chunkX = box.minX() >> 4; chunkX <= box.maxX() >> 4; chunkX++) {
            for (int chunkZ = box.minZ() >> 4; chunkZ <= box.maxZ() >> 4; chunkZ++) {
                chunks.add(level.getChunk(chunkX, chunkZ));
            }
        }
        return chunks;
    }

    /** Null if the region can be submitted */
    static Refusal refusal(ServerLevel level, BoundingBox box) {
        if (level.paperConfig().misc.redstoneImplementation != WorldConfiguration.Misc.RedstoneImplementation.EIGENCRAFT) {
            return new Refusal("TRANSWARP_REFUSED_REDSTONE");
        }
        for (Entity entity : entitiesIn(level, box)) {
            if (entity instanceof Player || entity instanceof Display || entity instanceof Marker || entity instanceof Interaction) continue;
            if (!isSimulated(entity)) return new Refusal("TRANSWARP_REFUSED_ENTITY", EntityType.getKey(entity.getType()).getPath());
            if (entity instanceof PrimedTnt tnt && tnt.isIncendiary) return new Refusal("TRANSWARP_REFUSED_INCENDIARY");
        }
        for (LevelChunk chunk : chunksIn(level, box)) {
            for (BlockEntity blockEntity : chunk.getBlockEntities().values()) {
                if (blockEntity.getType() == BlockEntityType.DAYLIGHT_DETECTOR && box.isInside(blockEntity.getBlockPos())) {
                    return new Refusal("TRANSWARP_REFUSED_DAYLIGHT_DETECTOR");
                }
            }
        }
        return null;
    }

    static Snapshot capture(ServerLevel level, BoundingBox box) {
        return new SnapshotCapture(level, box).capture();
    }

    private Snapshot capture() {
        List<LevelChunk> chunks = chunksIn(level, box);
        int[] blocks = blocks();
        List<Snapshot.BlockEntity> blockEntities = blockEntities(chunks);
        List<Snapshot.Tick> blockTicks = new ArrayList<>();
        List<Snapshot.Tick> fluidTicks = new ArrayList<>();
        for (LevelChunk chunk : chunks) {
            addTicks(blockTicks, (LevelChunkTicks<Block>) chunk.getBlockTicks(), block -> BuiltInRegistries.BLOCK.getKey(block).toString());
            addTicks(fluidTicks, (LevelChunkTicks<Fluid>) chunk.getFluidTicks(), fluid -> BuiltInRegistries.FLUID.getKey(fluid).toString());
        }

        List<Snapshot.BlockEvent> blockEvents = new ArrayList<>();
        for (BlockEventData event : level.blockEvents) {
            if (!box.isInside(event.pos())) continue;
            blockEvents.add(new Snapshot.BlockEvent(event.pos(), BuiltInRegistries.BLOCK.getKey(event.block()).toString(), event.paramA(), event.paramB()));
        }
        List<Snapshot.TorchToggle> torchToggles = new ArrayList<>();
        if (level.redstoneUpdateInfos != null) {
            for (RedstoneTorchBlock.Toggle toggle : level.redstoneUpdateInfos) {
                if (box.isInside(toggle.pos)) torchToggles.add(new Snapshot.TorchToggle(toggle.pos, toggle.when));
            }
        }

        List<Snapshot.Entity> entities = new ArrayList<>();
        for (Entity entity : entitiesIn(level, box)) {
            if (isSimulated(entity)) entities.add(entity(entity));
        }

        GameRules rules = level.getGameRules();
        return new Snapshot(new BlockPos(box.minX(), box.minY(), box.minZ()), box.getXSpan(), box.getYSpan(), box.getZSpan(),
                level.getGameTime(), MinecraftServer.currentTick, level.subTickCount, Entity.ENTITY_COUNTER.get() + 1,
                rules.getBoolean(GameRules.RULE_DOBLOCKDROPS), rules.getBoolean(GameRules.RULE_WATER_SOURCE_CONVERSION),
                rules.getBoolean(GameRules.RULE_LAVA_SOURCE_CONVERSION), level.getServer().getMaxChainedNeighborUpdates(),
                palette, blocks, blockEntities, blockTicks, fluidTicks, blockEvents, torchToggles, entities);
    }

    private int state(BlockState state) {
        return paletteIndex.computeIfAbsent(state, s -> {
            palette.add(BlockStateParser.serialize(s));
            return palette.size() - 1;
        });
    }

    private int[] blocks() {
        int sizeX = box.getXSpan();
        int sizeZ = box.getZSpan();
        int[] blocks = new int[sizeX * box.getYSpan() * sizeZ];
        int chunksX = (box.maxX() >> 4) - (box.minX() >> 4) + 1;
        int chunksZ = (box.maxZ() >> 4) - (box.minZ() >> 4) + 1;
        LevelChunk[] chunks = new LevelChunk[chunksX * chunksZ];
        int i = 0;
        for (int y = box.minY(); y <= box.maxY(); y++) {
            for (int z = box.minZ(); z <= box.maxZ(); z++) {
                for (int x = box.minX(); x <= box.maxX(); x++) {
                    int chunkIndex = ((x >> 4) - (box.minX() >> 4)) * chunksZ + (z >> 4) - (box.minZ() >> 4);
                    LevelChunk chunk = chunks[chunkIndex];
                    if (chunk == null) {
                        chunk = level.getChunk(x >> 4, z >> 4);
                        chunks[chunkIndex] = chunk;
                    }
                    blocks[i++] = state(chunk.getBlockState(x, y, z));
                }
            }
        }
        return blocks;
    }

    /** First the ticking ones in the order of Level.blockEntityTickers, then the others */
    private List<Snapshot.BlockEntity> blockEntities(List<LevelChunk> chunks) {
        List<Snapshot.BlockEntity> blockEntities = new ArrayList<>();
        Set<BlockPos> done = new HashSet<>();
        for (TickingBlockEntity ticker : level.blockEntityTickers) {
            if (ticker.isRemoved() || !box.isInside(ticker.getPos())) continue;
            BlockEntity blockEntity = level.getChunkAt(ticker.getPos()).getBlockEntities().get(ticker.getPos());
            if (blockEntity != null && isTransferred(blockEntity) && done.add(blockEntity.getBlockPos())) {
                blockEntities.add(blockEntity(blockEntity));
            }
        }
        for (LevelChunk chunk : chunks) {
            for (BlockEntity blockEntity : chunk.getBlockEntities().values()) {
                if (!box.isInside(blockEntity.getBlockPos()) || !isTransferred(blockEntity)) continue;
                if (done.add(blockEntity.getBlockPos())) blockEntities.add(blockEntity(blockEntity));
            }
        }
        return blockEntities;
    }

    private Snapshot.BlockEntity blockEntity(BlockEntity blockEntity) {
        BlockPos pos = blockEntity.getBlockPos().immutable();
        if (blockEntity instanceof PistonMovingBlockEntity piston) {
            // The fields, not the NBT: saveAdditional writes progressO as the progress
            return new Snapshot.MovingPiston(pos, state(piston.getMovedState()), piston.getDirection().get3DDataValue(),
                    piston.isExtending(), piston.isSourcePiston(), piston.progress, piston.progressO, piston.lastTicked);
        }
        if (blockEntity instanceof ComparatorBlockEntity comparator) {
            return new Snapshot.Comparator(pos, comparator.getOutputSignal());
        }
        Container container = (Container) blockEntity;
        List<Snapshot.Item> slots = new ArrayList<>(container.getContainerSize());
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            slots.add(item(container.getItem(slot)));
        }
        if (blockEntity instanceof HopperBlockEntity hopper) {
            return new Snapshot.Container(pos, slots, hopper.cooldownTime, hopper.tickedGameTime);
        }
        return new Snapshot.Container(pos, slots, -1, 0);
    }

    private Snapshot.Item item(ItemStack stack) {
        if (stack.isEmpty()) return Snapshot.Item.EMPTY;
        return new Snapshot.Item(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(), stack.getCount(), components.encode(stack.getComponentsPatch()));
    }

    private <T> void addTicks(List<Snapshot.Tick> ticks, LevelChunkTicks<T> container, Function<T, String> id) {
        container.getAll().forEach(tick -> {
            if (box.isInside(tick.pos())) ticks.add(tick(tick, id));
        });
    }

    private static <T> Snapshot.Tick tick(ScheduledTick<T> tick, Function<T, String> id) {
        return new Snapshot.Tick(tick.pos(), id.apply(tick.type()), tick.triggerTick(), tick.priority().getValue(), tick.subTickOrder());
    }

    private Snapshot.Entity entity(Entity entity) {
        int flags = 0;
        if (entity.onGround()) flags |= Snapshot.ON_GROUND;
        if (entity.horizontalCollision) flags |= Snapshot.HORIZONTAL_COLLISION;
        if (entity.verticalCollision) flags |= Snapshot.VERTICAL_COLLISION;
        if (entity.verticalCollisionBelow) flags |= Snapshot.VERTICAL_COLLISION_BELOW;
        if (entity.onGroundNoBlocks) flags |= Snapshot.ON_GROUND_NO_BLOCKS;
        if (entity.noPhysics) flags |= Snapshot.NO_PHYSICS;
        if (entity.firstTick) flags |= Snapshot.FIRST_TICK;
        if (entity.wasTouchingWater) flags |= Snapshot.WAS_TOUCHING_WATER;

        List<Snapshot.Movement> movements = new ArrayList<>(entity.movementThisTick.size());
        for (Entity.Movement movement : entity.movementThisTick) {
            movements.add(new Snapshot.Movement(movement.from(), movement.to(), movement.axisIndependant()));
        }

        AABB bb = entity.getBoundingBox();
        double[] pistonDeltas = entity.pistonDeltas;
        return new Snapshot.Entity(entity.getId(), entity.position(), new Vec3(entity.xo, entity.yo, entity.zo),
                entity.getDeltaMovement(), bb.minX, bb.minY, bb.minZ, bb.maxX, bb.maxY, bb.maxZ, entity.fallDistance,
                entity.fluidHeight.getDouble(FluidTags.WATER), entity.fluidHeight.getDouble(FluidTags.LAVA),
                entity.tickCount, entity.getRemainingFireTicks(), flags, entity.isTemporarilyActive,
                entity.mainSupportingBlockPos.map(BlockPos::immutable).orElse(null), entity.activatedTick,
                entity.activatedImmunityTick, movements, entity.stuckSpeedMultiplier,
                new Vec3(pistonDeltas[0], pistonDeltas[1], pistonDeltas[2]), entity.pistonDeltasGameTime, kind(entity));
    }

    private Snapshot.EntityKind kind(Entity entity) {
        return switch (entity) {
            case ItemEntity item -> new Snapshot.ItemEntity(item(item.getItem()), item.age, item.pickupDelay, item.health, item.despawnRate);
            case FallingBlockEntity fallingBlock -> new Snapshot.FallingBlock(state(fallingBlock.getBlockState()), fallingBlock.time,
                    fallingBlock.dropItem, fallingBlock.cancelDrop, fallingBlock.hurtEntities, fallingBlock.fallDamagePerDistance,
                    fallingBlock.fallDamageMax, fallingBlock.getStartPos());
            case PrimedTnt tnt -> new Snapshot.PrimedTnt(tnt.getFuse(), tnt.explosionPower);
            case SmallFireball fireball -> new Snapshot.SmallFireball(fireball.accelerationPower);
            default -> throw new IllegalArgumentException("Not a simulated entity: " + entity);
        };
    }
}
