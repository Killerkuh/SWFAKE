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

import com.comphenix.tinyprotocol.TinyProtocol;
import de.steamwar.core.BountifulWrapper;
import de.steamwar.core.CraftbukkitWrapper;
import de.steamwar.entity.REntity;
import de.steamwar.entity.REntityServer;
import de.steamwar.entity.RPlayer;
import de.steamwar.fightsystem.Config;
import de.steamwar.fightsystem.FightSystem;
import de.steamwar.fightsystem.fight.Fight;
import de.steamwar.fightsystem.fight.FightSchematic;
import de.steamwar.fightsystem.fight.FightTeam;
import de.steamwar.fightsystem.fight.FightWorld;
import de.steamwar.fightsystem.fight.FreezeWorld;
import de.steamwar.fightsystem.listener.FightScoreboard;
import de.steamwar.fightsystem.record.ReplayTimeline.BlockDelta;
import de.steamwar.fightsystem.record.ReplayTimeline.BossBarEvent;
import de.steamwar.fightsystem.record.ReplayTimeline.ChatEvent;
import de.steamwar.fightsystem.record.ReplayTimeline.EntityAnimationEvent;
import de.steamwar.fightsystem.record.ReplayTimeline.EntityDamageEvent;
import de.steamwar.fightsystem.record.ReplayTimeline.EntityEvent;
import de.steamwar.fightsystem.record.ReplayTimeline.LegacySendEvent;
import de.steamwar.fightsystem.record.ReplayTimeline.ParticleEvent;
import de.steamwar.fightsystem.record.ReplayTimeline.PlayerProfile;
import de.steamwar.fightsystem.record.ReplayTimeline.PrintWinEvent;
import de.steamwar.fightsystem.record.ReplayTimeline.ReplayTick;
import de.steamwar.fightsystem.record.ReplayTimeline.SchemPasteOp;
import de.steamwar.fightsystem.record.ReplayTimeline.SimulatedEntity;
import de.steamwar.fightsystem.record.ReplayTimeline.SoundAtPlayerEvent;
import de.steamwar.fightsystem.record.ReplayTimeline.SoundEvent;
import de.steamwar.fightsystem.record.ReplayTimeline.StateSnapshot;
import de.steamwar.fightsystem.record.ReplayTimeline.SubtitleEvent;
import de.steamwar.fightsystem.record.ReplayTimeline.SystemEvent;
import de.steamwar.fightsystem.record.ReplayTimeline.TeamsEvent;
import de.steamwar.fightsystem.record.ReplayTimeline.TransientEvent;
import de.steamwar.fightsystem.record.ReplayTimeline.UiState;
import de.steamwar.fightsystem.record.ReplayTimeline.WinMessageEvent;
import de.steamwar.fightsystem.record.ReplayTimeline.WorldOp;
import de.steamwar.fightsystem.utils.FightUI;
import de.steamwar.fightsystem.utils.Message;
import de.steamwar.fightsystem.utils.Region;
import de.steamwar.sql.SchematicNode;
import de.steamwar.sql.Team;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.TextComponent;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.Bukkit;
import org.bukkit.GameRule;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.logging.Level;
import java.util.stream.Stream;

public class ScrubbableReplay implements Listener, ReplaySession {

    public static final double MIN_SPEED = -16.0;
    public static final double MAX_SPEED = 16.0;

    private static final long SEEK_BUDGET_NANOS = 20_000_000L;
    private static final int MAX_SEEK_BLOCKS_PER_TICK = 4096;
    private static final int BULK_BLOCK_THRESHOLD = 512;
    private static final int HUD_BAR_LENGTH = 20;
    private static final int HUD_REFRESH_TICKS = 4;
    private static final int TNT_FUSE_REFRESH_TICKS = 30;
    private static final int TNT_DEFAULT_FUSE = 80;
    private static final Message EMPTY_MESSAGE = new Message("OLD_STRING", "");
    private static final EquipmentSlot[] EQUIPMENT_SLOTS = {
            EquipmentSlot.HAND,
            EquipmentSlot.OFF_HAND,
            EquipmentSlot.HEAD,
            EquipmentSlot.CHEST,
            EquipmentSlot.LEGS,
            EquipmentSlot.FEET
    };
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();

    public static ScrubbableReplay current() {
        return PacketProcessor.currentReplay() instanceof ScrubbableReplay scrubbable ? scrubbable : null;
    }

    public static ScrubbableReplay start(File replayFile) throws IOException {
        ReplayTimeline timeline = ReplayTimeline.load(replayFile);
        return new ScrubbableReplay(timeline);
    }

    private final ReplayTimeline timeline;
    private final EntityDataAccessor<Integer> tntFuseAccessor = new EntityDataAccessor<>(8, EntityDataSerializers.INT);
    private final FreezeWorld freezer = new FreezeWorld();
    private final REntityServer entityServer = new REntityServer();
    private final Map<Integer, LiveEntity> liveEntities = new HashMap<>();
    private final ReplayScrubHotbar hotbar;
    private final BukkitTask task;

    private final Integer previousRandomTickSpeed;
    private final Boolean previousDoFireTick;
    private final StateSnapshot runningState = new StateSnapshot();
    private int currentTick = -1;
    private int recordedUpToTick = -1;
    private double speed = 1.0;
    private double lastNonZeroSpeed = 1.0;
    private double tickAccumulator = 0.0;
    private Integer pendingSeekTarget = null;
    private Integer subtitleTargetTick = null;
    private int lastBudgetedServerTick = -1;
    private boolean teamsApplied = false;
    private boolean closed = false;
    private int hudTickCounter = 0;

    private BossBarEvent lastBossBar = null;
    private String lastScoreboardTitle = null;
    private Map<String, Integer> lastScoreboardScores = Map.of();

    private ScrubbableReplay(ReplayTimeline timeline) {
        this.timeline = timeline;
        PacketProcessor.setCurrentReplay(this);

        FightWorld.forceLoad();
        previousRandomTickSpeed = Config.world.getGameRuleValue(GameRule.RANDOM_TICK_SPEED);
        previousDoFireTick = Config.world.getGameRuleValue(GameRule.DO_FIRE_TICK);
        Config.world.setGameRule(GameRule.RANDOM_TICK_SPEED, 0);
        Config.world.setGameRule(GameRule.DO_FIRE_TICK, false);

        Bukkit.getPluginManager().registerEvents(this, FightSystem.getPlugin());
        for (Player player : Bukkit.getOnlinePlayers()) {
            entityServer.addPlayer(player);
        }

        hotbar = new ReplayScrubHotbar(this);
        task = Bukkit.getScheduler().runTaskTimer(FightSystem.getPlugin(), this::onServerTick, 1, 1);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (!player.isOnline()) {
            return;
        }
        entityServer.addPlayer(player);
        Bukkit.getScheduler().runTaskLater(FightSystem.getPlugin(), () -> {
            if (!player.isOnline() || closed) {
                return;
            }
            sendBetaNotice(player);
            sendHudTo(player);
        }, 5);
    }

    private void sendBetaNotice(Player player) {
        Component prefix = LEGACY.deserialize(FightSystem.getMessage().parse("PREFIX", player) + " ");
        Component notice = LEGACY.deserialize(FightSystem.getMessage().parse("SCRUB_BETA_NOTICE", player));
        Component button = Component.text(" [" + FightSystem.getMessage().parse("SCRUB_OPEN_CONTROLS", player) + "]", NamedTextColor.YELLOW, TextDecoration.BOLD)
                .clickEvent(ClickEvent.runCommand("/scrub"))
                .hoverEvent(HoverEvent.showText(Component.text("/scrub", NamedTextColor.GRAY)));
        player.sendMessage(prefix.append(notice).append(button));
    }

    public int getCurrentTick() {
        return Math.max(0, currentTick);
    }

    public int getTotalTicks() {
        return timeline.totalTicks();
    }

    public double getSpeed() {
        return speed;
    }

    public boolean isPaused() {
        return speed == 0.0;
    }

    public boolean isSeeking() {
        return pendingSeekTarget != null;
    }

    public ReplayScrubHotbar getHotbar() {
        return hotbar;
    }

    public void togglePause() {
        if (speed == 0.0) {
            speed = lastNonZeroSpeed != 0.0 ? lastNonZeroSpeed : 1.0;
            if (speed > 0.0 && currentTick >= timeline.totalTicks() - 1) {
                seekTo(0);
            } else if (speed < 0.0 && currentTick <= 0) {
                seekTo(timeline.totalTicks() - 1);
            }
        } else {
            lastNonZeroSpeed = speed;
            speed = 0.0;
            tickAccumulator = 0.0;
            freezeLiveEntityMotion();
        }
        sendHudNow();
    }

    public void setSpeed(double newSpeed) {
        double clamped = Math.clamp(newSpeed, MIN_SPEED, MAX_SPEED);
        if (Math.abs(clamped) < 0.01) {
            if (speed != 0.0) {
                lastNonZeroSpeed = speed;
            }
            speed = 0.0;
            tickAccumulator = 0.0;
            freezeLiveEntityMotion();
        } else {
            speed = clamped;
            lastNonZeroSpeed = clamped;
            tickAccumulator = 0.0;
            if (speed != 1.0) {
                freezeLiveEntityMotion();
            }
        }
        sendHudNow();
    }

    public void toggleReverse() {
        if (speed == 0.0) {
            double magnitude = lastNonZeroSpeed != 0.0 ? Math.abs(lastNonZeroSpeed) : 1.0;
            speed = lastNonZeroSpeed < 0.0 ? magnitude : -magnitude;
            lastNonZeroSpeed = speed;
        } else {
            speed = -speed;
            lastNonZeroSpeed = speed;
        }
        tickAccumulator = 0.0;
        if (speed != 1.0) {
            freezeLiveEntityMotion();
        }
        sendHudNow();
    }

    public void seekTo(int targetTick) {
        seekTo(targetTick, null);
    }

    private void seekTo(int targetTick, Integer showSubtitleAt) {
        int clamped = Math.clamp(targetTick, 0, timeline.totalTicks() - 1);
        tickAccumulator = 0.0;
        pendingSeekTarget = clamped;
        subtitleTargetTick = showSubtitleAt;
        FightUI.clearSubtitles();

        int now = Bukkit.getCurrentTick();
        if (lastBudgetedServerTick != now) {
            lastBudgetedServerTick = now;
            stepToward(clamped, false, true);
            finishSeekIfDone();
        }
        sendHudNow();
    }

    public void seekRelative(int deltaTicks) {
        int base = pendingSeekTarget != null ? pendingSeekTarget : Math.max(0, currentTick);
        int clamped = (int) Math.clamp((long) base + deltaTicks, 0L, timeline.totalTicks() - 1L);
        seekTo(clamped);
    }

    public void step(int deltaTicks) {
        if (speed != 0.0) {
            lastNonZeroSpeed = speed;
            speed = 0.0;
            freezeLiveEntityMotion();
        }
        tickAccumulator = 0.0;
        int base = pendingSeekTarget != null ? pendingSeekTarget : Math.max(0, currentTick);
        int clamped = (int) Math.clamp((long) base + deltaTicks, 0L, timeline.totalTicks() - 1L);
        seekTo(clamped);
    }

    @Override
    public void skipToSubtitle() {
        int base = pendingSeekTarget != null ? pendingSeekTarget : currentTick;
        int nextSubtitle = timeline.nextSubtitleTick(base);
        if (nextSubtitle >= 0) {
            seekTo(nextSubtitle, nextSubtitle);
        }
    }

    @Override
    public Optional<RPlayer> getPlayer(String name) {
        return getPlayers().filter(player -> player.getName().equalsIgnoreCase(name)).findAny();
    }

    @Override
    public List<String> getPlayerNames() {
        return getPlayers().map(RPlayer::getName).toList();
    }

    private Stream<RPlayer> getPlayers() {
        return liveEntities.values().stream()
                .map(live -> live.entity)
                .filter(RPlayer.class::isInstance)
                .map(RPlayer.class::cast);
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        task.cancel();
        hotbar.close();
        HandlerList.unregisterAll(this);
        entityServer.close();
        for (LiveEntity live : liveEntities.values()) {
            FightSystem.getHullHider().despawnREntity(live.entity);
        }
        liveEntities.clear();
        freezer.disable();
        if (previousRandomTickSpeed != null) {
            Config.world.setGameRule(GameRule.RANDOM_TICK_SPEED, previousRandomTickSpeed);
        }
        if (previousDoFireTick != null) {
            Config.world.setGameRule(GameRule.DO_FIRE_TICK, previousDoFireTick);
        }
        if (PacketProcessor.currentReplay() == this) {
            PacketProcessor.setCurrentReplay(null);
        }
    }

    private void onServerTick() {
        if (closed) {
            return;
        }

        hudTickCounter++;
        int now = Bukkit.getCurrentTick();

        if (pendingSeekTarget != null) {
            if (lastBudgetedServerTick != now) {
                lastBudgetedServerTick = now;
                stepToward(pendingSeekTarget, false, true);
                finishSeekIfDone();
            }
            sendHudNow();
            return;
        }

        if (currentTick < 0) {
            stepToward(0, true, false);
            sendHudNow();
            return;
        }

        if (!Bukkit.getServerTickManager().isRunningNormally() || speed == 0.0) {
            if (hudTickCounter % TNT_FUSE_REFRESH_TICKS == 0) {
                refreshFrozenTntFuse();
            }
            if (hudTickCounter % HUD_REFRESH_TICKS == 0) {
                sendHudNow();
            }
            return;
        }

        if (speed != 1.0 && hudTickCounter % TNT_FUSE_REFRESH_TICKS == 0) {
            refreshFrozenTntFuse();
        }

        tickAccumulator += speed;
        int delta = (int) tickAccumulator;
        tickAccumulator -= delta;

        if (delta != 0) {
            int rawTarget = currentTick + delta;
            int clampedTarget = Math.clamp(rawTarget, 0, timeline.totalTicks() - 1);
            boolean useBudget = Math.abs(delta) > 1;
            if (useBudget) {
                lastBudgetedServerTick = now;
            }
            stepToward(clampedTarget, delta > 0, useBudget);

            if ((rawTarget < 0 && currentTick == 0) || (rawTarget >= timeline.totalTicks() && currentTick == timeline.totalTicks() - 1)) {
                lastNonZeroSpeed = speed;
                speed = 0.0;
                tickAccumulator = 0.0;
                freezeLiveEntityMotion();
                sendHudNow();
                return;
            }
        }

        if (hudTickCounter % HUD_REFRESH_TICKS == 0) {
            sendHudNow();
        }
    }

    private void finishSeekIfDone() {
        if (pendingSeekTarget != null && currentTick == pendingSeekTarget) {
            Integer subtitleTick = subtitleTargetTick;
            pendingSeekTarget = null;
            subtitleTargetTick = null;
            if (subtitleTick != null && subtitleTick == currentTick) {
                playSubtitlesForTick(subtitleTick);
            }
        }
    }

    private void playSubtitlesForTick(int tickIndex) {
        for (TransientEvent event : timeline.tick(tickIndex).transientEvents()) {
            if (event instanceof SubtitleEvent subtitle) {
                FightUI.addSubtitle(subtitle.message().getMsg(), subtitle.message().getParams());
            }
        }
    }

    private void stepToward(int targetTick, boolean playTransients, boolean budgeted) {
        if (targetTick == currentTick) {
            return;
        }

        ServerLevel level = ((CraftWorld) Config.world).getHandle();
        BlockPos.MutableBlockPos mutablePos = new BlockPos.MutableBlockPos();
        Long2IntOpenHashMap pendingBlocks = new Long2IntOpenHashMap();
        pendingBlocks.defaultReturnValue(-1);
        Long2ObjectOpenHashMap<CompoundTag> pendingBlockEntities = new Long2ObjectOpenHashMap<>();

        long deadline = budgeted ? System.nanoTime() + SEEK_BUDGET_NANOS : Long.MAX_VALUE;
        int startTick = currentTick;
        boolean movedBackward = targetTick < currentTick;

        if (!movedBackward) {
            while (currentTick < targetTick) {
                int next = currentTick + 1;
                ReplayTick tick = timeline.tick(next);

                if (next > recordedUpToTick) {
                    if (tick.teamsEvent() != null && !teamsApplied) {
                        applyTeams(tick.teamsEvent());
                        teamsApplied = true;
                    }

                    for (WorldOp op : tick.worldOps()) {
                        if (op instanceof SchemPasteOp paste) {
                            flushBlocks(level, pendingBlocks, pendingBlockEntities);
                            paste.setCapturedDelta(captureAndPasteSchematic(level, paste));
                        } else if (op instanceof BlockDelta delta) {
                            recordAndApplyBlockDelta(level, mutablePos, delta, pendingBlocks, pendingBlockEntities);
                        }
                    }
                    recordedUpToTick = next;
                } else {
                    for (WorldOp op : tick.worldOps()) {
                        if (op instanceof SchemPasteOp paste) {
                            applyDeltaForward(paste.capturedDelta(), pendingBlocks, pendingBlockEntities);
                        } else if (op instanceof BlockDelta delta) {
                            applyDeltaForward(delta, pendingBlocks, pendingBlockEntities);
                        }
                    }
                }

                tick.applyToState(runningState);
                currentTick = next;

                if (budgeted && (pendingBlocks.size() >= MAX_SEEK_BLOCKS_PER_TICK || System.nanoTime() >= deadline)) {
                    break;
                }
            }
        } else {
            while (currentTick > targetTick) {
                ReplayTick tick = timeline.tick(currentTick);
                List<WorldOp> ops = tick.worldOps();
                for (int i = ops.size() - 1; i >= 0; i--) {
                    WorldOp op = ops.get(i);
                    if (op instanceof SchemPasteOp paste) {
                        applyDeltaBackward(paste.capturedDelta(), pendingBlocks, pendingBlockEntities);
                    } else if (op instanceof BlockDelta delta) {
                        applyDeltaBackward(delta, pendingBlocks, pendingBlockEntities);
                    }
                }
                currentTick--;

                if (budgeted && (pendingBlocks.size() >= MAX_SEEK_BLOCKS_PER_TICK || System.nanoTime() >= deadline)) {
                    break;
                }
            }
        }

        flushBlocks(level, pendingBlocks, pendingBlockEntities);

        StateSnapshot state;
        if (movedBackward) {
            state = timeline.reconstructState(currentTick);
            copyStateInto(state, runningState);
        } else {
            state = runningState;
        }

        boolean normalForward = playTransients && speed == 1.0 && pendingSeekTarget == null;
        syncEntities(state.entities, normalForward);
        if (normalForward) {
            entityServer.tick();
        }
        syncUi(state.ui);

        if (playTransients && currentTick > startTick) {
            playTransients(startTick + 1, currentTick);
        }
    }

    private static void copyStateInto(StateSnapshot source, StateSnapshot target) {
        target.entities.clear();
        for (Map.Entry<Integer, SimulatedEntity> entry : source.entities.entrySet()) {
            target.entities.put(entry.getKey(), entry.getValue().copy());
        }
        target.ui.bossBar = source.ui.bossBar;
        target.ui.scoreboardTitle = source.ui.scoreboardTitle;
        target.ui.scoreboardScores.clear();
        target.ui.scoreboardScores.putAll(source.ui.scoreboardScores);
    }

    private void recordAndApplyBlockDelta(
            ServerLevel level,
            BlockPos.MutableBlockPos mutablePos,
            BlockDelta delta,
            Long2IntOpenHashMap pendingBlocks,
            Long2ObjectOpenHashMap<CompoundTag> pendingBlockEntities
    ) {
        long[] positions = delta.positions;
        int[] newStates = delta.newStates;
        int[] oldStates = delta.oldStates;
        LongOpenHashSet seen = positions.length > 1 ? new LongOpenHashSet(positions.length) : null;
        for (int i = 0; i < positions.length; i++) {
            long posLong = positions[i];
            boolean firstInDelta = seen == null || seen.add(posLong);
            int previous = pendingBlocks.get(posLong);
            CompoundTag previousTag;
            if (previous == -1) {
                mutablePos.set(BlockPos.getX(posLong), BlockPos.getY(posLong), BlockPos.getZ(posLong));
                previous = Block.getId(level.getBlockState(mutablePos));
                BlockEntity blockEntity = level.getBlockEntity(mutablePos);
                previousTag = blockEntity != null ? blockEntity.saveWithFullMetadata(level.registryAccess()) : null;
            } else {
                previousTag = pendingBlockEntities.get(posLong);
            }
            if (firstInDelta && previousTag != null) {
                delta.recordOldBlockEntity(posLong, previousTag.copy());
            }
            oldStates[i] = previous;
            int next = newStates[i];
            pendingBlocks.put(posLong, next);
            if (previousTag != null && Block.stateById(previous).getBlock() == Block.stateById(next).getBlock()) {
                pendingBlockEntities.put(posLong, previousTag);
                delta.setNewBlockEntity(posLong, previousTag.copy());
            } else {
                pendingBlockEntities.remove(posLong);
                delta.setNewBlockEntity(posLong, null);
            }
        }
    }

    private void applyDeltaForward(
            BlockDelta delta,
            Long2IntOpenHashMap pendingBlocks,
            Long2ObjectOpenHashMap<CompoundTag> pendingBlockEntities
    ) {
        long[] positions = delta.positions;
        int[] newStates = delta.newStates;
        Long2ObjectMap<CompoundTag> newTags = delta.newBlockEntities;
        for (int i = 0; i < positions.length; i++) {
            long posLong = positions[i];
            pendingBlocks.put(posLong, newStates[i]);
            CompoundTag tag = newTags != null ? newTags.get(posLong) : null;
            if (tag != null) {
                pendingBlockEntities.put(posLong, tag);
            } else {
                pendingBlockEntities.remove(posLong);
            }
        }
    }

    private void applyDeltaBackward(
            BlockDelta delta,
            Long2IntOpenHashMap pendingBlocks,
            Long2ObjectOpenHashMap<CompoundTag> pendingBlockEntities
    ) {
        long[] positions = delta.positions;
        int[] oldStates = delta.oldStates;
        Long2ObjectMap<CompoundTag> oldTags = delta.oldBlockEntities;
        for (int i = positions.length - 1; i >= 0; i--) {
            long posLong = positions[i];
            pendingBlocks.put(posLong, oldStates[i]);
            CompoundTag tag = oldTags != null ? oldTags.get(posLong) : null;
            if (tag != null) {
                pendingBlockEntities.put(posLong, tag);
            } else {
                pendingBlockEntities.remove(posLong);
            }
        }
    }

    private BlockDelta captureAndPasteSchematic(ServerLevel level, SchemPasteOp paste) {
        FightTeam team = paste.blue() ? Fight.getBlueTeam() : Fight.getRedTeam();
        FightSchematic schematic = team.getFightSchematic();
        schematic.setChangeRotate(paste.changeRotate());

        if (paste.clipboard() != null) {
            schematic.setSchematic(paste.schemId(), paste.clipboard());
        } else {
            SchematicNode node = SchematicNode.getSchematicNode(paste.schemId());
            if (node == null) {
                Bukkit.getLogger().log(Level.WARNING, "Could not load schematic node " + paste.schemId() + " for replay");
                return BlockDelta.EMPTY;
            }
            schematic.setSchematic(node);
        }

        Region bounds = schematic.getPasteBounds();
        if (bounds.volume() <= 0) {
            return BlockDelta.EMPTY;
        }

        BlockPos.MutableBlockPos mutablePos = new BlockPos.MutableBlockPos();
        int[] before = new int[bounds.volume()];
        Long2ObjectOpenHashMap<CompoundTag> beforeTags = null;
        int idx = 0;
        for (int x = bounds.getMinX(); x < bounds.getMaxX(); x++) {
            for (int y = bounds.getMinY(); y < bounds.getMaxY(); y++) {
                for (int z = bounds.getMinZ(); z < bounds.getMaxZ(); z++) {
                    mutablePos.set(x, y, z);
                    before[idx++] = Block.getId(level.getBlockState(mutablePos));
                    BlockEntity be = level.getBlockEntity(mutablePos);
                    if (be != null) {
                        if (beforeTags == null) {
                            beforeTags = new Long2ObjectOpenHashMap<>();
                        }
                        beforeTags.put(BlockPos.asLong(x, y, z), be.saveWithFullMetadata(level.registryAccess()));
                    }
                }
            }
        }

        schematic.pasteClipboardSync();

        LongArrayList positions = new LongArrayList();
        IntArrayList oldStates = new IntArrayList();
        IntArrayList newStates = new IntArrayList();
        Long2ObjectOpenHashMap<CompoundTag> oldBlockEntities = null;
        Long2ObjectOpenHashMap<CompoundTag> newBlockEntities = null;

        idx = 0;
        for (int x = bounds.getMinX(); x < bounds.getMaxX(); x++) {
            for (int y = bounds.getMinY(); y < bounds.getMaxY(); y++) {
                for (int z = bounds.getMinZ(); z < bounds.getMaxZ(); z++) {
                    mutablePos.set(x, y, z);
                    int prev = before[idx++];
                    int next = Block.getId(level.getBlockState(mutablePos));
                    long posLong = BlockPos.asLong(x, y, z);
                    CompoundTag prevTag = beforeTags != null ? beforeTags.get(posLong) : null;
                    BlockEntity afterBe = level.getBlockEntity(mutablePos);
                    CompoundTag nextTag = afterBe != null ? afterBe.saveWithFullMetadata(level.registryAccess()) : null;

                    if (prev != next || !Objects.equals(prevTag, nextTag)) {
                        positions.add(posLong);
                        oldStates.add(prev);
                        newStates.add(next);
                        if (prevTag != null) {
                            if (oldBlockEntities == null) {
                                oldBlockEntities = new Long2ObjectOpenHashMap<>();
                            }
                            oldBlockEntities.put(posLong, prevTag);
                        }
                        if (nextTag != null) {
                            if (newBlockEntities == null) {
                                newBlockEntities = new Long2ObjectOpenHashMap<>();
                            }
                            newBlockEntities.put(posLong, nextTag);
                        }
                    }
                }
            }
        }

        if (positions.isEmpty()) {
            return BlockDelta.EMPTY;
        }
        return new BlockDelta(positions.toLongArray(), oldStates.toIntArray(), newStates.toIntArray(), oldBlockEntities, newBlockEntities);
    }

    private void applyTeams(TeamsEvent event) {
        pasteForTeam(event.blueTeamId(), Fight.getBlueTeam());
        pasteForTeam(event.redTeamId(), Fight.getRedTeam());
    }

    private void pasteForTeam(int teamId, FightTeam fightTeam) {
        Team team = Team.byId(teamId);
        if (team == null) {
            return;
        }
        fightTeam.setPrefixAndName("§" + team.getTeamColor(), team.getTeamKuerzel());
        try {
            fightTeam.pasteTeamName();
        } catch (Exception e) {
            Bukkit.getLogger().log(Level.WARNING, "Could not paste team name " + team.getTeamKuerzel(), e);
        }
    }

    private void flushBlocks(
            ServerLevel level,
            Long2IntOpenHashMap pendingBlocks,
            Long2ObjectOpenHashMap<CompoundTag> pendingBlockEntities
    ) {
        if (pendingBlocks.isEmpty()) {
            return;
        }

        if (pendingBlocks.size() <= BULK_BLOCK_THRESHOLD) {
            int flags = Block.UPDATE_CLIENTS | Block.UPDATE_SKIP_ALL_SIDEEFFECTS;
            for (Long2IntMap.Entry entry : pendingBlocks.long2IntEntrySet()) {
                long posLong = entry.getLongKey();
                BlockPos pos = BlockPos.of(posLong);
                BlockState state = Block.stateById(entry.getIntValue());
                level.removeBlockEntity(pos);
                level.setBlock(pos, state, flags);
                restoreBlockEntity(level, pos, state, pendingBlockEntities.get(posLong));
                level.getChunkSource().blockChanged(pos);
            }
        } else {
            int flags = Block.UPDATE_SKIP_ALL_SIDEEFFECTS;
            LongOpenHashSet dirtyChunks = new LongOpenHashSet();
            for (Long2IntMap.Entry entry : pendingBlocks.long2IntEntrySet()) {
                long posLong = entry.getLongKey();
                int x = BlockPos.getX(posLong);
                int y = BlockPos.getY(posLong);
                int z = BlockPos.getZ(posLong);
                BlockPos pos = new BlockPos(x, y, z);
                BlockState state = Block.stateById(entry.getIntValue());
                level.removeBlockEntity(pos);
                level.setBlock(pos, state, flags);
                restoreBlockEntity(level, pos, state, pendingBlockEntities.get(posLong));
                dirtyChunks.add(packChunk(x >> 4, z >> 4));
            }

            LongIterator iterator = dirtyChunks.iterator();
            while (iterator.hasNext()) {
                long chunkKey = iterator.nextLong();
                int chunkX = (int) (chunkKey >> 32);
                int chunkZ = (int) chunkKey;
                for (Player player : Bukkit.getOnlinePlayers()) {
                    CraftbukkitWrapper.sendChunk(player, chunkX, chunkZ);
                }
            }
        }

        pendingBlocks.clear();
        pendingBlockEntities.clear();
    }

    private static void restoreBlockEntity(ServerLevel level, BlockPos pos, BlockState state, CompoundTag tag) {
        if (tag == null) {
            return;
        }
        BlockEntity restored = BlockEntity.loadStatic(pos, state, tag.copy(), level.registryAccess());
        if (restored != null) {
            level.setBlockEntity(restored);
        }
    }

    private static long packChunk(int chunkX, int chunkZ) {
        return ((long) chunkX << 32) | (chunkZ & 0xffffffffL);
    }

    private void freezeLiveEntityMotion() {
        for (LiveEntity live : liveEntities.values()) {
            if (live.type == EntityType.PLAYER) {
                continue;
            }
            if (!live.entity.isNoGravity()) {
                live.entity.setNoGravity(true);
            }
            if (live.vx != 0 || live.vy != 0 || live.vz != 0) {
                live.entity.setVelocity(0, 0, 0);
                live.vx = 0;
                live.vy = 0;
                live.vz = 0;
            }
        }
        refreshFrozenTntFuse();
    }

    private void refreshFrozenTntFuse() {
        for (LiveEntity live : liveEntities.values()) {
            if (live.type != EntityType.TNT) {
                continue;
            }
            ClientboundSetEntityDataPacket packet = new ClientboundSetEntityDataPacket(
                    live.entity.getEntityId(),
                    List.of(SynchedEntityData.DataValue.create(tntFuseAccessor, TNT_DEFAULT_FUSE))
            );
            for (Player player : entityServer.getPlayers()) {
                TinyProtocol.instance.sendPacket(player, packet);
            }
        }
    }

    private void syncEntities(Map<Integer, SimulatedEntity> targets, boolean normalForward) {
        Iterator<Map.Entry<Integer, LiveEntity>> it = liveEntities.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, LiveEntity> entry = it.next();
            SimulatedEntity target = targets.get(entry.getKey());
            LiveEntity live = entry.getValue();
            boolean naturalFireExpiry = normalForward && live.fireTicks == 1 && target != null && target.fireTicks == 0;
            boolean needsFireClearRespawn = target != null && live.entity.isOnFire() && target.fireTicks == 0 && !naturalFireExpiry;
            if (target == null || live.type != target.type || needsFireClearRespawn) {
                FightSystem.getHullHider().despawnREntity(live.entity);
                live.entity.die();
                it.remove();
            }
        }

        boolean freezeMotion = !normalForward;
        for (Map.Entry<Integer, SimulatedEntity> entry : targets.entrySet()) {
            int entityId = entry.getKey();
            SimulatedEntity target = entry.getValue();
            LiveEntity live = liveEntities.get(entityId);

            if (live == null) {
                live = spawnEntity(target, freezeMotion);
                if (live == null) {
                    continue;
                }
                liveEntities.put(entityId, live);
            } else {
                updateEntity(live, target, freezeMotion);
            }
        }
    }

    private LiveEntity spawnEntity(SimulatedEntity target, boolean freezeMotion) {
        Location location = new Location(Config.world, target.x, target.y, target.z, target.yaw, target.pitch);
        REntity entity;
        if (target.type == EntityType.PLAYER) {
            PlayerProfile profile = timeline.profile(target.userId);
            if (profile == null) {
                return null;
            }
            entity = new RPlayer(entityServer, profile.uuid(), profile.name(), location);
            PacketProcessor.team.addEntry(profile.name());
            entity.setGlowing(true);
        } else {
            entity = new REntity(entityServer, target.type, location);
        }

        LiveEntity live = new LiveEntity(entity, target.type);
        entity.move(target.x, target.y, target.z, target.pitch, target.yaw, target.headYaw);
        live.x = target.x;
        live.y = target.y;
        live.z = target.z;
        live.pitch = target.pitch;
        live.yaw = target.yaw;
        live.headYaw = target.headYaw;

        Pose pose = target.effectivePose();
        if (pose != Pose.STANDING) {
            entity.setPose(pose);
            live.pose = pose;
        }

        if (target.fireTicks != 0) {
            entity.setOnFire(target.fireTicks == -1);
            live.fireTicks = target.fireTicks;
        }

        if (target.type == EntityType.PLAYER && target.equipment != null) {
            for (Map.Entry<EquipmentSlot, ItemStack> itemEntry : target.equipment.entrySet()) {
                entity.setItem(itemEntry.getKey(), itemEntry.getValue());
                live.equipment.put(itemEntry.getKey(), itemEntry.getValue());
            }
        }

        if (target.type != EntityType.PLAYER) {
            entity.setNoGravity(freezeMotion);
            if (freezeMotion) {
                entity.setVelocity(0, 0, 0);
            } else {
                entity.setVelocity(target.vx, target.vy, target.vz);
                live.vx = target.vx;
                live.vy = target.vy;
                live.vz = target.vz;
            }
        }

        FightSystem.getHullHider().updateREntity(entity);
        return live;
    }

    private void updateEntity(LiveEntity live, SimulatedEntity target, boolean freezeMotion) {
        REntity entity = live.entity;

        if (live.x != target.x || live.y != target.y || live.z != target.z
                || live.pitch != target.pitch || live.yaw != target.yaw || live.headYaw != target.headYaw) {
            entity.move(target.x, target.y, target.z, target.pitch, target.yaw, target.headYaw);
            live.x = target.x;
            live.y = target.y;
            live.z = target.z;
            live.pitch = target.pitch;
            live.yaw = target.yaw;
            live.headYaw = target.headYaw;
            FightSystem.getHullHider().updateREntity(entity);
        }

        Pose pose = target.effectivePose();
        if (live.pose != pose) {
            entity.setPose(pose);
            live.pose = pose;
        }

        if (target.fireTicks != 0) {
            boolean needsRefresh = !entity.isOnFire() || target.fireTicks == -1 && live.fireTicks != -1 || target.fireTicks > live.fireTicks;
            if (needsRefresh) {
                entity.setOnFire(target.fireTicks == -1);
            }
        }
        live.fireTicks = target.fireTicks;

        if (target.type == EntityType.PLAYER && target.equipment != null) {
            for (EquipmentSlot slot : EQUIPMENT_SLOTS) {
                ItemStack targetItem = target.equipment.get(slot);
                ItemStack currentItem = live.equipment.get(slot);
                if (!Objects.equals(currentItem, targetItem)) {
                    entity.setItem(slot, targetItem != null ? targetItem : new ItemStack(Material.AIR));
                    if (targetItem != null) {
                        live.equipment.put(slot, targetItem);
                    } else {
                        live.equipment.remove(slot);
                    }
                }
            }
        }

        if (target.type != EntityType.PLAYER) {
            if (entity.isNoGravity() != freezeMotion) {
                entity.setNoGravity(freezeMotion);
            }
            if (freezeMotion) {
                if (live.vx != 0 || live.vy != 0 || live.vz != 0) {
                    entity.setVelocity(0, 0, 0);
                    live.vx = 0;
                    live.vy = 0;
                    live.vz = 0;
                }
            } else if (live.vx != target.vx || live.vy != target.vy || live.vz != target.vz) {
                entity.setVelocity(target.vx, target.vy, target.vz);
                live.vx = target.vx;
                live.vy = target.vy;
                live.vz = target.vz;
            }
        }
    }

    private void syncUi(UiState ui) {
        if (ui.bossBar != lastBossBar) {
            if (ui.bossBar != null) {
                BossBarEvent bar = ui.bossBar;
                FightUI.getInstance().setBossbar(bar.leftBlueProgress(), bar.leftRedProgress(), bar.leftBlueText(), bar.leftRedText());
            } else {
                FightUI.getInstance().setBossbar(0.5, 0.5, EMPTY_MESSAGE, EMPTY_MESSAGE);
            }
            lastBossBar = ui.bossBar;
        }

        if (!Objects.equals(ui.scoreboardTitle, lastScoreboardTitle) || !ui.scoreboardScores.equals(lastScoreboardScores)) {
            if (ui.scoreboardTitle != null) {
                FightScoreboard scoreboard = FightScoreboard.getScoreboard();
                scoreboard.setTitle(ui.scoreboardTitle);
                for (Map.Entry<String, Integer> entry : ui.scoreboardScores.entrySet()) {
                    scoreboard.addScore(entry.getKey(), entry.getValue());
                }
                lastScoreboardTitle = ui.scoreboardTitle;
                lastScoreboardScores = new LinkedHashMap<>(ui.scoreboardScores);
            } else if (lastScoreboardTitle != null) {
                FightScoreboard.getScoreboard().setTitle("");
                lastScoreboardTitle = null;
                lastScoreboardScores = Map.of();
            }
        }
    }

    private void playTransients(int fromTick, int toTick) {
        boolean playSounds = speed > 0.0 && speed <= 2.0;
        boolean playParticles = speed > 0.0 && speed <= 4.0;
        boolean playAnimations = speed > 0.0 && speed <= 2.0;
        boolean playSubtitles = speed > 0.0 && speed <= 2.0;

        for (int t = fromTick; t <= toTick; t++) {
            ReplayTick tick = timeline.tick(t);

            if (playAnimations) {
                for (EntityEvent event : tick.entityEvents()) {
                    if (event instanceof EntityAnimationEvent anim) {
                        LiveEntity live = liveEntities.get(anim.entityId());
                        if (live != null) {
                            live.entity.showAnimation(anim.animation());
                        }
                    } else if (event instanceof EntityDamageEvent dmg) {
                        LiveEntity live = liveEntities.get(dmg.entityId());
                        if (live != null) {
                            live.entity.showDamage();
                        }
                    }
                }
            }

            for (TransientEvent event : tick.transientEvents()) {
                if (event instanceof ParticleEvent particle) {
                    if (playParticles) {
                        Config.world.spawnParticle(particle.particle(), particle.x(), particle.y(), particle.z(), 1);
                    }
                } else if (event instanceof SoundEvent sound) {
                    if (playSounds) {
                        Location loc = new Location(Config.world, sound.x(), sound.y(), sound.z());
                        Config.world.playSound(loc, sound.sound(), sound.category(), sound.volume(), sound.pitch());
                    }
                } else if (event instanceof SoundAtPlayerEvent sound) {
                    if (playSounds) {
                        Fight.playSound(sound.sound(), sound.volume(), sound.pitch());
                    }
                } else if (event instanceof LegacySendEvent legacy) {
                    if (playSubtitles && legacy.type() != ChatMessageType.ACTION_BAR) {
                        BaseComponent[] text = TextComponent.fromLegacyText(legacy.message());
                        Bukkit.getOnlinePlayers().forEach(p -> BountifulWrapper.impl.sendMessage(p, legacy.type(), text));
                    }
                } else if (event instanceof ChatEvent chat) {
                    if (playSubtitles) {
                        FightSystem.getMessage().chat(chat.message().getMsg(), chat.message().getParams());
                    }
                } else if (event instanceof SystemEvent sys) {
                    if (playSubtitles) {
                        FightSystem.getMessage().broadcast(sys.message().getMsg(), sys.message().getParams());
                    }
                } else if (event instanceof SubtitleEvent subtitle) {
                    if (playSubtitles) {
                        FightUI.addSubtitle(subtitle.message().getMsg(), subtitle.message().getParams());
                    }
                } else if (event instanceof PrintWinEvent printWin) {
                    Bukkit.getOnlinePlayers().forEach(p -> {
                        p.resetTitle();
                        p.sendTitle(printWin.title(), printWin.subtitle(), 5, 40, 5);
                    });
                } else if (event instanceof WinMessageEvent win) {
                    FightTeam winner = null;
                    if (win.team() == 0x01) {
                        winner = Fight.getBlueTeam();
                    } else if (win.team() == 0x02) {
                        winner = Fight.getRedTeam();
                    }
                    FightUI.printWin(winner, win.message().getMsg(), win.message().getParams());
                }
            }
        }
    }

    public void sendHudNow() {
        hotbar.refreshPlayState();
        for (Player player : Bukkit.getOnlinePlayers()) {
            sendHudTo(player);
        }
    }

    private void sendHudTo(Player player) {
        String status;
        if (pendingSeekTarget != null) {
            status = "§6⟳";
        } else if (speed == 0.0) {
            status = "§e⏸";
        } else if (speed < 0.0) {
            status = "§c◀ " + formatSpeed(speed);
        } else if (speed > 1.0) {
            status = "§b▶▶ " + formatSpeed(speed);
        } else {
            status = "§a▶ " + formatSpeed(speed);
        }

        player.sendActionBar(buildActionBar(status, getCurrentTick(), getTotalTicks()));
    }

    static Component buildActionBar(String status, int currentTick, int totalTicks) {
        if (totalTicks <= 0) {
            return LEGACY.deserialize(status + "  §e" + formatTime(currentTick));
        }

        int total = Math.max(1, totalTicks - 1);
        double ratio = Math.clamp((double) currentTick / total, 0.0, 1.0);
        int filled = (int) Math.round(ratio * HUD_BAR_LENGTH);

        StringBuilder bar = new StringBuilder();
        for (int i = 0; i < HUD_BAR_LENGTH; i++) {
            if (i == filled || (filled == HUD_BAR_LENGTH && i == HUD_BAR_LENGTH - 1)) {
                bar.append("§f●");
            } else if (i < filled) {
                bar.append("§e━");
            } else {
                bar.append("§7━");
            }
        }

        String text = status + "  §e" + formatTime(currentTick) + " §8[" + bar + "§8] §7" + formatTime(total);
        return LEGACY.deserialize(text);
    }

    public static String formatTime(int ticks) {
        int totalSeconds = Math.max(0, ticks / 20);
        int minutes = totalSeconds / 60;
        int seconds = totalSeconds % 60;
        return String.format("%02d:%02d", minutes, seconds);
    }

    public static String formatSpeed(double speed) {
        if (speed == Math.rint(speed)) {
            return (int) speed + "x";
        }
        return speed + "x";
    }

    private static final class LiveEntity {

        final REntity entity;
        final EntityType type;
        double x;
        double y;
        double z;
        float pitch;
        float yaw;
        byte headYaw;
        double vx;
        double vy;
        double vz;
        Pose pose = Pose.STANDING;
        int fireTicks = 0;
        final EnumMap<EquipmentSlot, ItemStack> equipment;

        LiveEntity(REntity entity, EntityType type) {
            this.entity = entity;
            this.type = type;
            this.equipment = type == EntityType.PLAYER ? new EnumMap<>(EquipmentSlot.class) : null;
        }
    }
}
