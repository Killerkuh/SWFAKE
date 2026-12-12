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

package de.steamwar.core;

import com.sk89q.worldedit.EmptyClipboardException;
import com.sk89q.worldedit.LocalSession;
import com.sk89q.worldedit.bukkit.WorldEditPlugin;
import com.sk89q.worldedit.extent.clipboard.Clipboard;
import com.sk89q.worldedit.math.transform.Transform;
import com.sk89q.worldedit.regions.Region;
import com.sk89q.worldedit.session.ClipboardHolder;
import de.steamwar.sql.NoClipboardException;
import de.steamwar.sql.NodeData;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.io.*;

public interface WorldEditWrapper {
    WorldEditWrapper impl = VersionDependent.getVersionImpl(Core.getInstance());

    InputStream getPlayerClipboard(Player player) throws IOException;

    void setPlayerClipboard(Player player, Clipboard clipboard);
    Clipboard getClipboard(NodeData data) throws IOException;
    Clipboard getClipboard(InputStream inputStream) throws IOException;

    Vector getOrigin(Clipboard clipboard);
    Vector getMinimum(Region region);
    Vector getMaximum(Region region);
    Vector applyTransform(Vector vector, Transform transform);

    NodeData.SchematicFormat getNativeFormat();

    static WorldEditPlugin getWorldEditPlugin() {
        return (WorldEditPlugin) Bukkit.getPluginManager().getPlugin("WorldEdit");
    }

    static InputStream getPlayerClipboard(Player player, SchematicWriter consumer) throws IOException {
        LocalSession session = WorldEditWrapper.getWorldEditPlugin().getSession(player);
        ClipboardHolder clipboardHolder;
        try {
            clipboardHolder = session.getClipboard();
        } catch (EmptyClipboardException e) {
            throw new NoClipboardException();
        }

        Clipboard clipboard = clipboardHolder.getClipboard();
        if(clipboard == null)
            throw new NoClipboardException();

        // Serialised before returning, so the caller sees a failed write instead of a truncated schematic
        SchematicBuffer outputStream = new SchematicBuffer();
        try {
            consumer.write(outputStream, clipboard, clipboardHolder);
        } catch (RuntimeException | IOException e) {
            // e.g. FAWE already closed the clipboard: replaced or cleared meanwhile, or left closed in the session
            boolean replaced = currentClipboard(session) != clipboardHolder;
            throw new IOException("Could not write clipboard of " + player.getName() + (replaced ? ", it was replaced or cleared while saving" : ""), e);
        }
        return outputStream.toInputStream();
    }

    static ClipboardHolder currentClipboard(LocalSession session) {
        try {
            return session.getClipboard();
        } catch (EmptyClipboardException e) {
            return null;
        }
    }

    class SchematicBuffer extends ByteArrayOutputStream {
        // Shares the buffer instead of copying it, schematics can be large
        InputStream toInputStream() {
            return new ByteArrayInputStream(buf, 0, count);
        }
    }

    interface SchematicWriter {
        void write(OutputStream outputStream, Clipboard clipboard, ClipboardHolder holder) throws IOException;
    }
}
