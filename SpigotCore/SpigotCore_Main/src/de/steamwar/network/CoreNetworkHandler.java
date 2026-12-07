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

package de.steamwar.network;

import com.mojang.authlib.properties.Property;
import de.steamwar.core.BountifulWrapper;
import de.steamwar.core.Core;
import de.steamwar.network.handlers.InventoryHandler;
import de.steamwar.network.packets.PacketHandler;
import de.steamwar.network.packets.common.PlayerSkinRequestPacket;
import de.steamwar.network.packets.common.PlayerSkinResponsePacket;
import de.steamwar.network.packets.server.*;
import de.steamwar.sql.BauweltMember;
import de.steamwar.sql.SteamwarUser;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

public class CoreNetworkHandler extends PacketHandler {

    public CoreNetworkHandler() {
        super();
        new InventoryHandler().register();
    }

    @Handler
    public void handleBaumemberUpdatePacket(BaumemberUpdatePacket packet) {
        BauweltMember.clear();
    }

    @Handler
    public void handleCloseInventoryPacket(CloseInventoryPacket packet) {
        Player player = Bukkit.getPlayer(SteamwarUser.byId(packet.getPlayerId()).getUUID());
        if (player != null) {
            player.closeInventory();
        }
    }

    @Handler
    public void handleInventoryPacket(InventoryPacket packet) {
        InventoryHandler.handleInventoryPacket(packet);
    }

    @Handler
    public void handleAnvilPacket(AnvilInventoryPacket packet) {
        InventoryHandler.handleAnvilInventoryPacket(packet);
    }

    @Handler
    public void handlePingPacket(PingPacket packet) {
        UUID uuid = SteamwarUser.byId(packet.getId()).getUUID();
        if (Bukkit.getPlayer(uuid) != null) {
            Player player = Bukkit.getPlayer(uuid);
            BountifulWrapper.impl.playPling(player);
        }
    }

    @Handler
    public void handleLocaleChange(LocaleInvalidationPacket packet) {
        SteamwarUser.invalidate(packet.getPlayerId());
    }

    public static final Map<UUID, Property> SKIN_DATA_PROMISES = new LinkedHashMap<UUID, Property>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<UUID, Property> eldest) {
            return size() > 100;
        }
    };

    private static final Map<UUID, Byte> SKIN_PARTS = new LinkedHashMap<UUID, Byte>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<UUID, Byte> eldest) {
            return size() > 100;
        }
    };

    private static final Map<UUID, List<Runnable>> SKIN_LISTENERS = new ConcurrentHashMap<>();
    private static final int SKIN_REQUEST_RETRIES = 3;
    private static final long SKIN_REQUEST_RETRY_DELAY = 400;

    /**
     * Returns the cached skin of the given player and requests it from the proxy if it is not known yet.
     * Until the skin has been received, the returned property has no value.
     */
    public static Property getSkin(UUID uuid) {
        return SKIN_DATA_PROMISES.computeIfAbsent(uuid, __ -> {
            requestSkin(uuid, SKIN_REQUEST_RETRIES);
            return new Property("textures", null, null);
        });
    }

    /**
     * Returns the skin layers the given player has enabled, all layers until the skin has been received.
     */
    public static byte getSkinParts(UUID uuid) {
        return SKIN_PARTS.getOrDefault(uuid, (byte) 0x7F);
    }

    private static void requestSkin(UUID uuid, int retries) {
        NetworkSender.sendOrQueue(new PlayerSkinRequestPacket(uuid));
        if (retries <= 0) return;

        // The proxy does not answer if the skin could not be fetched (e.g. rate limited), so retry while someone still waits for it
        Bukkit.getScheduler().runTaskLater(Core.getInstance(), () -> {
            Property skin = SKIN_DATA_PROMISES.get(uuid);
            if (skin != null && skin.value() != null) return;
            if (!SKIN_LISTENERS.containsKey(uuid)) return;

            SKIN_DATA_PROMISES.putIfAbsent(uuid, new Property("textures", null, null));
            requestSkin(uuid, retries - 1);
        }, SKIN_REQUEST_RETRY_DELAY);
    }

    /**
     * Runs the given callback on the main thread once the skin of the given player has been received.
     */
    public static void onSkinReceived(UUID uuid, Runnable callback) {
        SKIN_LISTENERS.computeIfAbsent(uuid, __ -> new CopyOnWriteArrayList<>()).add(callback);
    }

    @Handler
    public void handlePlayerSkinResponse(PlayerSkinResponsePacket packet) {
        if (!SKIN_DATA_PROMISES.containsKey(packet.getUuid()) && !SKIN_LISTENERS.containsKey(packet.getUuid())) return;
        SKIN_DATA_PROMISES.put(packet.getUuid(), new Property("textures", packet.getSkin(), packet.getSignature()));
        SKIN_PARTS.put(packet.getUuid(), packet.getSkinParts());

        Bukkit.getScheduler().runTask(Core.getInstance(), () -> {
            List<Runnable> listeners = SKIN_LISTENERS.remove(packet.getUuid());
            if (listeners != null) listeners.forEach(Runnable::run);
        });
    }
}
