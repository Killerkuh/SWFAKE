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

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/** The tick state of one region in the binary format of TRANSWARP.md, as plain data */
record Snapshot(BlockPos min, int sizeX, int sizeY, int sizeZ, long gameTime, int serverTick, long subTickCount,
                int nextEntityId, boolean doTileDrops, boolean waterSourceConversion, boolean lavaSourceConversion,
                int maxChainedNeighborUpdates, List<String> palette, int[] blocks, List<BlockEntity> blockEntities,
                List<Tick> blockTicks, List<Tick> fluidTicks, List<BlockEvent> blockEvents,
                List<TorchToggle> torchToggles, List<Entity> entities) {

    private static final int MAGIC = 0x54525750; // "TRWP"
    private static final int VERSION = 1;

    /** Index into {@link #blocks}: x fastest, then z, then y */
    int index(int x, int y, int z) {
        return (y * sizeZ + z) * sizeX + x;
    }

    sealed interface BlockEntity {

        BlockPos pos();
    }

    record MovingPiston(BlockPos pos, int movedState, int direction, boolean extending, boolean isSourcePiston,
                        float progress, float progressO, long lastTicked) implements BlockEntity {
    }

    record Comparator(BlockPos pos, int output) implements BlockEntity {
    }

    record Container(BlockPos pos, List<Item> slots, int cooldownTime, long tickedGameTime) implements BlockEntity {
    }

    /** An item stack, id is "" for an empty one, components is the component patch as JSON or "" */
    record Item(String id, int count, String components) {

        static final Item EMPTY = new Item("", 0, "");
    }

    record Tick(BlockPos pos, String type, long triggerTick, int priority, long subTickOrder) {
    }

    record BlockEvent(BlockPos pos, String block, int paramA, int paramB) {
    }

    record TorchToggle(BlockPos pos, long when) {
    }

    record Movement(Vec3 from, Vec3 to, boolean axisIndependent) {
    }

    // Flag bits of Entity.flags
    static final int ON_GROUND = 1;
    static final int HORIZONTAL_COLLISION = 1 << 1;
    static final int VERTICAL_COLLISION = 1 << 2;
    static final int VERTICAL_COLLISION_BELOW = 1 << 3;
    static final int ON_GROUND_NO_BLOCKS = 1 << 4;
    static final int NO_PHYSICS = 1 << 5;
    static final int FIRST_TICK = 1 << 6;
    static final int WAS_TOUCHING_WATER = 1 << 7;

    /** supportingBlock is null if there is none */
    record Entity(int id, Vec3 pos, Vec3 oldPos, Vec3 delta, double minX, double minY, double minZ, double maxX,
                  double maxY, double maxZ, double fallDistance, double waterHeight, double lavaHeight, int tickCount,
                  int remainingFireTicks, int flags, boolean temporarilyActive, BlockPos supportingBlock,
                  long activatedTick, long activatedImmunityTick, List<Movement> movements,
                  Vec3 stuckSpeedMultiplier, Vec3 pistonDeltas, long pistonDeltasGameTime, EntityKind kind) {

        boolean flag(int bit) {
            return (flags & bit) != 0;
        }
    }

    sealed interface EntityKind {

        int type();
    }

    record ItemEntity(Item item, int age, int pickupDelay, int health, int despawnRate) implements EntityKind {

        @Override
        public int type() {
            return 0;
        }
    }

    record FallingBlock(int state, int time, boolean dropItem, boolean cancelDrop, boolean hurtEntities,
                        float fallDamagePerDistance, int fallDamageMax, BlockPos startPos) implements EntityKind {

        @Override
        public int type() {
            return 1;
        }
    }

    record PrimedTnt(int fuse, float explosionPower) implements EntityKind {

        @Override
        public int type() {
            return 2;
        }
    }

    record SmallFireball(double accelerationPower) implements EntityKind {

        @Override
        public int type() {
            return 3;
        }
    }

    void write(DataOutputStream out) throws IOException {
        out.writeInt(MAGIC);
        out.writeShort(VERSION);
        writePos(out, min);
        out.writeInt(sizeX);
        out.writeInt(sizeY);
        out.writeInt(sizeZ);
        out.writeLong(gameTime);
        out.writeInt(serverTick);
        out.writeLong(subTickCount);
        out.writeInt(nextEntityId);
        out.writeBoolean(doTileDrops);
        out.writeBoolean(waterSourceConversion);
        out.writeBoolean(lavaSourceConversion);
        out.writeInt(maxChainedNeighborUpdates);
        writeList(out, palette, Snapshot::writeString);
        writeBlocks(out);
        writeList(out, blockEntities, Snapshot::writeBlockEntity);
        writeList(out, blockTicks, Snapshot::writeTick);
        writeList(out, fluidTicks, Snapshot::writeTick);
        writeList(out, blockEvents, (o, event) -> {
            writePos(o, event.pos());
            writeString(o, event.block());
            o.writeInt(event.paramA());
            o.writeInt(event.paramB());
        });
        writeList(out, torchToggles, (o, toggle) -> {
            writePos(o, toggle.pos());
            o.writeLong(toggle.when());
        });
        writeList(out, entities, Snapshot::writeEntity);
    }

    private void writeBlocks(DataOutputStream out) throws IOException {
        int runs = 0;
        for (int i = 0; i < blocks.length; i++) {
            if (i == 0 || blocks[i] != blocks[i - 1]) runs++;
        }
        out.writeInt(runs);
        int start = 0;
        for (int i = 1; i <= blocks.length; i++) {
            if (i == blocks.length || blocks[i] != blocks[start]) {
                out.writeInt(blocks[start]);
                out.writeInt(i - start);
                start = i;
            }
        }
    }

    private static void writeBlockEntity(DataOutputStream out, BlockEntity blockEntity) throws IOException {
        switch (blockEntity) {
            case MovingPiston piston -> {
                out.writeByte(0);
                writePos(out, piston.pos());
                out.writeInt(piston.movedState());
                out.writeByte(piston.direction());
                out.writeBoolean(piston.extending());
                out.writeBoolean(piston.isSourcePiston());
                out.writeFloat(piston.progress());
                out.writeFloat(piston.progressO());
                out.writeLong(piston.lastTicked());
            }
            case Comparator comparator -> {
                out.writeByte(1);
                writePos(out, comparator.pos());
                out.writeInt(comparator.output());
            }
            case Container container -> {
                out.writeByte(2);
                writePos(out, container.pos());
                writeList(out, container.slots(), Snapshot::writeItem);
                out.writeInt(container.cooldownTime());
                out.writeLong(container.tickedGameTime());
            }
        }
    }

    private static void writeTick(DataOutputStream out, Tick tick) throws IOException {
        writePos(out, tick.pos());
        writeString(out, tick.type());
        out.writeLong(tick.triggerTick());
        out.writeByte(tick.priority());
        out.writeLong(tick.subTickOrder());
    }

    private static void writeEntity(DataOutputStream out, Entity entity) throws IOException {
        out.writeByte(entity.kind().type());
        out.writeInt(entity.id());
        writeVec(out, entity.pos());
        writeVec(out, entity.oldPos());
        writeVec(out, entity.delta());
        out.writeDouble(entity.minX());
        out.writeDouble(entity.minY());
        out.writeDouble(entity.minZ());
        out.writeDouble(entity.maxX());
        out.writeDouble(entity.maxY());
        out.writeDouble(entity.maxZ());
        out.writeDouble(entity.fallDistance());
        out.writeDouble(entity.waterHeight());
        out.writeDouble(entity.lavaHeight());
        out.writeInt(entity.tickCount());
        out.writeInt(entity.remainingFireTicks());
        out.writeByte(entity.flags());
        out.writeBoolean(entity.temporarilyActive());
        out.writeBoolean(entity.supportingBlock() != null);
        if (entity.supportingBlock() != null) writePos(out, entity.supportingBlock());
        out.writeLong(entity.activatedTick());
        out.writeLong(entity.activatedImmunityTick());
        writeList(out, entity.movements(), (o, movement) -> {
            writeVec(o, movement.from());
            writeVec(o, movement.to());
            o.writeBoolean(movement.axisIndependent());
        });
        writeVec(out, entity.stuckSpeedMultiplier());
        writeVec(out, entity.pistonDeltas());
        out.writeLong(entity.pistonDeltasGameTime());
        switch (entity.kind()) {
            case ItemEntity item -> {
                writeItem(out, item.item());
                out.writeInt(item.age());
                out.writeInt(item.pickupDelay());
                out.writeInt(item.health());
                out.writeInt(item.despawnRate());
            }
            case FallingBlock fallingBlock -> {
                out.writeInt(fallingBlock.state());
                out.writeInt(fallingBlock.time());
                out.writeBoolean(fallingBlock.dropItem());
                out.writeBoolean(fallingBlock.cancelDrop());
                out.writeBoolean(fallingBlock.hurtEntities());
                out.writeFloat(fallingBlock.fallDamagePerDistance());
                out.writeInt(fallingBlock.fallDamageMax());
                writePos(out, fallingBlock.startPos());
            }
            case PrimedTnt tnt -> {
                out.writeInt(tnt.fuse());
                out.writeFloat(tnt.explosionPower());
            }
            case SmallFireball fireball -> out.writeDouble(fireball.accelerationPower());
        }
    }

    private static void writeItem(DataOutputStream out, Item item) throws IOException {
        writeString(out, item.id());
        out.writeInt(item.count());
        writeString(out, item.components());
    }

    static void writeString(DataOutputStream out, String string) throws IOException {
        byte[] bytes = string.getBytes(StandardCharsets.UTF_8);
        out.writeInt(bytes.length);
        out.write(bytes);
    }

    static void writeUuid(DataOutputStream out, UUID uuid) throws IOException {
        out.writeLong(uuid.getMostSignificantBits());
        out.writeLong(uuid.getLeastSignificantBits());
    }

    private static void writePos(DataOutputStream out, BlockPos pos) throws IOException {
        out.writeInt(pos.getX());
        out.writeInt(pos.getY());
        out.writeInt(pos.getZ());
    }

    private static void writeVec(DataOutputStream out, Vec3 vec) throws IOException {
        out.writeDouble(vec.x);
        out.writeDouble(vec.y);
        out.writeDouble(vec.z);
    }

    private static <T> void writeList(DataOutputStream out, List<T> list, Writer<T> writer) throws IOException {
        out.writeInt(list.size());
        for (T element : list) {
            writer.write(out, element);
        }
    }

    static Snapshot read(DataInputStream in) throws IOException {
        if (in.readInt() != MAGIC) throw new IOException("Not a transwarp snapshot");
        int version = in.readUnsignedShort();
        if (version != VERSION) throw new IOException("Unsupported snapshot version " + version);
        BlockPos min = readPos(in);
        int sizeX = in.readInt();
        int sizeY = in.readInt();
        int sizeZ = in.readInt();
        long gameTime = in.readLong();
        int serverTick = in.readInt();
        long subTickCount = in.readLong();
        int nextEntityId = in.readInt();
        boolean doTileDrops = in.readBoolean();
        boolean waterSourceConversion = in.readBoolean();
        boolean lavaSourceConversion = in.readBoolean();
        int maxChainedNeighborUpdates = in.readInt();
        List<String> palette = readList(in, Snapshot::readString);
        int[] blocks = readBlocks(in, Math.multiplyExact(Math.multiplyExact(sizeX, sizeY), sizeZ));
        return new Snapshot(min, sizeX, sizeY, sizeZ, gameTime, serverTick, subTickCount, nextEntityId, doTileDrops,
                waterSourceConversion, lavaSourceConversion, maxChainedNeighborUpdates, palette, blocks,
                readList(in, Snapshot::readBlockEntity),
                readList(in, Snapshot::readTick),
                readList(in, Snapshot::readTick),
                readList(in, i -> new BlockEvent(readPos(i), readString(i), i.readInt(), i.readInt())),
                readList(in, i -> new TorchToggle(readPos(i), i.readLong())),
                readList(in, Snapshot::readEntity));
    }

    private static int[] readBlocks(DataInputStream in, int volume) throws IOException {
        int[] blocks = new int[volume];
        int runs = in.readInt();
        int filled = 0;
        for (int run = 0; run < runs; run++) {
            int state = in.readInt();
            int length = in.readInt();
            if (length < 0 || length > volume - filled) throw new IOException("Block runs exceed the region");
            Arrays.fill(blocks, filled, filled + length, state);
            filled += length;
        }
        if (filled != volume) throw new IOException("Block runs do not cover the region");
        return blocks;
    }

    private static BlockEntity readBlockEntity(DataInputStream in) throws IOException {
        int kind = in.readUnsignedByte();
        BlockPos pos = readPos(in);
        return switch (kind) {
            case 0 -> new MovingPiston(pos, in.readInt(), in.readUnsignedByte(), in.readBoolean(), in.readBoolean(), in.readFloat(), in.readFloat(), in.readLong());
            case 1 -> new Comparator(pos, in.readInt());
            case 2 -> new Container(pos, readList(in, Snapshot::readItem), in.readInt(), in.readLong());
            default -> throw new IOException("Unknown block entity kind " + kind);
        };
    }

    private static Tick readTick(DataInputStream in) throws IOException {
        return new Tick(readPos(in), readString(in), in.readLong(), in.readByte(), in.readLong());
    }

    private static Entity readEntity(DataInputStream in) throws IOException {
        int type = in.readUnsignedByte();
        int id = in.readInt();
        Vec3 pos = readVec(in);
        Vec3 oldPos = readVec(in);
        Vec3 delta = readVec(in);
        double minX = in.readDouble();
        double minY = in.readDouble();
        double minZ = in.readDouble();
        double maxX = in.readDouble();
        double maxY = in.readDouble();
        double maxZ = in.readDouble();
        double fallDistance = in.readDouble();
        double waterHeight = in.readDouble();
        double lavaHeight = in.readDouble();
        int tickCount = in.readInt();
        int remainingFireTicks = in.readInt();
        int flags = in.readUnsignedByte();
        boolean temporarilyActive = in.readBoolean();
        BlockPos supportingBlock = in.readBoolean() ? readPos(in) : null;
        long activatedTick = in.readLong();
        long activatedImmunityTick = in.readLong();
        List<Movement> movements = readList(in, i -> new Movement(readVec(i), readVec(i), i.readBoolean()));
        Vec3 stuckSpeedMultiplier = readVec(in);
        Vec3 pistonDeltas = readVec(in);
        long pistonDeltasGameTime = in.readLong();
        EntityKind kind = switch (type) {
            case 0 -> new ItemEntity(readItem(in), in.readInt(), in.readInt(), in.readInt(), in.readInt());
            case 1 -> new FallingBlock(in.readInt(), in.readInt(), in.readBoolean(), in.readBoolean(), in.readBoolean(), in.readFloat(), in.readInt(), readPos(in));
            case 2 -> new PrimedTnt(in.readInt(), in.readFloat());
            case 3 -> new SmallFireball(in.readDouble());
            default -> throw new IOException("Unknown entity type " + type);
        };
        return new Entity(id, pos, oldPos, delta, minX, minY, minZ, maxX, maxY, maxZ, fallDistance, waterHeight,
                lavaHeight, tickCount, remainingFireTicks, flags, temporarilyActive, supportingBlock, activatedTick,
                activatedImmunityTick, movements, stuckSpeedMultiplier, pistonDeltas, pistonDeltasGameTime, kind);
    }

    private static Item readItem(DataInputStream in) throws IOException {
        return new Item(readString(in), in.readInt(), readString(in));
    }

    static String readString(DataInputStream in) throws IOException {
        int length = in.readInt();
        if (length < 0) throw new IOException("Negative string length");
        return new String(in.readNBytes(length), StandardCharsets.UTF_8);
    }

    static UUID readUuid(DataInputStream in) throws IOException {
        return new UUID(in.readLong(), in.readLong());
    }

    private static BlockPos readPos(DataInputStream in) throws IOException {
        return new BlockPos(in.readInt(), in.readInt(), in.readInt());
    }

    private static Vec3 readVec(DataInputStream in) throws IOException {
        return new Vec3(in.readDouble(), in.readDouble(), in.readDouble());
    }

    private static <T> List<T> readList(DataInputStream in, Reader<T> reader) throws IOException {
        int size = in.readInt();
        if (size < 0) throw new IOException("Negative list length");
        List<T> list = new ArrayList<>(Math.min(size, 1024));
        for (int i = 0; i < size; i++) {
            list.add(reader.read(in));
        }
        return list;
    }

    @FunctionalInterface
    private interface Writer<T> {

        void write(DataOutputStream out, T value) throws IOException;
    }

    @FunctionalInterface
    private interface Reader<T> {

        T read(DataInputStream in) throws IOException;
    }
}
