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
import de.steamwar.sql.internal.KotlinDatabaseKt;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.IllegalPluginAccessException;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.IdentityHashMap;
import java.util.Map;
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
    // Below the CrashDetector hard stop, which would close the database mid save
    private static final long FLUSH_TIMEOUT_SECONDS = 30;

    private final ExecutorService database = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "ClipboardSync");
        thread.setDaemon(true);
        return thread;
    });

    // Main thread only: players whose stored clipboard has not been applied yet, with their clipboard at join.
    // Keyed by identity, a rejoin is a new Player
    private final Map<Player, ClipboardHolder> pendingLoads = new IdentityHashMap<>();

    @EventHandler
    public void onLogin(PlayerJoinEvent e) {
        Player player = e.getPlayer();
        if (!Permission.SUPERVISOR.hasPermission(player)) return;

        int userId = SteamwarUser.get(player.getUniqueId()).getId();
        ClipboardHolder atJoin = currentClipboard(player);
        pendingLoads.put(player, atJoin);
        database.execute(() -> {
            Clipboard clipboard = null;
            try {
                // Skip loads still queued on disable, the saves behind them have priority
                if (BauSystem.getInstance().isEnabled()) clipboard = load(userId);
            } finally {
                // Always hand back to the main thread so pendingLoads is cleaned up
                Clipboard loaded = clipboard;
                try {
                    if (!BauSystem.getInstance().isEnabled()) throw new IllegalPluginAccessException();
                    Bukkit.getScheduler().runTask(BauSystem.getInstance(), () -> apply(player, atJoin, loaded));
                } catch (IllegalPluginAccessException ex) {
                    close(loaded);
                }
            }
        });
    }

    @EventHandler
    public void onLogout(PlayerQuitEvent e) {
        save(e.getPlayer());
    }

    @EventHandler
    public void onCRIUSleep(CRIUSleepEvent e) {
        // All players have been kicked, their clipboards have to reach the database before it is closed
        try {
            database.submit(() -> {}).get(FLUSH_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (Exception ex) {
            if (ex instanceof InterruptedException) Thread.currentThread().interrupt();
            BauSystem.getInstance().getLogger().log(Level.WARNING, "Clipboards could not be saved in time", ex);
        }
    }

    @Override
    public void disable() {
        // Plugins are disabled before the remaining players are removed, so their quit events never reach this listener
        for (Player player : Bukkit.getOnlinePlayers()) {
            try {
                save(player);
            } catch (Exception ex) {
                BauSystem.getInstance().getLogger().log(Level.WARNING, "Could not save clipboard of " + player.getName(), ex);
            }
        }

        database.shutdown();
        try {
            if (!database.awaitTermination(FLUSH_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                BauSystem.getInstance().getLogger().log(Level.WARNING, "Clipboards could not be saved in time");
                // Stop before SpigotCore closes the database, a later task would open it again
                database.shutdownNow();
            }
        } catch (InterruptedException ex) {
            database.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    private void apply(Player player, ClipboardHolder atJoin, Clipboard clipboard) {
        boolean pending = pendingLoads.containsKey(player);
        pendingLoads.remove(player);
        if (clipboard == null) return;
        // The player left (a rejoin is a new Player) or copied something since the join, which must not be overwritten
        if (!pending || Bukkit.getPlayer(player.getUniqueId()) != player || currentClipboard(player) != atJoin) {
            close(clipboard);
            return;
        }
        WorldEditWrapper.impl.setPlayerClipboard(player, clipboard);
    }

    private void save(Player player) {
        if (!Permission.SUPERVISOR.hasPermission(player)) return;

        if (pendingLoads.containsKey(player)) {
            ClipboardHolder atJoin = pendingLoads.remove(player);
            // The stored clipboard was not applied yet and the player did not copy anything since, so the database is still current
            if (currentClipboard(player) == atJoin) return;
        }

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

        int userId = SteamwarUser.get(player.getUniqueId()).getId();
        byte[] serialised = data;
        database.execute(() -> store(userId, serialised));
    }

    private static ClipboardHolder currentClipboard(Player player) {
        try {
            return WorldEdit.getInstance().getSessionManager().get(BukkitAdapter.adapt(player)).getClipboard();
        } catch (EmptyClipboardException ex) {
            return null;
        }
    }

    private static void close(Clipboard clipboard) {
        if (clipboard == null) return;
        try {
            clipboard.close();
        } catch (Exception ex) {
            // nothing left to release
        }
    }

    private static Clipboard load(int userId) {
        SchematicNode schematic;
        try {
            schematic = SchematicNode.getSchematicNode(userId, CLIPBOARD_SCHEMNAME, (Integer) null);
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

    private static void store(int userId, byte[] data) {
        try {
            // One transaction, so a failed save keeps the previous clipboard
            KotlinDatabaseKt.useDb(transaction -> {
                SchematicNode schematic = SchematicNode.getSchematicNode(userId, CLIPBOARD_SCHEMNAME, (Integer) null);
                if (schematic == null) {
                    if (data == null) return Boolean.TRUE;
                    schematic = SchematicNode.createSchematic(userId, CLIPBOARD_SCHEMNAME, null);
                }

                NodeData.get(schematic).forEach(NodeData::delete);
                if (data != null) {
                    NodeData.saveFromStream(schematic, new ByteArrayInputStream(data), WorldEditWrapper.impl.getNativeFormat());
                }
                return Boolean.TRUE;
            });
        } catch (Exception ex) {
            BauSystem.getInstance().getLogger().log(Level.WARNING, "Could not save clipboard of user " + userId, ex);
        }
    }
}
