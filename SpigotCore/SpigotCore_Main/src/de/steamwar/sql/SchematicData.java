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

package de.steamwar.sql;

import com.sk89q.worldedit.extent.clipboard.Clipboard;
import de.steamwar.core.worldedit.WorldEditWrapper;
import de.steamwar.result.Result;
import org.bukkit.entity.Player;

import java.io.ByteArrayInputStream;

public class SchematicData {

    /** Why a schematic could not be moved between the database and a clipboard. */
    public sealed interface ClipboardError {
        /** The player has no clipboard, or the schematic has no data. */
        record NoClipboard() implements ClipboardError {
        }

        record Failed(Exception cause) implements ClipboardError {
        }

        /** The node is a directory and has no schematic data. */
        record Directory() implements ClipboardError {
        }

        record MissingRevision(int revision) implements ClipboardError {
        }

        /** For callers that cannot handle the error and treat it as a bug. */
        default RuntimeException toException() {
            return switch (this) {
                case NoClipboard() -> new IllegalStateException("No clipboard");
                case Directory() -> new IllegalArgumentException("Node is a directory");
                case MissingRevision(int revision) -> new IllegalArgumentException("Revision " + revision + " does not exist");
                case Failed(RuntimeException cause) -> cause;
                case Failed(var cause) -> new SecurityException(cause);
            };
        }
    }

    private final NodeData data;

    private SchematicData(NodeData data) {
        this.data = data;
    }

    /** The latest revision of the node. */
    public static Result<SchematicData, ClipboardError> of(SchematicNode node) {
        return of(node, 0);
    }

    /**
     * @param revision the revision to use, the latest one if below 1
     */
    public static Result<SchematicData, ClipboardError> of(SchematicNode node, int revision) {
        if (node.isDir()) return Result.err(new ClipboardError.Directory());
        if (revision < 1) return Result.ok(new SchematicData(NodeData.getLatest(node)));
        if (NodeData.getRevisions(node) < revision) return Result.err(new ClipboardError.MissingRevision(revision));
        return Result.ok(new SchematicData(NodeData.get(node, revision)));
    }

    /** Loads the latest revision of the node. */
    public static Result<Clipboard, ClipboardError> loadLatest(SchematicNode node) {
        return of(node).flatMap(data -> data.load());
    }

    public Result<Clipboard, ClipboardError> load() {
        return Result.catching(Exception.class, () -> WorldEditWrapper.impl.getClipboard(data))
                .mapErr(ClipboardError.Failed::new);
    }

    public Result<Void, ClipboardError> loadToPlayer(Player player) {
        return load().flatMap(clipboard -> Result.catchingVoid(Exception.class, () -> WorldEditWrapper.impl.setPlayerClipboard(player, clipboard))
                .mapErr(ClipboardError.Failed::new));
    }

    public static Result<Void, ClipboardError> saveFromPlayer(Player player, SchematicNode node) {
        return WorldEditWrapper.impl.getPlayerClipboard(player)
                .flatMap(clipboard -> Result.catchingVoid(Exception.class, () -> NodeData.saveFromStream(node, clipboard, WorldEditWrapper.impl.getNativeFormat()))
                        .mapErr(ClipboardError.Failed::new));
    }

    @Deprecated
    public static void saveFromBytes(SchematicNode node, byte[] bytes, NodeData.SchematicFormat newFormat) {
        NodeData.saveFromStream(node, new ByteArrayInputStream(bytes), newFormat);
    }
}
