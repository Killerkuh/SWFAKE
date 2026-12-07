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

package de.steamwar.techhider;

import de.steamwar.techhider.AccessPrivilegeProvider.ForPlayer;
import com.comphenix.tinyprotocol.TinyProtocol;
import it.unimi.dsi.fastutil.shorts.ShortArraySet;
import it.unimi.dsi.fastutil.shorts.ShortSets;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.network.PacketListener;
import net.minecraft.util.Mth;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.*;
import net.minecraft.network.protocol.configuration.ClientboundCodeOfConductPacket;
import net.minecraft.network.protocol.configuration.ClientboundFinishConfigurationPacket;
import net.minecraft.network.protocol.configuration.ClientboundRegistryDataPacket;
import net.minecraft.network.protocol.configuration.ClientboundResetChatPacket;
import net.minecraft.network.protocol.configuration.ClientboundSelectKnownPacks;
import net.minecraft.network.protocol.configuration.ClientboundUpdateEnabledFeaturesPacket;
import net.minecraft.network.protocol.cookie.ClientboundCookieRequestPacket;
import net.minecraft.network.protocol.game.*;
import net.minecraft.network.protocol.login.*;
import net.minecraft.network.protocol.ping.ClientboundPongResponsePacket;
import net.minecraft.network.protocol.status.ClientboundStatusResponsePacket;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.ToIntFunction;
import java.util.logging.Level;

/**
 * The TechHider follows the default-deny security principle,
 * any packet must be explicitly whitelisted or processed in a
 * way that is also compliant with the principle of default-deny.
 */
public class TechHider {
    private final Set<Class<?>> bypassingPackets;
    private final Map<Class<? extends Packet<? extends PacketListener>>, BiFunction<ForPlayer, Packet<? extends PacketListener>, Packet<? extends PacketListener>>> packetProcessors;

    private final Set<Class<?>> loggedUnhandledPackets = ConcurrentHashMap.newKeySet();
    private final ChunkHider chunkHider;

    private final AccessPrivilegeProvider privilegeProvider;

    // TODO handle packet bundle
    public TechHider(AccessPrivilegeProvider privilegeProvider) {
        this.chunkHider = new ChunkHider();
        this.privilegeProvider = privilegeProvider;

        this.bypassingPackets = new HashSet<>(List.of(
                // --- 4.1.x Status Protocol ---
                ClientboundStatusResponsePacket.class, // 4.1.1 Status Response

                // --- 5.1.x Login Protocol ---
                ClientboundLoginDisconnectPacket.class, // 5.1.1 Disconnect
                ClientboundHelloPacket.class, // 5.1.2 Encryption Request
                ClientboundLoginFinishedPacket.class, // 5.1.3 Login Success
                ClientboundLoginCompressionPacket.class, // 5.1.4 Set Compression
                ClientboundCustomQueryPacket.class, // 5.1.5 Login Plugin Request
                ClientboundCookieRequestPacket.class, // 5.1.6 Cookie Request

                // --- 6.1.x Configuration Protocol ---
                ClientboundSelectKnownPacks.class, ClientboundCustomPayloadPacket.class, // 6.1.2 Clientbound Plugin Message
                ClientboundFinishConfigurationPacket.class, // 6.1.4 Finish Configuration
                ClientboundKeepAlivePacket.class, // 6.1.5 Clientbound Keep Alive
                ClientboundPingPacket.class, // 6.1.6 Ping
                ClientboundRegistryDataPacket.class, // 6.1.8 Registry Data
                ClientboundResourcePackPopPacket.class, // 6.1.9 Remove Resource Pack
                ClientboundResourcePackPushPacket.class, // 6.1.10 Add Resource Pack
                ClientboundStoreCookiePacket.class, // 6.1.11 Store Cookie
                ClientboundTransferPacket.class, // 6.1.12 Transfer
                ClientboundUpdateEnabledFeaturesPacket.class, // 6.1.13 Feature Flags
                ClientboundCustomReportDetailsPacket.class, // 6.1.16 Custom Report Details
                ClientboundServerLinksPacket.class, // 6.1.17 Server Links
                ClientboundSystemChatPacket.class, // 6.1.18/19 Dialogs are often handled via System Chat or Custom
                // Payloads
                ClientboundServerDataPacket.class, // 6.1.20 Code of Conduct is usually in Server Data
                ClientboundCodeOfConductPacket.class, // Code of Conduct (configuration)
                ClientboundResetChatPacket.class, // Reset Chat (configuration)

                // --- 7.1.x Play Protocol ---

                // --- Safe packets; Not involved with a critical subdomain ---
                ClientboundBundleDelimiterPacket.class, // 7.1.1 Bundle Delimiter
                ClientboundGameRuleValuesPacket.class, // Game Rule Values
                ClientboundLowDiskSpaceWarningPacket.class, // Low Disk Space Warning
                ClientboundPostEffectsPacket.class, // Post Effects: camera shaders
                ClientboundBossEventPacket.class, // 7.1.10 Boss Bar
                ClientboundChangeDifficultyPacket.class, // 7.1.11 Change Difficulty
                ClientboundClearTitlesPacket.class, // 7.1.15 Clear Titles
                ClientboundCommandSuggestionsPacket.class, // 7.1.16 Command Suggestions Response
                ClientboundCommandsPacket.class, // 7.1.17 Commands
                ClientboundCookieRequestPacket.class, // 7.1.22 Cookie Request (play)
                ClientboundCooldownPacket.class, // 7.1.23 Set Cooldown
                ClientboundCustomChatCompletionsPacket.class, // 7.1.24 Chat Suggestions
                ClientboundDeleteChatPacket.class, // 7.1.32 Delete Message
                ClientboundDisconnectPacket.class, // 7.1.33 Disconnect (play)
                ClientboundDisguisedChatPacket.class, // 7.1.34 Disguised Chat Message
                ClientboundGameEventPacket.class, // 7.1.39 Game Event (like ElderGuardian effect, rain, thunder, etc.)
                ClientboundMountScreenOpenPacket.class, // 7.1.41 Open Mount Screen: entity id based container.
                ClientboundInitializeBorderPacket.class, // 7.1.43 Initialize World Border
                ClientboundKeepAlivePacket.class, // 7.1.44 Clientbound Keep Alive (play)
                ClientboundLoginPacket.class, // 7.1.49 Login (play)
                ClientboundMerchantOffersPacket.class, // 7.1.51 Merchant Offers
                ClientboundOpenBookPacket.class, // 7.1.57 Open Book
                ClientboundOpenScreenPacket.class, // 7.1.58 Open Screen
                ClientboundPingPacket.class, // 7.1.60 Ping (play)
                ClientboundPlaceGhostRecipePacket.class, // 7.1.62 Place Ghost Recipe
                ClientboundPlayerAbilitiesPacket.class, // 7.1.63 Player Abilities (clientbound)
                ClientboundPlayerChatPacket.class, // 7.1.64 Player Chat Message
                ClientboundPlayerCombatEndPacket.class, // 7.1.65 End Combat
                ClientboundPlayerCombatEnterPacket.class, // 7.1.66 Enter Combat
                ClientboundPlayerLookAtPacket.class, // 7.1.70 Look At (Player owning channel)
                ClientboundPlayerPositionPacket.class, // 7.1.71 Synchronize Player Position (Player owning the channel)
                ClientboundPlayerRotationPacket.class, // 7.1.72 Player Rotation (Player owning the channel)
                ClientboundRecipeBookAddPacket.class, // 7.1.73 Recipe Book Add
                ClientboundRecipeBookRemovePacket.class, // 7.1.74 Recipe Book Remove
                ClientboundRecipeBookSettingsPacket.class, // 7.1.75 Recipe Book Settings
                ClientboundResetScorePacket.class, // 7.1.78 Reset Score
                ClientboundResourcePackPopPacket.class, // 7.1.79 Remove Resource Pack (play)
                ClientboundResourcePackPushPacket.class, // 7.1.80 Add Resource Pack (play)
                ClientboundRespawnPacket.class, // 7.1.81 Respawn
                ClientboundSelectAdvancementsTabPacket.class, // 7.1.84 Select Advancements Tab
                ClientboundServerDataPacket.class, // 7.1.85 Server Data
                ClientboundSetActionBarTextPacket.class, // 7.1.86 Set Action Bar Text
                ClientboundSetBorderCenterPacket.class, // 7.1.87 Set Border Center
                ClientboundSetBorderLerpSizePacket.class, // 7.1.88 Set Border Lerp Size
                ClientboundSetBorderSizePacket.class, // 7.1.89 Set Border Size
                ClientboundSetBorderWarningDelayPacket.class, // 7.1.90 Set Border Warning Delay
                ClientboundSetBorderWarningDistancePacket.class, // 7.1.91 Set Border Warning Distance
                ClientboundSetCameraPacket.class, // 7.1.92 Set Camera
                ClientboundSetChunkCacheRadiusPacket.class, // 7.1.94 Set Render Distance
                ClientboundSetCursorItemPacket.class, // 7.1.95 Set Cursor Item
                ClientboundSetDefaultSpawnPositionPacket.class, // 7.1.96 Set Default Spawn Position
                ClientboundSetDisplayObjectivePacket.class, // 7.1.97 Display Objective
                ClientboundSetExperiencePacket.class, // 7.1.102 Set Experience
                ClientboundSetHealthPacket.class, // 7.1.103 Set Health, Saturation and food (Player owning the channel)
                ClientboundSetHeldSlotPacket.class, // 7.1.104 Set Held Item (Player owning the channel)
                ClientboundSetObjectivePacket.class, // 7.1.105 Update Objectives
                ClientboundSetPlayerInventoryPacket.class, // 7.1.107 Set Player Inventory Slot (Player owning the channel)
                ClientboundSetPlayerTeamPacket.class, // 7.1.108 Update Teams
                ClientboundSetScorePacket.class, // 7.1.109 Update Score
                ClientboundSetSimulationDistancePacket.class, // 7.1.110 Set Simulation Distance
                ClientboundSetSubtitleTextPacket.class, // 7.1.111 Set Subtitle Text
                ClientboundSetTimePacket.class, // 7.1.112 Update Time
                ClientboundSetTitleTextPacket.class, // 7.1.113 Set Title Text
                ClientboundSetTitlesAnimationPacket.class, // 7.1.114 Set Title Animation Times
                ClientboundStartConfigurationPacket.class, // 7.1.117 Start Configuration
                ClientboundStoreCookiePacket.class, // 7.1.119 Store Cookie (play)
                ClientboundSystemChatPacket.class, // 7.1.120 System Chat Message
                ClientboundTabListPacket.class, // 7.1.121 Set Tab List Header And Footer
                ClientboundTickingStatePacket.class, // 7.1.126 Set Ticking State
                ClientboundTickingStepPacket.class, // 7.1.127 Step Tick
                ClientboundTransferPacket.class, // 7.1.128 Transfer (play)
                ClientboundUpdateAdvancementsPacket.class, // 7.1.129 Update Advancements
                ClientboundUpdateRecipesPacket.class, // 7.1.132 Update Recipes
                ClientboundCustomReportDetailsPacket.class, // 7.1.135 Custom Report Details
                ClientboundServerLinksPacket.class, // 7.1.136 Server Links
                ClientboundClearDialogPacket.class, // 7.1.138 Clear Dialog (play)
                ClientboundShowDialogPacket.class, // 7.1.139 Show Dialog (play)

                // --- Mostly safe packets; Are involved with critical subdomain, but in not critical way ---
                ClientboundBlockChangedAckPacket.class, // 7.1.5 Acknowledge Block Change
                ClientboundChunkBatchFinishedPacket.class, // 7.1.12 Chunk Batch Finished (Delimiter)
                ClientboundChunkBatchStartPacket.class, // 7.1.13 Chunk Batch Start (Delimiter)
                ClientboundAwardStatsPacket.class, // 7.1.4 Award Statistics: the player's own statistics
                ClientboundDebugSamplePacket.class, // 7.1.28 Debug Sample: server tick timings
                ClientboundPongResponsePacket.class, // Ping Response: answer to the client's own ping
                ClientboundChunksBiomesPacket.class, // 7.1.14 Chunk Biomes
                ClientboundContainerClosePacket.class, // 7.1.18 Close Container
                ClientboundSetChunkCacheCenterPacket.class, // 7.1.93 Set Center Chunk
                ClientboundForgetLevelChunkPacket.class, // 7.1.38 Unload Chunk
                ClientboundUpdateTagsPacket.class, // 7.1.133 Update Tags (play)
                // 7.1.76 Remove Entities: must not be filtered, otherwise Player#hideEntity leaves ghosts on the client.
                // Entities that are already gone from the world pass the entity checks anyway, so no additional information is leaked.
                ClientboundRemoveEntitiesPacket.class,
                ClientboundPlayerInfoRemovePacket.class, // 7.1.68 Player Info Remove
                ClientboundPlayerInfoUpdatePacket.class, // 7.1.69 Player Info Update
                ClientboundMoveVehiclePacket.class, // 7.1.56 Move Vehicle (vehicle the player is in)
                ClientboundStopSoundPacket.class, // 7.1.118 Stop Sound: sound state side channel

                ClientboundLightUpdatePacket.class, // 7.1.48 Update Light

                ClientboundContainerSetContentPacket.class, // 7.1.19 Set Container Content
                ClientboundContainerSetDataPacket.class, // 7.1.20 Set Container Property
                ClientboundContainerSetSlotPacket.class // 7.1.21 Set Container Slot
        ));

        BiFunction<ForPlayer, Packet<? extends PacketListener>, Packet<? extends PacketListener>> tossPacket = (access, packet) -> null;
        Map<Class<? extends Packet<? extends PacketListener>>, BiFunction<ForPlayer, Packet<? extends PacketListener>, Packet<? extends PacketListener>>> processors = new HashMap<>();

        // --- Entity packets -
        // 7.1.2 Spawn Entity: entity type and position can reveal hidden contraptions.
        processors.put(ClientboundAddEntityPacket.class, (access, packet) -> this.processAddEntityPacket(access, (ClientboundAddEntityPacket) packet));
        // 7.1.3 Entity Animation: entity id based signal, keep blocked until entity visibility is modeled.
        processors.put(ClientboundAnimatePacket.class, this.buildEntityPacketProcessor(ClientboundAnimatePacket::getId));
        // Swing Animation: entity id based signal.
        processors.put(ClientboundSwingAnimationPacket.class, this.buildEntityPacketProcessor(ClientboundSwingAnimationPacket::entityId));
        // 7.1.35 Entity Event: entity id based signal.
        processors.put(ClientboundEntityEventPacket.class, this.<ClientboundEntityEventPacket>buildEntityPacketProcessor(packet -> packet.entityId));
        // 7.1.36 Teleport Entity: entity id and absolute position.
        processors.put(ClientboundTeleportEntityPacket.class, this.buildEntityPacketProcessor(ClientboundTeleportEntityPacket::id));
        // 7.1.42 Hurt Animation: entity id based signal.
        processors.put(ClientboundHurtAnimationPacket.class, this.buildEntityPacketProcessor(ClientboundHurtAnimationPacket::id));
        // 7.1.100 Set Entity Velocity: entity id and movement.
        processors.put(ClientboundSetEntityMotionPacket.class, this.buildEntityPacketProcessor(ClientboundSetEntityMotionPacket::id));
        // 7.1.101 Set Equipment: entity equipment can reveal wargear.
        processors.put(ClientboundSetEquipmentPacket.class, this.buildEntityPacketProcessor(ClientboundSetEquipmentPacket::getEntity));
        // 7.1.106 Set Passengers: entity relationship signal.
        processors.put(ClientboundSetPassengersPacket.class, this.buildEntityPacketProcessor(ClientboundSetPassengersPacket::getVehicle));
        // 7.1.130 Update Attributes: entity id and attribute state.
        processors.put(ClientboundUpdateAttributesPacket.class, this.buildEntityPacketProcessor(ClientboundUpdateAttributesPacket::getEntityId));
        // 7.1.131 Entity Effect: entity id and effect state.
        processors.put(ClientboundUpdateMobEffectPacket.class, this.buildEntityPacketProcessor(ClientboundUpdateMobEffectPacket::getEntityId));
        // 7.1.77 Remove Entity Effect: entity id and effect state.
        processors.put(ClientboundRemoveMobEffectPacket.class, this.buildEntityPacketProcessor(ClientboundRemoveMobEffectPacket::entityId));
        // 7.1.98 Set Entity Metadata: entity state can reveal blocks/items/displays.
        processors.put(ClientboundSetEntityDataPacket.class, this.buildEntityPacketProcessor(ClientboundSetEntityDataPacket::id));
        // 7.1.26 Damage Event: entity ids and damage source location can leak hide activity.
        processors.put(ClientboundDamageEventPacket.class, this.buildEntityPacketProcessor(ClientboundDamageEventPacket::entityId));
        // 7.1.54 Move Minecart Along Track: entity path and position signal.
        processors.put(ClientboundMoveMinecartPacket.class, this.buildEntityPacketProcessor(ClientboundMoveMinecartPacket::entityId));
        // 7.1.124 Synchronize Vehicle Position: entity/vehicle position.
        processors.put(ClientboundEntityPositionSyncPacket.class, this.buildEntityPacketProcessor(ClientboundEntityPositionSyncPacket::id));
        // 7.1.134 Projectile Power: projectile/entity signal.
        processors.put(ClientboundProjectilePowerPacket.class, this.buildEntityPacketProcessor(ClientboundProjectilePowerPacket::getId));
        // 7.1.123 Pickup Item: item/entity ids and pickup activity.
        processors.put(ClientboundTakeItemEntityPacket.class, this.buildEntityPacketProcessor(ClientboundTakeItemEntityPacket::getItemId));
        // 7.1.67 Combat Death: entity/player ids and death message context.
        processors.put(ClientboundPlayerCombatKillPacket.class, this.buildEntityPacketProcessor(ClientboundPlayerCombatKillPacket::playerId));
        // 7.1.52/53/55 Update Entity Position/Rotation: entity id and movement signal.
        processors.put(ClientboundMoveEntityPacket.class, (access, packet) -> this.processMoveEntityPacket(access, (ClientboundMoveEntityPacket) packet));
        processors.put(ClientboundMoveEntityPacket.Pos.class, (access, packet) -> this.processMoveEntityPacket(access, (ClientboundMoveEntityPacket.Pos) packet));
        processors.put(ClientboundMoveEntityPacket.Rot.class, (access, packet) -> this.processMoveEntityPacket(access, (ClientboundMoveEntityPacket.Rot) packet));
        processors.put(ClientboundMoveEntityPacket.PosRot.class, (access, packet) -> this.processMoveEntityPacket(access, (ClientboundMoveEntityPacket.PosRot) packet));

        // 7.1.82 Set Head Rotation: entity id and rotation.
        processors.put(ClientboundRotateHeadPacket.class, (access, packet) -> this.processRotateHeadPacket(access, (ClientboundRotateHeadPacket) packet));
        // 7.1.99 Link Entities: entity relationship signal.
        processors.put(ClientboundSetEntityLinkPacket.class, (access, packet) -> this.processSetEntityLinkPacket(access, (ClientboundSetEntityLinkPacket) packet));

        // --- Block entity packets ---
        // 7.1.7 Block Entity Data: currently filtered by block position and allowed tile-entity actions.
        processors.put(ClientboundBlockEntityDataPacket.class, (access, packet) -> processBlockEntityDataPacket(access, (ClientboundBlockEntityDataPacket) packet));
        // 7.1.122 Tag Query Response: block-entity query result.
        processors.put(ClientboundTagQueryPacket.class, tossPacket);

        // --- Block packets ---
        // 7.1.6 Set Block Destroy Stage: block position and mining progress can reveal activity.
        processors.put(ClientboundBlockDestructionPacket.class, (access, packet) -> proccessBlockDestructionPacket(access, (ClientboundBlockDestructionPacket) packet));
        // 7.1.8 Block Action: currently filtered by block position.
        processors.put(ClientboundBlockEventPacket.class, (access, packet) -> processBlockEventPacket(access, (ClientboundBlockEventPacket) packet));
        // 7.1.9 Block Update: currently filtered/obfuscated by block position and block id.
        processors.put(ClientboundBlockUpdatePacket.class, (access, packet) -> processBlockUpdatePacket(access, (ClientboundBlockUpdatePacket) packet));

        // --- Chunk packets ---
        // 7.1.45 Chunk Data and Update Light: currently filtered/obfuscated by chunk data processor.
        processors.put(ClientboundLevelChunkWithLightPacket.class, (access, packet) -> processChunkWithLight(access, (ClientboundLevelChunkWithLightPacket) packet));

        // --- Section packets ---
        // 7.1.83 Update Section Blocks: currently filtered/obfuscated by section block processor.
        processors.put(ClientboundSectionBlocksUpdatePacket.class, (access, packet) -> processSectionUpdate(access, (ClientboundSectionBlocksUpdatePacket) packet));

        // --- Particle packets ---
        // 7.1.47 Particle: particle type and position can reveal hidden machinery.
        processors.put(ClientboundLevelParticlesPacket.class, (access, packet) -> processLevelParticlesPacket(access, (ClientboundLevelParticlesPacket) packet));

        // --- Sound packets ---
        // 7.1.115 Entity Sound Effect: entity id and sound.
        processors.put(ClientboundSoundEntityPacket.class, this.buildEntityPacketProcessor(ClientboundSoundEntityPacket::getId));
        // 7.1.116 Sound Effect: sound type and position.
        processors.put(ClientboundSoundPacket.class, this.<ClientboundSoundPacket>buildPositionBasedPacketProcessor(packet -> {
            return new BlockPos.MutableBlockPos(packet.getX(), packet.getY(), packet.getZ()).immutable();
        }));

        // --- Others ---
        // 7.1.137 Waypoint: world/entity tracking signal.
        processors.put(ClientboundTrackedWaypointPacket.class, tossPacket);
        // 7.1.50 Map Data: map pixels/icons can reveal player/world state.
        processors.put(ClientboundMapItemDataPacket.class, tossPacket);
        // 7.1.46 World Event: block position/event id can leak activity.
        processors.put(ClientboundLevelEventPacket.class, buildPositionBasedPacketProcessor(ClientboundLevelEventPacket::getPos));
        // 7.1.59 Open Sign Editor: block position.
        // Add Transient Block: block state at a position.
        processors.put(ClientboundAddTransientBlockPacket.class, buildPositionBasedPacketProcessor(ClientboundAddTransientBlockPacket::getPos));
        processors.put(ClientboundOpenSignEditorPacket.class, buildPositionBasedPacketProcessor(ClientboundOpenSignEditorPacket::pos));
        // 7.1.37 Explosion: position, affected blocks, and knockback can reveal TNT/tech.
        processors.put(ClientboundExplodePacket.class, (access, rawPacket) -> {
            ClientboundExplodePacket packet = (ClientboundExplodePacket) rawPacket;
            Vec3 pos = packet.center();
            int blockX = Mth.floor(pos.x);
            int blockY = Mth.floor(pos.y);
            int blockZ = Mth.floor(pos.z);


            return proccessPositionBasedPacket(access, blockX, blockY, blockZ, packet);
        });

        this.packetProcessors = processors;

        TinyProtocol.instance.addGlobalClientboundFilter((player, rawPacket) -> {
            try {
                // Resolved lazily (login packets arrive before the player is known) and once per outer packet
                AccessHolder access = new AccessHolder(player);

                if (rawPacket instanceof ClientboundBundlePacket bundlePacket) {
                    List<Packet<? super ClientGamePacketListener>> processedPackets = new ArrayList<>();

                    for (Packet<? super ClientGamePacketListener> packet : bundlePacket.subPackets()) {
                        Packet<? super ClientGamePacketListener> processedPacket = (Packet<? super ClientGamePacketListener>) processPacket(access, packet);

                        if (processedPacket != null) {
                            processedPackets.add(processedPacket);
                        }
                    }

                    return new ClientboundBundlePacket(processedPackets);
                } else {
                    return processPacket(access, rawPacket);
                }
            } catch (Throwable t) {
                t.printStackTrace();
                return null;
            }
        });

        TinyProtocol.instance.addFilter(ServerboundUseItemOnPacket.class, (p, packet) -> privilegeProvider.isPlayerPrivilegedToPerformAction(p) ? packet : null);
        TinyProtocol.instance.addFilter(ServerboundInteractPacket.class, (p, packet) -> privilegeProvider.isPlayerPrivilegedToPerformAction(p) ? packet : null);
    }

    private final class AccessHolder {
        private final Player player;
        private ForPlayer access;

        private AccessHolder(Player player) {
            this.player = player;
        }

        private ForPlayer get() {
            if (access == null) {
                access = privilegeProvider.forPlayer(player);
            }
            return access;
        }
    }

    private Packet<?> processPacket(AccessHolder access, Packet<?> packet) {
        if (bypassingPackets.contains(packet.getClass())) {
            return packet;
        }

        BiFunction<ForPlayer, Packet<? extends PacketListener>, Packet<? extends PacketListener>> processor = packetProcessors.get(packet.getClass());
        if (processor != null) {
            return processor.apply(access.get(), packet);
        } else {
            if (loggedUnhandledPackets.add(packet.getClass())) {
                Bukkit.getLogger().log(Level.WARNING, "[TechHider] Dropping unhandled packet type " + packet.getClass().getName());
            }
            return null;
        }
    }

    private Packet<? extends PacketListener> processAddEntityPacket(ForPlayer access, ClientboundAddEntityPacket packet) {
        if (access.canAccessEntitySpawn(packet.getId(), Mth.floor(packet.getX()), Mth.floor(packet.getY()), Mth.floor(packet.getZ()))) {
            return packet;
        } else {
            return null;
        }
    }

    private Packet<? extends PacketListener> processEntityPacket(ForPlayer access, int entityId, Packet<? extends PacketListener> packet) {
        if (access.canAccessEntity(entityId)) {
            return packet;
        } else {
            return null;
        }
    }

    private <TTargetPacket extends Packet<?>> BiFunction<ForPlayer, Packet<? extends PacketListener>, Packet<? extends PacketListener>> buildEntityPacketProcessor(ToIntFunction<TTargetPacket> entityIdExtractor) {
        return (access, rawPacket) -> {
            TTargetPacket packet = (TTargetPacket) rawPacket;
            return processEntityPacket(access, entityIdExtractor.applyAsInt(packet), packet);
        };
    }

    private Packet<?> processMoveEntityPacket(ForPlayer access, ClientboundMoveEntityPacket packet) {
        if (access.canAccessEntity(packet.entityId)) {
            return packet;
        } else {
            return null;
        }
    }

    private Packet<?> processRotateHeadPacket(ForPlayer access, ClientboundRotateHeadPacket packet) {
        if (access.canAccessEntity(packet.entityId)) {
            return packet;
        } else {
            return null;
        }
    }

    public Packet<?> processSetEntityLinkPacket(ForPlayer access, ClientboundSetEntityLinkPacket packet) {
        int fromEntityId = packet.getSourceId();
        int toEntityId = packet.getDestId();

        if (access.canAccessEntity(fromEntityId) && access.canAccessEntity(toEntityId)) {
            return packet;
        } else {
            return null;
        }
    }

    private Packet<?> processBlockEventPacket(ForPlayer access, ClientboundBlockEventPacket packet) {
        BlockPos blockPos = packet.getPos();
        Block block = packet.getBlock();
        int blockX = blockPos.getX();
        int blockY = blockPos.getY();
        int blockZ = blockPos.getZ();

        if (access.canAccessPosition(blockX, blockY, blockZ) && access.canAccessBlock(blockX, blockY, blockZ, block)) {
            return packet;
        } else {
            return null;
        }
    }

    private Packet<?> processBlockUpdatePacket(ForPlayer access, ClientboundBlockUpdatePacket packet) {
        BlockPos blockPos = packet.getPos();
        BlockState blockState = packet.getBlockState();
        Block block = blockState.getBlock();
        int blockX = blockPos.getX();
        int blockY = blockPos.getY();
        int blockZ = blockPos.getZ();

        if (access.canAccessPosition(blockX, blockY, blockZ) && access.canAccessBlock(blockX, blockY, blockZ, block) && access.canAccessBlockState(blockX, blockY, blockZ, blockState)) {
            return packet;
        } else if (access.canAccessPosition(blockX, blockY, blockZ)) {
            return new ClientboundBlockUpdatePacket(blockPos, access.getObfuscation(blockX, blockY, blockZ));
        } else {
            return null;
        }
    }

    private Packet<?> processBlockEntityDataPacket(ForPlayer access, ClientboundBlockEntityDataPacket packet) {
        BlockPos blockPos = packet.getPos();
        BlockEntityType<?> blockEntityType = packet.getType();
        int blockX = blockPos.getX();
        int blockY = blockPos.getY();
        int blockZ = blockPos.getZ();

        if (access.canAccessPosition(blockX, blockY, blockZ) && access.canAccessBlockEntity(blockX, blockY, blockZ, blockEntityType)) {
            return packet;
        } else {
            return null;
        }
    }

    private Packet<?> proccessBlockDestructionPacket(ForPlayer access, ClientboundBlockDestructionPacket packet) {
        BlockPos blockPos = packet.getPos();
        int entityBreakingBlockId = packet.getId();

        if (access.canAccessEntity(entityBreakingBlockId) && access.canAccessPosition(blockPos.getX(), blockPos.getY(), blockPos.getZ())) {
            return packet;
        } else {
            return null;
        }
    }

    private ClientboundSectionBlocksUpdatePacket processSectionUpdate(ForPlayer access, ClientboundSectionBlocksUpdatePacket packet) {
        SectionPos sectionPos = packet.sectionPos;
        short[] oldPos = packet.positions;
        BlockState[] oldStates = packet.states;

        List<Short> filteredPos = new ArrayList<>(oldPos.length);
        List<BlockState> filteredStates = new ArrayList<>(oldStates.length);

        for (int i = 0; i < oldPos.length; i++) {
            short posShort = oldPos[i];
            BlockState state = oldStates[i];
            Block block = state.getBlock();

            int worldX = sectionPos.relativeToBlockX(posShort);
            int worldY = sectionPos.relativeToBlockY(posShort);
            int worldZ = sectionPos.relativeToBlockZ(posShort);

            if (access.canAccessPosition(worldX, worldY, worldZ) && access.canAccessBlock(worldX, worldY, worldZ, block) && access.canAccessBlockState(worldX, worldY, worldZ, state)) {
                filteredPos.add(posShort);
                filteredStates.add(state);
            } else if (access.canAccessPosition(worldX, worldY, worldZ)) {
                filteredPos.add(posShort);
                filteredStates.add(access.getObfuscation(worldX, worldY, worldZ));
            }
        }

        if (filteredStates.isEmpty()) {
            return null;
        }

        short[] newPos = new short[filteredPos.size()];
        for (int i = 0; i < newPos.length; i++) {
            newPos[i] = filteredPos.get(i);
        }

        BlockState[] newStates = filteredStates.toArray(new BlockState[0]);

        return new ClientboundSectionBlocksUpdatePacket(sectionPos, ShortSets.unmodifiable(new ShortArraySet(newPos)), newStates);
    }

    private Packet<?> processLevelParticlesPacket(ForPlayer access, ClientboundLevelParticlesPacket packet) {
        int blockX = Mth.floor(packet.x());
        int blockY = Mth.floor(packet.y());
        int blockZ = Mth.floor(packet.z());

        if (access.canAccessPosition(blockX, blockY, blockZ)) {
            return packet;
        } else {
            return null;
        }
    }

    private ClientboundLevelChunkWithLightPacket processChunkWithLight(ForPlayer access, ClientboundLevelChunkWithLightPacket packet) {
        if (access.canAccessAllDataWithinChunk(packet.x(), packet.z())) {
            return packet;
        } else {
            return chunkHider.processLevelChunkWithLightPacket(access, packet);
        }
    }

    private Packet<? extends PacketListener> proccessPositionBasedPacket(ForPlayer access, int blockX, int blockY, int blockZ, Packet<? extends PacketListener> packet) {
        if (access.canAccessPosition(blockX, blockY, blockZ)) {
            return packet;
        } else {
            return null;
        }
    }

    private <TTargetPacket extends Packet<?>> BiFunction<ForPlayer, Packet<?>, Packet<?>> buildPositionBasedPacketProcessor(Function<TTargetPacket, BlockPos> positionExtractor) {
        return (access, rawPacket) -> {
            TTargetPacket packet = (TTargetPacket) rawPacket;
            BlockPos pos = positionExtractor.apply(packet);
            int blockX = pos.getX();
            int blockY = pos.getY();
            int blockZ = pos.getZ();

            return proccessPositionBasedPacket(access, blockX, blockY, blockZ, packet);
        };
    }
}
