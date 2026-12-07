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

package de.steamwar.entity;

import com.comphenix.tinyprotocol.TinyProtocol;
import de.steamwar.core.Core;
import net.minecraft.network.protocol.game.ServerboundAttackPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.stream.Collectors;


public class REntityServer implements Listener {

    private final ConcurrentHashMap<Integer, REntity> entityMap = new ConcurrentHashMap<>();
    private final HashMap<Player, Location> lastLocation = new HashMap<>();

    private final Set<Player> playersThatClicked = Collections.synchronizedSet(new HashSet<>());

    private final BiFunction<Player, ServerboundInteractPacket, Object> interactFilter = (player, packet) -> onAction(player, packet, packet.entityId(), REntityAction.INTERACT);
    private final BiFunction<Player, ServerboundAttackPacket, Object> attackFilter = (player, packet) -> onAction(player, packet, packet.entityId(), REntityAction.ATTACK);

    private Object onAction(Player player, Object packet, int entityId, REntityAction action) {
        REntity entity = entityMap.get(entityId);
        if (entity == null) return packet;

        if (playersThatClicked.contains(player)) return null;

        playersThatClicked.add(player);
        Bukkit.getScheduler().runTask(Core.getInstance(), () -> {
            playersThatClicked.remove(player);
            if (entity instanceof RInteractableEntity interactable && interactable.getCallback() != null) {
                interactable.getCallback().onAction(player, entity, action);
            }
        });
        return null;
    }

    public REntityServer() {
        Core.getInstance().getServer().getPluginManager().registerEvents(this, Core.getInstance());
        TinyProtocol.instance.addFilter(ServerboundInteractPacket.class, interactFilter);
        TinyProtocol.instance.addFilter(ServerboundAttackPacket.class, attackFilter);
    }

    public void addPlayer(Player player) {
        Location location = player.getLocation();
        lastLocation.put(player, location);
        updateViewer(player, posToChunk(location.getX()), posToChunk(location.getZ()));
    }

    public void removePlayer(Player player) {
        if (lastLocation.remove(player) == null) {
            return;
        }
        for (REntity entity : entityMap.values()) {
            if (entity.viewers.remove(player)) {
                hideFrom(entity, player);
            }
        }
    }

    public List<Player> getPlayers() {
        return new ArrayList<>(lastLocation.keySet());
    }

    public void close() {
        TinyProtocol.instance.removeFilter(ServerboundInteractPacket.class, interactFilter);
        TinyProtocol.instance.removeFilter(ServerboundAttackPacket.class, attackFilter);
        for (Player player : lastLocation.keySet().toArray(new Player[0])) {
            removePlayer(player);
        }
        HandlerList.unregisterAll(this);
    }

    void addEntity(REntity entity) {
        entityMap.put(entity.entityId, entity);
        updateViewers(entity);
        entity.list(packet -> updateEntity(entity, packet));
        entity.spawn(packet -> updateEntity(entity, packet));
    }

    void preEntityMove(REntity entity, double toX, double toZ) {
        if (posToChunk(entity.x()) == posToChunk(toX) && posToChunk(entity.z()) == posToChunk(toZ)) return;

        int chunkX = posToChunk(toX);
        int chunkZ = posToChunk(toZ);
        entity.viewers.removeIf(player -> {
            if (inView(entity, player, chunkX, chunkZ)) return false;
            hideFrom(entity, player);
            return true;
        });
    }

    void postEntityMove(REntity entity, double fromX, double fromZ) {
        if (posToChunk(fromX) == posToChunk(entity.x()) && posToChunk(fromZ) == posToChunk(entity.z())) return;

        addMissingViewers(entity);
    }

    void updateEntity(REntity entity, Object packet) {
        if (entity.isHidden()) return;

        for (Player player : entity.viewers) {
            TinyProtocol.instance.sendPacket(player, packet);
        }
    }

    /**
     * Re-evaluates which players see the entity, e.g. after its view range changed.
     */
    void updateViewers(REntity entity) {
        if (!entityMap.containsKey(entity.entityId)) return;

        int chunkX = posToChunk(entity.x());
        int chunkZ = posToChunk(entity.z());
        entity.viewers.removeIf(player -> {
            if (inView(entity, player, chunkX, chunkZ)) return false;
            hideFrom(entity, player);
            return true;
        });
        addMissingViewers(entity);
    }

    /**
     * Re-sends list and spawn packets of an already added entity to all current viewers,
     * e.g. when information that is part of the tab list entry changed after the entity was added.
     */
    void refreshEntity(REntity entity) {
        if (!entityMap.containsKey(entity.entityId)) return;

        for (Player player : entity.viewers) {
            Consumer<Object> sink = packet -> TinyProtocol.instance.sendPacket(player, packet);
            if (!entity.isHidden()) entity.despawn(sink);
            entity.delist(sink);
            entity.list(sink);
            if (!entity.isHidden()) entity.spawn(sink);
        }
    }

    void removeEntity(REntity entity) {
        entity.despawn(packet -> updateEntity(entity, packet));
        entity.delist(packet -> updateEntity(entity, packet));
        entity.viewers.clear();
        entityMap.remove(entity.entityId);
    }


    public List<REntity> getEntities() {
        return new ArrayList<>(entityMap.values());
    }

    public <T extends REntity> List<T> getEntitiesByType(Class<T> clazz) {
        return entityMap.values().stream().filter(clazz::isInstance).map(clazz::cast).collect(Collectors.toList());
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.MONITOR)
    public void onMove(PlayerMoveEvent e) {
        Player player = e.getPlayer();
        Location from = lastLocation.get(player);
        Location to = e.getTo();
        if (from == null || to == null) return;

        int toX = posToChunk(to.getX());
        int toZ = posToChunk(to.getZ());
        if (posToChunk(from.getX()) == toX && posToChunk(from.getZ()) == toZ) return;

        lastLocation.put(player, to);
        updateViewer(player, toX, toZ);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Player player = e.getPlayer();
        if (lastLocation.remove(player) == null) return;

        for (REntity entity : entityMap.values()) {
            entity.viewers.remove(player);
        }
    }

    private void updateViewer(Player player, int chunkX, int chunkZ) {
        for (REntity entity : entityMap.values()) {
            boolean inView = inView(entity, player, chunkX, chunkZ);
            if (inView) {
                if (entity.viewers.add(player)) showTo(entity, player);
            } else if (entity.viewers.remove(player)) {
                hideFrom(entity, player);
            }
        }
    }

    private void addMissingViewers(REntity entity) {
        int chunkX = posToChunk(entity.x());
        int chunkZ = posToChunk(entity.z());
        for (Player player : lastLocation.keySet()) {
            if (inView(entity, player, chunkX, chunkZ) && entity.viewers.add(player)) {
                showTo(entity, player);
            }
        }
    }

    private boolean inView(REntity entity, Player player, int entityChunkX, int entityChunkZ) {
        Location location = lastLocation.get(player);
        return entity.canView(player, posToChunk(location.getX()), posToChunk(location.getZ()), entityChunkX, entityChunkZ);
    }

    private void showTo(REntity entity, Player player) {
        entity.list(packet -> TinyProtocol.instance.sendPacket(player, packet));
        if (!entity.isHidden()) {
            entity.spawn(packet -> TinyProtocol.instance.sendPacket(player, packet));
        }
    }

    private void hideFrom(REntity entity, Player player) {
        if (!entity.isHidden()) {
            entity.despawn(packet -> TinyProtocol.instance.sendPacket(player, packet));
        }
        entity.delist(packet -> TinyProtocol.instance.sendPacket(player, packet));
    }

    public void tick() {
        for (REntity entity : entityMap.values()) {
            entity.tick();
        }
    }

    private int posToChunk(double coord) {
        return (int) (coord / 16) - (coord < 0 ? 1 : 0);
    }

    /**
     * Default view radius in chunks for entities without a view range of their own.
     */
    int viewRadius(Player player) {
        return player.getClientViewDistance() / 2;
    }
}
