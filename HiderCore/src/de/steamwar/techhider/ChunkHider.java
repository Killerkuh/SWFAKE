/*
 *   This file is a part of the SteamWar software.
 *
 *   Copyright (C) 2025 SteamWar.de-Serverteam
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

package de.steamwar.techhider;

import de.steamwar.core.ProtocolUtils;
import de.steamwar.techhider.AccessPrivilegeProvider.ForPlayer;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.util.Mth;
import net.minecraft.util.SimpleBitStorage;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.Bukkit;
import org.bukkit.World;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

public class ChunkHider {
    private final int SECTION_SPAN_SIZE = 16;
    private final byte BIT_PER_BLOCK_INDIRECTION_LIMIT = 8;
    private final byte BIT_PER_BIOME_INDIRECTION_LIMIT = 3;

    private final int BLOCKS_PER_SECTION = 4096;
    // Bits per block of the global palette, the client derives them from the size of the registry
    private static final int GLOBAL_BITS_PER_BLOCK = Mth.ceillog2(Block.BLOCK_STATE_REGISTRY.size());
    private final int BIOMES_PER_SECTION = 64;

    private final int worldMinHeight;
    private final int worldMaxHeight;

    public ChunkHider() {
        World world = Bukkit.getWorlds().getFirst();
        worldMinHeight = world.getMinHeight();
        worldMaxHeight = world.getMaxHeight();
    }

    private int getLongsRequiredToEncodeEntries(int bitsPerEntry, int entryCount) {
        int entriesPerLong = Long.SIZE / bitsPerEntry;
        int dataLengthAsLongCount = (entryCount + entriesPerLong - 1) / entriesPerLong;

        return dataLengthAsLongCount;
    }

    private long[] readSectionDataFromBuffer(ByteBuf dataSource, short bitsPerEntry, int entryCount) {
        int dataLengthAsLongCount = getLongsRequiredToEncodeEntries(bitsPerEntry, entryCount);
        long[] dataArray = new long[dataLengthAsLongCount];

        for (int i = 0; i < dataLengthAsLongCount; i++) {
            dataArray[i] = dataSource.readLong();
        }

        return dataArray;
    }

    public ClientboundLevelChunkWithLightPacket processLevelChunkWithLightPacket(ForPlayer access, ClientboundLevelChunkWithLightPacket packet) {
        int chunkX = packet.x();
        int chunkZ = packet.z();
        ClientboundLevelChunkPacketData chunkData = packet.chunkData();

        ByteBuf in = Unpooled.wrappedBuffer(chunkData.getReadBuffer());
        ByteBuf out = Unpooled.buffer(in.readableBytes() + 64);

        for (int yOffset = worldMinHeight; yOffset < worldMaxHeight; yOffset += SECTION_SPAN_SIZE) {
            short blockCount = in.readShort();
            // Since 26.1 the sections count the blocks with fluids as well
            short fluidCount = in.readShort();

            byte bitsPerBlock = in.readByte();

            if (bitsPerBlock == 0) {
                int sectionBlockId = ProtocolUtils.readVarInt(in);

                int[] blockData = new int[BLOCKS_PER_SECTION];
                Arrays.fill(blockData, sectionBlockId);
                int[] obfuscatedBlockData = obfuscateBlockDataArray(access, chunkX, chunkZ, yOffset, blockData);

                if (Arrays.equals(blockData, obfuscatedBlockData)) {
                    out.writeShort(blockCount);
                    out.writeShort(fluidCount);
                    out.writeByte(bitsPerBlock);
                    ProtocolUtils.writeVarInt(out, sectionBlockId);
                } else {
                    writeDirectSection(out, obfuscatedBlockData);
                }
            } else if (bitsPerBlock <= BIT_PER_BLOCK_INDIRECTION_LIMIT) {
                int palletLength = ProtocolUtils.readVarInt(in);
                int[] pallet = ProtocolUtils.readVarIntArray(in, palletLength);

                long[] rawData = readSectionDataFromBuffer(in, bitsPerBlock, BLOCKS_PER_SECTION);
                SimpleBitStorage data = new SimpleBitStorage(bitsPerBlock, BLOCKS_PER_SECTION, rawData);

                int[] resolvedData = new int[BLOCKS_PER_SECTION];
                for (int i = 0; i < BLOCKS_PER_SECTION; i++) {
                    int palletReference = data.get(i);
                    resolvedData[i] = pallet[palletReference];
                }

                int[] obfuscatedBlockData = obfuscateBlockDataArray(access, chunkX, chunkZ, yOffset, resolvedData);

                writeDirectSection(out, obfuscatedBlockData);
                /*
                Int2IntMap blockIdToPalletIndex = new Int2IntOpenHashMap();
                IntArrayList newPallet = new IntArrayList();

                for(int blockId : obfuscatedData) {
                    if(!blockIdToPalletIndex.containsKey(blockId)) {
                        newPallet.add(blockId);
                        blockIdToPalletIndex.put(blockId, newPallet.size());
                    }
                }

                byte newBitsPerBlock = (byte) getUnsignedBitLength(newPallet.size());
                int[] newPalletRaw = newPallet.toArray(new int[newPallet.size()]);

                SimpleBitStorage reEncodedData = new SimpleBitStorage(bitsPerBlock, BLOCKS_PER_SECTION, new long[rawData.length]);
                for(int i = 0; i < obfuscatedData.length; i++) {
                    int blockId = obfuscatedData[i];
                    int palletReference = blockIdToPalletIndex.get(blockId);

                    reEncodedData.set(i, palletReference);
                }

                out.writeShort(blockCount);
                out.writeByte(newBitsPerBlock);
                ProtocolUtils.writeVarInt(out, palletLength);
                ProtocolUtils.writeVarIntArray(out, newPalletRaw);
                for(long rawDataSegment : reEncodedData.getRaw()) {
                    out.writeLong(rawDataSegment);
                }*/

            } else {
                long[] rawData = readSectionDataFromBuffer(in, bitsPerBlock, BLOCKS_PER_SECTION);

                int[] blockData = resolveDirectBlockDataArray(rawData, bitsPerBlock);

                int[] obfuscatedBlockData = obfuscateBlockDataArray(access, chunkX, chunkZ, yOffset, blockData);

                writeDirectSection(out, obfuscatedBlockData);
            }

            copyOverSectionBiomeData(in, out);
        }

        if (in.readableBytes() != 0) {
            return null;
        }

        byte[] data = new byte[out.readableBytes()];
        out.readBytes(data);

        List<ClientboundLevelChunkPacketData.BlockEntityInfo> blockEntities = chunkData.blockEntitiesData;
        List<ClientboundLevelChunkPacketData.BlockEntityInfo> filteredBlockEntities = filterBlockEntities(access, blockEntities, chunkX, chunkZ);

        return buildNewChunkPacket(packet, data, filteredBlockEntities);

    }

    private int[] obfuscateBlockDataArray(ForPlayer access, int chunkX, int chunkZ, int yOffset, int[] blockDataArray) {
        int[] obfuscatedData = new int[BLOCKS_PER_SECTION];
        for (int sectionY = 0; sectionY < SECTION_SPAN_SIZE; sectionY++) {
            for (int sectionZ = 0; sectionZ < SECTION_SPAN_SIZE; sectionZ++) {
                for (int sectionX = 0; sectionX < SECTION_SPAN_SIZE; sectionX++) {
                    int blockDataIndex = (((sectionY * SECTION_SPAN_SIZE) + sectionZ) * SECTION_SPAN_SIZE) + sectionX;

                    int worldX = sectionX + (SECTION_SPAN_SIZE * chunkX);
                    int worldY = sectionY + yOffset;
                    int worldZ = sectionZ + (SECTION_SPAN_SIZE * chunkZ);

                    int blockId = blockDataArray[blockDataIndex];
                    BlockState blockState = Block.BLOCK_STATE_REGISTRY.byId(blockId);
                    Block block = blockState.getBlock();


                    if (access.canAccessPosition(worldX, worldY, worldZ) && access.canAccessBlock(worldX, worldY, worldZ, block) && access.canAccessBlockState(worldX, worldY, worldZ, blockState)) {
                        obfuscatedData[blockDataIndex] = blockId;
                    } else {
                        obfuscatedData[blockDataIndex] = Block.getId(access.getObfuscation(worldX, worldY, worldZ));
                    }
                }
            }
        }

        return obfuscatedData;
    }

    /**
     * Writes the block states of a section with the global palette. The client skips sections without non-air blocks
     * and handles fluids by the counts, so they are counted again for the obfuscated blocks.
     */
    private void writeDirectSection(ByteBuf out, int[] blockDataArray) {
        int nonAirBlocks = 0;
        int fluidBlocks = 0;
        for (int blockId : blockDataArray) {
            BlockState blockState = Block.BLOCK_STATE_REGISTRY.byId(blockId);
            if (!blockState.isAir()) nonAirBlocks++;
            if (!blockState.getFluidState().isEmpty()) fluidBlocks++;
        }

        out.writeShort(nonAirBlocks);
        out.writeShort(fluidBlocks);
        out.writeByte(GLOBAL_BITS_PER_BLOCK);
        for (long rawDataSegment : encodeDirectBlockDataArray(blockDataArray)) {
            out.writeLong(rawDataSegment);
        }
    }

    private int[] resolveDirectBlockDataArray(long[] rawDataArray, byte bitsPerBlock) {
        SimpleBitStorage data = new SimpleBitStorage(bitsPerBlock, BLOCKS_PER_SECTION, rawDataArray);

        int[] resolvedData = new int[BLOCKS_PER_SECTION];
        for (int i = 0; i < BLOCKS_PER_SECTION; i++) {
            resolvedData[i] = data.get(i);
        }

        return resolvedData;
    }

    private long[] encodeDirectBlockDataArray(int[] blockDataArray) {
        int longsRequiredToEncodeData = getLongsRequiredToEncodeEntries(GLOBAL_BITS_PER_BLOCK, blockDataArray.length);

        SimpleBitStorage reEncodedData = new SimpleBitStorage(GLOBAL_BITS_PER_BLOCK, BLOCKS_PER_SECTION, new long[longsRequiredToEncodeData]);
        for (int i = 0; i < blockDataArray.length; i++) {
            int blockId = blockDataArray[i];

            reEncodedData.set(i, blockId);
        }

        return reEncodedData.getRaw();
    }

    private ClientboundLevelChunkWithLightPacket buildNewChunkPacket(ClientboundLevelChunkWithLightPacket originalPacket, byte[] newBlockDataBuffer, List<ClientboundLevelChunkPacketData.BlockEntityInfo> newBlockEntities) {
        // Copy constructor generated by ClientboundLevelChunkPacketDataMixin
        ClientboundLevelChunkPacketData clonedPacketChunkData = new ClientboundLevelChunkPacketData(originalPacket.chunkData());

        clonedPacketChunkData.buffer = newBlockDataBuffer;
        clonedPacketChunkData.blockEntitiesData = newBlockEntities;

        return new ClientboundLevelChunkWithLightPacket(originalPacket.x(), originalPacket.z(), clonedPacketChunkData, originalPacket.lightData());
    }

    private List<ClientboundLevelChunkPacketData.BlockEntityInfo> filterBlockEntities(ForPlayer access, List<ClientboundLevelChunkPacketData.BlockEntityInfo> blockEntities, int chunkX, int chunkZ) {
        int fourBitBitmask = 0b0000_1111;

        List<ClientboundLevelChunkPacketData.BlockEntityInfo> filtered = new ArrayList<>(blockEntities.size());
        for (ClientboundLevelChunkPacketData.BlockEntityInfo blockEntityInfo : blockEntities) {
            BlockEntityType<?> type = blockEntityInfo.type;
            int packedXZ = blockEntityInfo.packedXZ;

            int localX = (packedXZ >> 4) & fourBitBitmask;
            int localZ = packedXZ & fourBitBitmask;

            int worldX = (chunkX * SECTION_SPAN_SIZE) + localX;
            int worldZ = (chunkZ * SECTION_SPAN_SIZE) + localZ;

            int worldY = blockEntityInfo.y;

            // A hidden position is obfuscated as a whole
            if (!access.canAccessPosition(worldX, worldY, worldZ)) continue;

            if (access.canAccessBlockEntity(worldX, worldY, worldZ, type)) {
                filtered.add(blockEntityInfo);
            } else {
                // Without its block entity, the client would not render blocks like shulker boxes, so only their data is hidden
                filtered.add(new ClientboundLevelChunkPacketData.BlockEntityInfo((byte) packedXZ, (short) worldY, type, Optional.empty()));
            }
        }
        return filtered;
    }

    private void copyOverSectionBiomeData(ByteBuf oldData, ByteBuf newData) {
        short bitsPerBiome = oldData.readByte();
        newData.writeByte(bitsPerBiome);
        if (bitsPerBiome == 0) {
            int sectionBiomeId = ProtocolUtils.readVarInt(oldData);
            ProtocolUtils.writeVarInt(newData, sectionBiomeId);
        } else if (bitsPerBiome <= BIT_PER_BIOME_INDIRECTION_LIMIT) {
            int palletLength = ProtocolUtils.readVarInt(oldData);
            ProtocolUtils.writeVarInt(newData, palletLength);

            for (int i = 0; i < palletLength; i++) {
                int palletEntry = ProtocolUtils.readVarInt(oldData);
                ProtocolUtils.writeVarInt(newData, palletEntry);
            }

            long[] rawData = readSectionDataFromBuffer(oldData, bitsPerBiome, BIOMES_PER_SECTION);
            for (long rawDataSegment : rawData) {
                newData.writeLong(rawDataSegment);
            }
        } else {
            long[] rawData = readSectionDataFromBuffer(oldData, bitsPerBiome, BIOMES_PER_SECTION);
            for (long rawDataSegment : rawData) {
                newData.writeLong(rawDataSegment);
            }
        }
    }
}
