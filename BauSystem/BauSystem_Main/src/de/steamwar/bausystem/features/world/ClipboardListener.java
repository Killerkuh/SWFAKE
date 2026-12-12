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

package de.steamwar.bausystem.features.world;

import com.sk89q.worldedit.EmptyClipboardException;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.extent.clipboard.Clipboard;
import com.sk89q.worldedit.session.ClipboardHolder;
import de.steamwar.bausystem.BauSystem;
import de.steamwar.bausystem.Permission;
import de.steamwar.core.CRIUSleepEvent;
import de.steamwar.core.worldedit.WorldEditWrapper;
import de.steamwar.linkage.Linked;
import de.steamwar.linkage.api.Disable;
import de.steamwar.sql.NoClipboardException;
import de.steamwar.sql.NodeData;
import de.steamwar.sql.SchematicData;
import de.steamwar.sql.SchematicNode;
import de.steamwar.sql.SteamwarUser;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Keeps the clipboard of supervisors in the database across servers.
 * <p>
 * Database work runs on one background thread, so a save queued on quit always finishes before
 * the load queued by a later join on this server. WorldEdit sessions are only touched on the main thread.
 */
@Linked
public class ClipboardListener implements Listener, Disable {

    private static final String CLIPBOARD_SCHEMNAME = "//copy";
    private static final long FLUSH_TIMEOUT_SECONDS = 60;

    private final ExecutorService database = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "ClipboardSync");
        thread.setDaemon(true);
        return thread;
    });

    @EventHandler
    public void onLogin(PlayerJoinEvent e) {
        Player player = e.getPlayer();
        if (!Permission.SUPERVISOR.hasPermission(player)) return;

        UUID uuid = player.getUniqueId();
        ClipboardHolder current = currentClipboard(player);
        database.execute(() -> {
            Clipboard clipboard = load(uuid);
            if (clipboard == null) return;

            if (!BauSystem.getInstance().isEnabled()) return;
            Bukkit.getScheduler().runTask(BauSystem.getInstance(), () -> {
                // A rejoin creates a new Player, and a //copy since the join must not be overwritten
                if (!player.isOnline() || currentClipboard(player) != current) return;
                WorldEditWrapper.impl.setPlayerClipboard(player, clipboard);
            });
        });
    }

    @EventHandler
    public void onLogout(PlayerQuitEvent e) {
        save(e.getPlayer());
    }

    @EventHandler
    public void onCRIUSleep(CRIUSleepEvent e) {
        // All players have been kicked, their clipboards have to reach the database before it is closed
        flush();
    }

    @Override
    public void disable() {
        // Plugins are disabled before the remaining players are removed, so their quit events never reach this listener
        Bukkit.getOnlinePlayers().forEach(this::save);
        database.shutdown();
        try {
            if (!database.awaitTermination(FLUSH_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                BauSystem.getInstance().getLogger().log(Level.WARNING, "Clipboards could not be saved in time");
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private void save(Player player) {
        if (!Permission.SUPERVISOR.hasPermission(player)) return;

        // Serialise on the main thread: FAWE may release the clipboard once the quit event is done
        byte[] data;
        try (InputStream stream = WorldEditWrapper.impl.getPlayerClipboard(player)) {
            data = stream.readAllBytes();
        } catch (NoClipboardException ex) {
            // An empty clipboard clears the stored one
            data = null;
        } catch (IOException ex) {
            BauSystem.getInstance().getLogger().log(Level.WARNING, "Could not serialise clipboard of " + player.getName(), ex);
            return;
        }

        UUID uuid = player.getUniqueId();
        byte[] serialised = data;
        database.execute(() -> store(uuid, serialised));
    }

    private void flush() {
        try {
            database.submit(() -> {}).get(FLUSH_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (Exception ex) {
            BauSystem.getInstance().getLogger().log(Level.WARNING, "Clipboards could not be saved in time", ex);
        }
    }

    private static ClipboardHolder currentClipboard(Player player) {
        try {
            return WorldEdit.getInstance().getSessionManager().get(BukkitAdapter.adapt(player)).getClipboard();
        } catch (EmptyClipboardException ex) {
            return null;
        }
    }

    private static Clipboard load(UUID uuid) {
        SchematicNode schematic;
        try {
            schematic = SchematicNode.getSchematicNode(SteamwarUser.get(uuid).getId(), CLIPBOARD_SCHEMNAME, (Integer) null);
        } catch (Exception ex) {
            return null;
        }
        if (schematic == null) return null;
        try {
            return new SchematicData(schematic).load();
        } catch (Exception ex) {
            // ignore cause players do all kind of stuff with schematics.... like massively oversized schems
            schematic.delete();
            return null;
        }
    }

    private static void store(UUID uuid, byte[] data) {
        try {
            int userId = SteamwarUser.get(uuid).getId();
            SchematicNode schematic = SchematicNode.getSchematicNode(userId, CLIPBOARD_SCHEMNAME, (Integer) null);
            if (data == null) {
                if (schematic != null) {
                    NodeData.get(schematic).forEach(NodeData::delete);
                }
                return;
            }

            boolean newSchem = false;
            if (schematic == null) {
                schematic = SchematicNode.createSchematic(userId, CLIPBOARD_SCHEMNAME, null);
                newSchem = true;
            }

            try {
                NodeData.get(schematic).forEach(NodeData::delete);
                NodeData.saveFromStream(schematic, new ByteArrayInputStream(data), WorldEditWrapper.impl.getNativeFormat());
            } catch (Exception ex) {
                if (newSchem) {
                    schematic.delete();
                }
                throw ex;
            }
        } catch (Exception ex) {
            BauSystem.getInstance().getLogger().log(Level.WARNING, "Could not save clipboard of " + uuid, ex);
        }
    }
}
