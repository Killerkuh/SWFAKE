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

package de.steamwar.fightsystem.record;

import com.sk89q.worldedit.extent.clipboard.Clipboard;
import de.steamwar.core.worldedit.WorldEditWrapper;
import de.steamwar.fightsystem.Config;
import de.steamwar.fightsystem.utils.Message;
import de.steamwar.sql.SteamwarUser;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.md_5.bungee.api.ChatMessageType;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Pose;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.EntityType;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FilterInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import java.util.zip.GZIPInputStream;

public class ReplayTimeline {

    static final int KEYFRAME_INTERVAL = 200;

    private final List<ReplayTick> ticks;
    private final List<StateSnapshot> keyframes;
    private final Map<Integer, PlayerProfile> userProfiles;

    private ReplayTimeline(List<ReplayTick> ticks, List<StateSnapshot> keyframes, Map<Integer, PlayerProfile> userProfiles) {
        this.ticks = ticks;
        this.keyframes = keyframes;
        this.userProfiles = userProfiles;
    }

    public int totalTicks() {
        return ticks.size();
    }

    public ReplayTick tick(int index) {
        return ticks.get(index);
    }

    public PlayerProfile profile(int userId) {
        return userProfiles.get(userId);
    }

    public StateSnapshot reconstructState(int targetTick) {
        int clamped = Math.clamp(targetTick, 0, ticks.size() - 1);
        int kfIndex = clamped / KEYFRAME_INTERVAL;
        StateSnapshot state = keyframes.get(kfIndex).copy();
        int startTick = kfIndex * KEYFRAME_INTERVAL + 1;
        for (int t = startTick; t <= clamped; t++) {
            ticks.get(t).applyToState(state);
        }
        return state;
    }

    public int nextSubtitleTick(int afterTick) {
        for (int t = Math.max(0, afterTick + 1); t < ticks.size(); t++) {
            if (ticks.get(t).hasSubtitle()) {
                return t;
            }
        }
        return -1;
    }

    public static ReplayTimeline load(File replayFile) throws IOException {
        List<ReplayTick> ticks = new ArrayList<>();
        Map<Integer, PlayerProfile> userProfiles = new HashMap<>();

        boolean rotateZ = false;
        int arenaMinX = Config.ArenaRegion.getMinX();
        int arenaMinY = Config.BluePasteRegion.getMinY();
        int arenaMinZ = Config.ArenaRegion.getMinZ();
        boolean blueChangeRotate = false;
        boolean redChangeRotate = false;

        TickBuilder current = new TickBuilder();
        LinkedList<Integer> lastPackets = new LinkedList<>();

        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(Files.newInputStream(replayFile.toPath()), 16384), 16384))) {
            while (true) {
                int raw = in.read();
                if (raw == -1) {
                    break;
                }

                lastPackets.add(raw);
                if (lastPackets.size() > 10) {
                    lastPackets.removeFirst();
                }

                switch (raw) {
                    case 0x00 -> {
                        int entityId = in.readInt();
                        int userId = in.readInt();
                        userProfiles.computeIfAbsent(userId, ReplayTimeline::loadUserProfile);
                        current.entityEvents.add(new PlayerJoinEvent(entityId, userId));
                    }
                    case 0x01 -> {
                        int entityId = in.readInt();
                        double x = in.readDouble() - arenaMinX;
                        double locY = in.readDouble() - arenaMinY + Config.BluePasteRegion.getMinY();
                        double z = in.readDouble() - arenaMinZ;
                        if (rotateZ) {
                            x = Config.ArenaRegion.getSizeX() - x;
                            z = Config.ArenaRegion.getSizeZ() - z;
                        }
                        double locX = x + Config.ArenaRegion.getMinX();
                        double locZ = z + Config.ArenaRegion.getMinZ();
                        float pitch = in.readFloat();
                        float yaw = in.readFloat() + (rotateZ ? 180 : 0);
                        byte headYaw = (byte) ((in.readByte() + (rotateZ ? 128 : 0)) % 256);
                        current.entityEvents.add(new EntityMoveEvent(entityId, locX, locY, locZ, pitch, yaw, headYaw));
                    }
                    case 0x02 -> current.entityEvents.add(new EntityDespawnEvent(in.readInt()));
                    case 0x03 -> current.entityEvents.add(new EntitySneakEvent(in.readInt(), in.readBoolean()));
                    case 0x04 -> current.entityEvents.add(new EntityAnimationEvent(in.readInt(), in.readByte()));
                    case 0x05 -> current.entityEvents.add(new EntitySpawnEvent(in.readInt(), EntityType.TNT));
                    case 0x06 -> {
                        int entityId = in.readInt();
                        double dx = rotateZ ? -in.readDouble() : in.readDouble();
                        double dy = in.readDouble();
                        double dz = rotateZ ? -in.readDouble() : in.readDouble();
                        current.entityEvents.add(new EntityVelocityEvent(entityId, dx, dy, dz));
                    }
                    case 0x07 -> {
                        int entityId = in.readInt();
                        String itemName = in.readUTF();
                        boolean enchanted = in.readBoolean();
                        String slotName = in.readUTF();
                        ItemStack stack = parseItemStack(itemName, enchanted);
                        if (stack != null) {
                            current.entityEvents.add(new PlayerItemEvent(entityId, parseEquipmentSlot(slotName), stack));
                        }
                    }
                    case 0x08 -> current.entityEvents.add(new EntitySpawnEvent(in.readInt(), EntityType.ARROW));
                    case 0x09 -> current.entityEvents.add(new EntitySpawnEvent(in.readInt(), EntityType.FIREBALL));
                    case 0x0a -> current.entityEvents.add(new BowEvent(in.readInt(), in.readBoolean(), in.readBoolean()));
                    case 0x0b -> current.entityEvents.add(new EntityDamageEvent(in.readInt()));
                    case 0x0c -> current.entityEvents.add(new FireTickEvent(in.readInt(), in.readBoolean()));
                    case 0x20 -> {
                        rotateZ = in.readBoolean() != Config.blueNegZ();
                        arenaMinY = Byte.toUnsignedInt(in.readByte());
                        arenaMinX = in.readInt();
                        arenaMinZ = in.readInt();
                    }
                    case 0x21 -> {
                        rotateZ = in.readBoolean() != Config.blueNegZ();
                        arenaMinX = in.readInt();
                        arenaMinY = in.readInt();
                        arenaMinZ = in.readInt();
                    }
                    case 0x30 -> {
                        int x = in.readInt() - arenaMinX;
                        int y = Byte.toUnsignedInt(in.readByte()) - arenaMinY;
                        int z = in.readInt() - arenaMinZ;
                        int blockState = in.readInt();
                        if (rotateZ) {
                            x = Config.ArenaRegion.getSizeX() - x;
                            z = Config.ArenaRegion.getSizeZ() - z;
                        }
                        current.addBlock(x + Config.ArenaRegion.getMinX(), y + Config.BluePasteRegion.getMinY(), z + Config.ArenaRegion.getMinZ(), blockState);
                    }
                    case 0x31 -> {
                        double x = in.readDouble() - arenaMinX;
                        double y = in.readDouble() - arenaMinY;
                        double z = in.readDouble() - arenaMinZ;
                        String particleName = in.readUTF();
                        if (rotateZ) {
                            x = Config.ArenaRegion.getSizeX() - x;
                            z = Config.ArenaRegion.getSizeZ() - z;
                        }
                        Particle particle = parseParticle(particleName);
                        if (particle != null) {
                            current.transientEvents.add(new ParticleEvent(x + Config.ArenaRegion.getMinX(), y + Config.BluePasteRegion.getMinY(), z + Config.ArenaRegion.getMinZ(), particle));
                        }
                    }
                    case 0x32 -> {
                        int rawX = in.readInt() - arenaMinX;
                        int y = in.readInt() - arenaMinY + Config.BluePasteRegion.getMinY();
                        int rawZ = in.readInt() - arenaMinZ;
                        if (rotateZ) {
                            rawX = Config.ArenaRegion.getSizeX() - rawX;
                            rawZ = Config.ArenaRegion.getSizeZ() - rawZ;
                        }
                        int x = rawX + Config.ArenaRegion.getMinX();
                        int z = rawZ + Config.ArenaRegion.getMinZ();
                        String soundName = in.readUTF();
                        String soundCategory = in.readUTF();
                        float volume = in.readFloat();
                        float pitch = in.readFloat();
                        Sound sound = parseSound(soundName);
                        SoundCategory category = parseSoundCategory(soundCategory);
                        if (sound != null && category != null) {
                            current.transientEvents.add(new SoundEvent(x, y, z, sound, category, volume, pitch));
                        }
                    }
                    case 0x33 -> {
                        int x = Byte.toUnsignedInt(in.readByte()) + Config.ArenaRegion.getMinX();
                        int y = Byte.toUnsignedInt(in.readByte());
                        int z = Byte.toUnsignedInt(in.readByte()) + Config.ArenaRegion.getMinZ();
                        int blockState = in.readShort();
                        current.addBlock(x, y, z, blockState);
                    }
                    case 0x34 -> {
                        String soundName = in.readUTF();
                        float volume = in.readFloat();
                        float pitch = in.readFloat();
                        Sound sound = parseSound(soundName);
                        if (sound != null) {
                            current.transientEvents.add(new SoundAtPlayerEvent(sound, volume, pitch));
                        }
                    }
                    case 0x35 -> {
                        int x = Byte.toUnsignedInt(in.readByte());
                        int y = Byte.toUnsignedInt(in.readByte());
                        int z = Byte.toUnsignedInt(in.readByte());
                        int blockState = in.readShort();
                        if (rotateZ) {
                            x = Config.ArenaRegion.getSizeX() - x;
                            z = Config.ArenaRegion.getSizeZ() - z;
                        }
                        current.addBlock(x + Config.ArenaRegion.getMinX(), y + Config.BluePasteRegion.getMinY(), z + Config.ArenaRegion.getMinZ(), blockState);
                    }
                    case 0x36 -> {
                        int x = in.readInt() - arenaMinX;
                        int y = in.readShort() - arenaMinY;
                        int z = in.readInt() - arenaMinZ;
                        int blockState = in.readInt();
                        if (rotateZ) {
                            x = Config.ArenaRegion.getSizeX() - x;
                            z = Config.ArenaRegion.getSizeZ() - z;
                        }
                        current.addBlock(x + Config.ArenaRegion.getMinX(), y + Config.BluePasteRegion.getMinY(), z + Config.ArenaRegion.getMinZ(), blockState);
                    }
                    case 0xa0 -> current.transientEvents.add(new LegacySendEvent(ChatMessageType.CHAT, in.readUTF()));
                    case 0xa1 -> current.transientEvents.add(new LegacySendEvent(ChatMessageType.ACTION_BAR, in.readUTF()));
                    case 0xa2 -> current.transientEvents.add(new LegacySendEvent(ChatMessageType.SYSTEM, in.readUTF()));
                    case 0xa3 -> {
                        in.readUTF();
                        in.readInt();
                        PacketProcessor.readMessage(in);
                    }
                    case 0xa4 -> current.transientEvents.add(new ChatEvent(PacketProcessor.readMessage(in)));
                    case 0xa5 -> current.transientEvents.add(new SystemEvent(PacketProcessor.readMessage(in)));
                    case 0xb0 -> {
                        int schemId = in.readInt();
                        if (schemId != 0) {
                            current.addSchemPaste(new SchemPasteOp(true, schemId, null, blueChangeRotate));
                        }
                    }
                    case 0xb1 -> {
                        int schemId = in.readInt();
                        if (schemId != 0) {
                            current.addSchemPaste(new SchemPasteOp(false, schemId, null, redChangeRotate));
                        }
                    }
                    case 0xb2 -> current.teamsEvent = new TeamsEvent(in.readInt(), in.readInt());
                    case 0xb3 -> {
                        int schemId = in.readInt();
                        Clipboard clipboard = readEmbeddedClipboard(in);
                        current.addSchemPaste(new SchemPasteOp(true, schemId, clipboard, blueChangeRotate));
                    }
                    case 0xb4 -> {
                        int schemId = in.readInt();
                        Clipboard clipboard = readEmbeddedClipboard(in);
                        current.addSchemPaste(new SchemPasteOp(false, schemId, clipboard, redChangeRotate));
                    }
                    case 0xb5 -> blueChangeRotate = in.readBoolean();
                    case 0xb6 -> redChangeRotate = in.readBoolean();
                    case 0xc0 -> current.uiEvents.add(new ScoreboardTitleEvent(in.readUTF()));
                    case 0xc1 -> current.uiEvents.add(new ScoreboardDataEvent(in.readUTF(), in.readInt()));
                    case 0xc2 -> {
                        double leftBlue = in.readDouble();
                        double leftRed = in.readDouble();
                        String blueText = in.readUTF();
                        String redText = in.readUTF();
                        current.uiEvents.add(new BossBarEvent(leftBlue, leftRed, new Message("OLD_STRING", blueText), new Message("OLD_STRING", redText)));
                    }
                    case 0xc3 -> {
                        current.transientEvents.add(new SubtitleEvent(new Message("OLD_STRING", in.readUTF())));
                        current.hasSubtitle = true;
                    }
                    case 0xc4 -> current.transientEvents.add(new PrintWinEvent(in.readUTF(), in.readUTF()));
                    case 0xc5 -> {
                        current.transientEvents.add(new SubtitleEvent(PacketProcessor.readMessage(in)));
                        current.hasSubtitle = true;
                    }
                    case 0xc6 -> current.transientEvents.add(new WinMessageEvent(in.readByte(), PacketProcessor.readMessage(in)));
                    case 0xc7 -> current.uiEvents.add(new BossBarEvent(in.readDouble(), in.readDouble(), PacketProcessor.readMessage(in), PacketProcessor.readMessage(in)));
                    case 0xef, 0xfe -> in.readUTF();
                    case 0xff -> {
                        ticks.add(current.build());
                        current = new TickBuilder();
                    }
                    default -> {
                        Bukkit.getLogger().log(Level.SEVERE, "Unknown replay packet " + raw + " while loading timeline. LastPackets: " + lastPackets);
                        throw new IOException("Unknown replay packet " + raw);
                    }
                }
            }
        } catch (EOFException e) {
            Bukkit.getLogger().log(Level.INFO, "Reached EOF while loading replay timeline");
        }

        if (!current.isEmpty() || ticks.isEmpty()) {
            ticks.add(current.build());
        }

        List<StateSnapshot> keyframes = buildKeyframes(ticks);
        return new ReplayTimeline(ticks, keyframes, userProfiles);
    }

    static int countTicks(File replayFile) throws IOException {
        int ticks = 0;
        boolean hasPacketsSinceTick = false;

        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(Files.newInputStream(replayFile.toPath()), 16384), 16384))) {
            while (true) {
                int raw = in.read();
                if (raw == -1) {
                    break;
                }
                if (raw == 0xff) {
                    ticks++;
                    hasPacketsSinceTick = false;
                    continue;
                }
                hasPacketsSinceTick = true;
                switch (raw) {
                    case 0x00, 0xb2 -> in.skipNBytes(8);
                    case 0x01 -> in.skipNBytes(37);
                    case 0x02, 0x05, 0x08, 0x09, 0x0b, 0xb0, 0xb1 -> in.skipNBytes(4);
                    case 0x03, 0x04, 0x0c, 0x33, 0x35 -> in.skipNBytes(5);
                    case 0x06 -> in.skipNBytes(28);
                    case 0x07 -> {
                        in.skipNBytes(4);
                        skipUtf(in);
                        in.skipNBytes(1);
                        skipUtf(in);
                    }
                    case 0x0a -> in.skipNBytes(6);
                    case 0x20 -> in.skipNBytes(10);
                    case 0x21, 0x30 -> in.skipNBytes(13);
                    case 0x31 -> {
                        in.skipNBytes(24);
                        skipUtf(in);
                    }
                    case 0x32 -> {
                        in.skipNBytes(12);
                        skipUtf(in);
                        skipUtf(in);
                        in.skipNBytes(8);
                    }
                    case 0x34 -> {
                        skipUtf(in);
                        in.skipNBytes(8);
                    }
                    case 0x36 -> in.skipNBytes(14);
                    case 0xa0, 0xa1, 0xa2, 0xc0, 0xc3, 0xef, 0xfe -> skipUtf(in);
                    case 0xa3 -> {
                        skipUtf(in);
                        in.skipNBytes(4);
                        skipMessage(in);
                    }
                    case 0xa4, 0xa5, 0xc5 -> skipMessage(in);
                    case 0xb3, 0xb4 -> {
                        in.skipNBytes(4);
                        readEmbeddedClipboard(in);
                    }
                    case 0xb5, 0xb6 -> in.skipNBytes(1);
                    case 0xc1 -> {
                        skipUtf(in);
                        in.skipNBytes(4);
                    }
                    case 0xc2 -> {
                        in.skipNBytes(16);
                        skipUtf(in);
                        skipUtf(in);
                    }
                    case 0xc4 -> {
                        skipUtf(in);
                        skipUtf(in);
                    }
                    case 0xc6 -> {
                        in.skipNBytes(1);
                        skipMessage(in);
                    }
                    case 0xc7 -> {
                        in.skipNBytes(16);
                        skipMessage(in);
                        skipMessage(in);
                    }
                    default -> throw new IOException("Unknown replay packet " + raw);
                }
            }
        } catch (EOFException ignored) {
            // Reached EOF
        }

        if (hasPacketsSinceTick || ticks == 0) {
            ticks++;
        }
        return ticks;
    }

    private static void skipUtf(DataInputStream in) throws IOException {
        int length = in.readUnsignedShort();
        in.skipNBytes(length);
    }

    private static void skipMessage(DataInputStream in) throws IOException {
        skipUtf(in);
        while (true) {
            int type = in.readUnsignedByte();
            switch (type) {
                case 0x00 -> {
                    return;
                }
                case 0x01, 0x02 -> in.skipNBytes(1);
                case 0x03 -> in.skipNBytes(2);
                case 0x04, 0x05 -> in.skipNBytes(4);
                case 0x06 -> in.skipNBytes(8);
                case 0x07 -> skipUtf(in);
                case 0x08 -> skipMessage(in);
                default -> throw new IOException("Unknown message param type " + type);
            }
        }
    }

    private static List<StateSnapshot> buildKeyframes(List<ReplayTick> ticks) {
        List<StateSnapshot> keyframes = new ArrayList<>((ticks.size() / KEYFRAME_INTERVAL) + 1);
        StateSnapshot state = new StateSnapshot();
        for (int i = 0; i < ticks.size(); i++) {
            ticks.get(i).applyToState(state);
            if (i % KEYFRAME_INTERVAL == 0) {
                keyframes.add(state.copy());
            }
        }
        return keyframes;
    }

    private static Clipboard readEmbeddedClipboard(DataInputStream in) throws IOException {
        return WorldEditWrapper.impl.getClipboard(new FilterInputStream(in) {
            @Override
            public void close() {
                // FAWE calls close on the stream
            }
        });
    }

    private static PlayerProfile loadUserProfile(int userId) {
        SteamwarUser user = SteamwarUser.byId(userId);
        if (user == null) {
            Bukkit.getLogger().log(Level.WARNING, "Unknown SteamwarUser id " + userId + " in replay");
            return null;
        }
        return new PlayerProfile(user.getUUID(), user.getUserName());
    }

    private static ItemStack parseItemStack(String itemName, boolean enchanted) {
        String normalized = itemName.replace("minecraft:", "").toUpperCase(Locale.ROOT);
        Material material = Material.matchMaterial(normalized);
        if (material == null) {
            Bukkit.getLogger().log(Level.WARNING, "Unknown material in replay: " + itemName);
            return null;
        }
        ItemStack stack = new ItemStack(material, 1);
        if (enchanted && material != Material.AIR) {
            stack.addUnsafeEnchantment(Enchantment.UNBREAKING, 1);
        }
        return stack;
    }

    private static EquipmentSlot parseEquipmentSlot(String slotName) {
        return switch (slotName) {
            case "HEAD" -> EquipmentSlot.HEAD;
            case "CHEST" -> EquipmentSlot.CHEST;
            case "LEGS" -> EquipmentSlot.LEGS;
            case "FEET" -> EquipmentSlot.FEET;
            case "OFFHAND" -> EquipmentSlot.OFF_HAND;
            default -> EquipmentSlot.HAND;
        };
    }

    private static Particle parseParticle(String particleName) {
        if ("EXPLOSION_HUGE".equals(particleName)) {
            return Particle.EXPLOSION_EMITTER;
        }
        for (Particle candidate : Particle.values()) {
            if (candidate.name().equals(particleName)) {
                return candidate;
            }
        }
        Bukkit.getLogger().log(Level.WARNING, "Unknown particle in replay: " + particleName);
        return null;
    }

    @SuppressWarnings("removal")
    private static Sound parseSound(String soundName) {
        try {
            Sound sound = Registry.SOUNDS.get(NamespacedKey.minecraft(soundName.toLowerCase(Locale.ROOT)));
            if (sound != null) {
                return sound;
            }
        } catch (IllegalArgumentException ignored) {
            // Fall back to legacy Sound enum name below
        }
        try {
            return Sound.valueOf(soundName);
        } catch (IllegalArgumentException e) {
            Bukkit.getLogger().log(Level.WARNING, "Unknown sound in replay: " + soundName);
            return null;
        }
    }

    private static SoundCategory parseSoundCategory(String categoryName) {
        for (SoundCategory category : SoundCategory.values()) {
            if (category.name().equals(categoryName)) {
                return category;
            }
        }
        Bukkit.getLogger().log(Level.WARNING, "Unknown sound category in replay: " + categoryName);
        return null;
    }

    public record PlayerProfile(UUID uuid, String name) {
    }

    public sealed interface WorldOp permits BlockDelta, SchemPasteOp {
    }

    public static final class BlockDelta implements WorldOp {

        public static final BlockDelta EMPTY = new BlockDelta(new long[0], new int[0]);

        final long[] positions;
        final int[] newStates;
        final int[] oldStates;
        Long2ObjectMap<CompoundTag> oldBlockEntities;
        Long2ObjectMap<CompoundTag> newBlockEntities;

        BlockDelta(long[] positions, int[] newStates) {
            this.positions = positions;
            this.newStates = newStates;
            this.oldStates = new int[positions.length];
        }

        BlockDelta(long[] positions, int[] oldStates, int[] newStates, Long2ObjectMap<CompoundTag> oldBlockEntities, Long2ObjectMap<CompoundTag> newBlockEntities) {
            this.positions = positions;
            this.oldStates = oldStates;
            this.newStates = newStates;
            this.oldBlockEntities = oldBlockEntities;
            this.newBlockEntities = newBlockEntities;
        }

        void recordOldBlockEntity(long posLong, CompoundTag tag) {
            if (oldBlockEntities == null) {
                oldBlockEntities = new Long2ObjectOpenHashMap<>();
            }
            oldBlockEntities.put(posLong, tag);
        }

        void setNewBlockEntity(long posLong, CompoundTag tag) {
            if (tag == null) {
                if (newBlockEntities != null) {
                    newBlockEntities.remove(posLong);
                }
                return;
            }
            if (newBlockEntities == null) {
                newBlockEntities = new Long2ObjectOpenHashMap<>();
            }
            newBlockEntities.put(posLong, tag);
        }

        public int size() {
            return positions.length;
        }

        public boolean isEmpty() {
            return positions.length == 0;
        }
    }

    public static final class SchemPasteOp implements WorldOp {

        private final boolean blue;
        private final int schemId;
        private final Clipboard clipboard;
        private final boolean changeRotate;
        private BlockDelta capturedDelta = BlockDelta.EMPTY;

        SchemPasteOp(boolean blue, int schemId, Clipboard clipboard, boolean changeRotate) {
            this.blue = blue;
            this.schemId = schemId;
            this.clipboard = clipboard;
            this.changeRotate = changeRotate;
        }

        public boolean blue() {
            return blue;
        }

        public int schemId() {
            return schemId;
        }

        public Clipboard clipboard() {
            return clipboard;
        }

        public boolean changeRotate() {
            return changeRotate;
        }

        public BlockDelta capturedDelta() {
            return capturedDelta;
        }

        public void setCapturedDelta(BlockDelta capturedDelta) {
            this.capturedDelta = capturedDelta;
        }
    }

    public static final class ReplayTick {

        private final List<WorldOp> worldOps;
        private final List<EntityEvent> entityEvents;
        private final TeamsEvent teamsEvent;
        private final List<UiEvent> uiEvents;
        private final List<TransientEvent> transientEvents;
        private final boolean hasSubtitle;

        ReplayTick(
                List<WorldOp> worldOps,
                List<EntityEvent> entityEvents,
                TeamsEvent teamsEvent,
                List<UiEvent> uiEvents,
                List<TransientEvent> transientEvents,
                boolean hasSubtitle
        ) {
            this.worldOps = worldOps;
            this.entityEvents = entityEvents;
            this.teamsEvent = teamsEvent;
            this.uiEvents = uiEvents;
            this.transientEvents = transientEvents;
            this.hasSubtitle = hasSubtitle;
        }

        public List<WorldOp> worldOps() {
            return worldOps;
        }

        public List<EntityEvent> entityEvents() {
            return entityEvents;
        }

        public TeamsEvent teamsEvent() {
            return teamsEvent;
        }

        public List<TransientEvent> transientEvents() {
            return transientEvents;
        }

        public boolean hasSubtitle() {
            return hasSubtitle;
        }

        void applyToState(StateSnapshot state) {
            for (EntityEvent event : entityEvents) {
                if (event instanceof PlayerJoinEvent join) {
                    SimulatedEntity entity = new SimulatedEntity(EntityType.PLAYER, join.userId());
                    state.entities.put(join.entityId(), entity);
                } else if (event instanceof EntitySpawnEvent spawn) {
                    SimulatedEntity entity = new SimulatedEntity(spawn.type(), 0);
                    state.entities.put(spawn.entityId(), entity);
                } else if (event instanceof EntityMoveEvent move) {
                    SimulatedEntity entity = state.entities.get(move.entityId());
                    if (entity != null) {
                        entity.x = move.x();
                        entity.y = move.y();
                        entity.z = move.z();
                        entity.pitch = move.pitch();
                        entity.yaw = move.yaw();
                        entity.headYaw = move.headYaw();
                    }
                } else if (event instanceof EntityDespawnEvent despawn) {
                    state.entities.remove(despawn.entityId());
                } else if (event instanceof EntitySneakEvent sneak) {
                    SimulatedEntity entity = state.entities.get(sneak.entityId());
                    if (entity != null) {
                        entity.sneaking = sneak.sneaking();
                    }
                } else if (event instanceof EntityVelocityEvent velocity) {
                    SimulatedEntity entity = state.entities.get(velocity.entityId());
                    if (entity != null) {
                        entity.vx = velocity.dx();
                        entity.vy = velocity.dy();
                        entity.vz = velocity.dz();
                    }
                } else if (event instanceof PlayerItemEvent item) {
                    SimulatedEntity entity = state.entities.get(item.entityId());
                    if (entity != null && entity.equipment != null) {
                        entity.equipment.put(item.slot(), item.item());
                    }
                } else if (event instanceof BowEvent bow) {
                    SimulatedEntity entity = state.entities.get(bow.entityId());
                    if (entity != null) {
                        entity.bowDrawn = bow.drawn();
                    }
                } else if (event instanceof FireTickEvent fire) {
                    SimulatedEntity entity = state.entities.get(fire.entityId());
                    if (entity != null) {
                        entity.fireTicks = fire.perma() ? -1 : 21;
                    }
                }
            }

            for (UiEvent event : uiEvents) {
                if (event instanceof BossBarEvent bar) {
                    state.ui.bossBar = bar;
                } else if (event instanceof ScoreboardTitleEvent title) {
                    state.ui.scoreboardTitle = title.title();
                    state.ui.scoreboardScores.clear();
                } else if (event instanceof ScoreboardDataEvent data) {
                    state.ui.scoreboardScores.put(data.key(), data.value());
                }
            }

            for (SimulatedEntity entity : state.entities.values()) {
                if (entity.fireTicks > 0) {
                    entity.fireTicks--;
                }
            }
        }
    }

    private static final class TickBuilder {

        private final List<WorldOp> worldOps = new ArrayList<>();
        private final LongArrayList blockPositions = new LongArrayList();
        private final IntArrayList blockStates = new IntArrayList();
        private final List<EntityEvent> entityEvents = new ArrayList<>();
        private TeamsEvent teamsEvent = null;
        private final List<UiEvent> uiEvents = new ArrayList<>();
        private final List<TransientEvent> transientEvents = new ArrayList<>();
        private boolean hasSubtitle = false;

        void addBlock(int x, int y, int z, int blockState) {
            if (!Config.ArenaRegion.in2dRegion(x, z)) {
                return;
            }
            blockPositions.add(BlockPos.asLong(x, y, z));
            blockStates.add(blockState);
        }

        void addSchemPaste(SchemPasteOp paste) {
            flushPendingBlocks();
            worldOps.add(paste);
        }

        private void flushPendingBlocks() {
            if (blockPositions.isEmpty()) {
                return;
            }
            worldOps.add(new BlockDelta(blockPositions.toLongArray(), blockStates.toIntArray()));
            blockPositions.clear();
            blockStates.clear();
        }

        boolean isEmpty() {
            return worldOps.isEmpty()
                    && blockPositions.isEmpty()
                    && entityEvents.isEmpty()
                    && teamsEvent == null
                    && uiEvents.isEmpty()
                    && transientEvents.isEmpty();
        }

        ReplayTick build() {
            flushPendingBlocks();
            return new ReplayTick(
                    worldOps.isEmpty() ? Collections.emptyList() : List.copyOf(worldOps),
                    entityEvents.isEmpty() ? Collections.emptyList() : List.copyOf(entityEvents),
                    teamsEvent,
                    uiEvents.isEmpty() ? Collections.emptyList() : List.copyOf(uiEvents),
                    transientEvents.isEmpty() ? Collections.emptyList() : List.copyOf(transientEvents),
                    hasSubtitle
            );
        }
    }

    public static final class StateSnapshot {

        final Map<Integer, SimulatedEntity> entities;
        final UiState ui;

        StateSnapshot() {
            this.entities = new HashMap<>();
            this.ui = new UiState();
        }

        private StateSnapshot(Map<Integer, SimulatedEntity> entities, UiState ui) {
            this.entities = entities;
            this.ui = ui;
        }

        StateSnapshot copy() {
            Map<Integer, SimulatedEntity> copiedEntities = new HashMap<>(entities.size());
            for (Map.Entry<Integer, SimulatedEntity> entry : entities.entrySet()) {
                copiedEntities.put(entry.getKey(), entry.getValue().copy());
            }
            return new StateSnapshot(copiedEntities, ui.copy());
        }
    }

    public static final class SimulatedEntity {

        final EntityType type;
        final int userId;
        double x = Config.SpecSpawn.getX();
        double y = Config.SpecSpawn.getY();
        double z = Config.SpecSpawn.getZ();
        float pitch = Config.SpecSpawn.getPitch();
        float yaw = Config.SpecSpawn.getYaw();
        byte headYaw = 0;
        double vx = 0;
        double vy = 0;
        double vz = 0;
        boolean sneaking = false;
        boolean bowDrawn = false;
        int fireTicks = 0;
        final EnumMap<EquipmentSlot, ItemStack> equipment;

        SimulatedEntity(EntityType type, int userId) {
            this.type = type;
            this.userId = userId;
            this.equipment = type == EntityType.PLAYER ? new EnumMap<>(EquipmentSlot.class) : null;
        }

        private SimulatedEntity(SimulatedEntity other) {
            this.type = other.type;
            this.userId = other.userId;
            this.x = other.x;
            this.y = other.y;
            this.z = other.z;
            this.pitch = other.pitch;
            this.yaw = other.yaw;
            this.headYaw = other.headYaw;
            this.vx = other.vx;
            this.vy = other.vy;
            this.vz = other.vz;
            this.sneaking = other.sneaking;
            this.bowDrawn = other.bowDrawn;
            this.fireTicks = other.fireTicks;
            this.equipment = other.equipment != null ? new EnumMap<>(other.equipment) : null;
        }

        Pose effectivePose() {
            if (bowDrawn) {
                return Pose.SHOOTING;
            }
            if (sneaking) {
                return Pose.CROUCHING;
            }
            return Pose.STANDING;
        }

        SimulatedEntity copy() {
            return new SimulatedEntity(this);
        }
    }

    public static final class UiState {

        BossBarEvent bossBar = null;
        String scoreboardTitle = null;
        final LinkedHashMap<String, Integer> scoreboardScores = new LinkedHashMap<>();

        UiState copy() {
            UiState copy = new UiState();
            copy.bossBar = bossBar;
            copy.scoreboardTitle = scoreboardTitle;
            copy.scoreboardScores.putAll(scoreboardScores);
            return copy;
        }
    }

    public sealed interface EntityEvent permits
            PlayerJoinEvent,
            EntitySpawnEvent,
            EntityMoveEvent,
            EntityDespawnEvent,
            EntitySneakEvent,
            EntityVelocityEvent,
            PlayerItemEvent,
            BowEvent,
            FireTickEvent,
            EntityAnimationEvent,
            EntityDamageEvent {
    }

    public record PlayerJoinEvent(int entityId, int userId) implements EntityEvent {
    }

    public record EntitySpawnEvent(int entityId, EntityType type) implements EntityEvent {
    }

    public record EntityMoveEvent(int entityId, double x, double y, double z, float pitch, float yaw, byte headYaw) implements EntityEvent {
    }

    public record EntityDespawnEvent(int entityId) implements EntityEvent {
    }

    public record EntitySneakEvent(int entityId, boolean sneaking) implements EntityEvent {
    }

    public record EntityVelocityEvent(int entityId, double dx, double dy, double dz) implements EntityEvent {
    }

    public record PlayerItemEvent(int entityId, EquipmentSlot slot, ItemStack item) implements EntityEvent {
    }

    public record BowEvent(int entityId, boolean drawn, boolean offHand) implements EntityEvent {
    }

    public record FireTickEvent(int entityId, boolean perma) implements EntityEvent {
    }

    public record EntityAnimationEvent(int entityId, byte animation) implements EntityEvent {
    }

    public record EntityDamageEvent(int entityId) implements EntityEvent {
    }

    public record TeamsEvent(int blueTeamId, int redTeamId) {
    }

    public sealed interface UiEvent permits ScoreboardTitleEvent, ScoreboardDataEvent, BossBarEvent {
    }

    public record ScoreboardTitleEvent(String title) implements UiEvent {
    }

    public record ScoreboardDataEvent(String key, int value) implements UiEvent {
    }

    public record BossBarEvent(double leftBlueProgress, double leftRedProgress, Message leftBlueText, Message leftRedText) implements UiEvent {
    }

    public sealed interface TransientEvent permits
            ParticleEvent,
            SoundEvent,
            SoundAtPlayerEvent,
            LegacySendEvent,
            ChatEvent,
            SystemEvent,
            SubtitleEvent,
            PrintWinEvent,
            WinMessageEvent {
    }

    public record ParticleEvent(double x, double y, double z, Particle particle) implements TransientEvent {
    }

    public record SoundEvent(int x, int y, int z, Sound sound, SoundCategory category, float volume, float pitch) implements TransientEvent {
    }

    public record SoundAtPlayerEvent(Sound sound, float volume, float pitch) implements TransientEvent {
    }

    public record LegacySendEvent(ChatMessageType type, String message) implements TransientEvent {
    }

    public record ChatEvent(Message message) implements TransientEvent {
    }

    public record SystemEvent(Message message) implements TransientEvent {
    }

    public record SubtitleEvent(Message message) implements TransientEvent {
    }

    public record PrintWinEvent(String title, String subtitle) implements TransientEvent {
    }

    public record WinMessageEvent(byte team, Message message) implements TransientEvent {
    }
}
