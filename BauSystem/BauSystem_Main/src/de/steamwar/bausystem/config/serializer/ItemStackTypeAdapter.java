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

package de.steamwar.bausystem.config.serializer;

import com.google.common.collect.MapMaker;
import com.google.gson.TypeAdapter;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.google.gson.stream.JsonWriter;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

import java.io.IOException;
import java.util.Base64;
import java.util.Map;
import java.util.logging.Level;

/**
 * Stores an {@link ItemStack} as Base64 of {@link ItemStack#serializeAsBytes()}, which
 * contains the data version and gets upgraded on newer Minecraft versions.
 * Empty items are stored as null.
 * <p>
 * Bau servers of different Minecraft versions share the stored values, and an older server
 * can't read items a newer one wrote. So an item that was read and not changed is written
 * back with its stored value instead of being encoded again with this server's data version,
 * and an item that can't be read is kept as an empty {@link UnreadableItemStack} that writes
 * its stored value back unchanged.
 */
public class ItemStackTypeAdapter extends TypeAdapter<ItemStack> {

    private record Stored(String value, ItemStack original) {
    }

    /**
     * Items returned by {@link #read(JsonReader)} by identity, with their stored value and a copy to detect changes
     */
    private final Map<ItemStack, Stored> readItems = new MapMaker().weakKeys().makeMap();

    @Override
    public void write(JsonWriter out, ItemStack itemStack) throws IOException {
        if (itemStack instanceof UnreadableItemStack unreadable) {
            out.value(unreadable.stored);
            return;
        }
        if (itemStack == null || itemStack.isEmpty()) {
            out.nullValue();
            return;
        }
        Stored entry = readItems.get(itemStack);
        if (entry != null && entry.original().equals(itemStack)) {
            out.value(entry.value());
            return;
        }
        out.value(Base64.getEncoder().encodeToString(itemStack.serializeAsBytes()));
    }

    @Override
    public ItemStack read(JsonReader in) throws IOException {
        if (in.peek() == JsonToken.NULL) {
            in.nextNull();
            return null;
        }
        String value = in.nextString();
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(value);
        } catch (IllegalArgumentException e) {
            Bukkit.getLogger().log(Level.WARNING, "Could not decode ItemStack, keeping the stored value", e);
            return new UnreadableItemStack(value);
        }
        ItemStack itemStack;
        try {
            itemStack = ItemStack.deserializeBytes(bytes);
        } catch (IllegalArgumentException e) {
            // Thrown for items of a newer Minecraft version, expected while Bau servers of different versions run
            // side by side. Nothing is lost, so log it below the level the error handler reports.
            Bukkit.getLogger().log(Level.INFO, "Keeping ItemStack that can't be read on this server: " + e.getMessage());
            return new UnreadableItemStack(value);
        } catch (Exception e) {
            Bukkit.getLogger().log(Level.WARNING, "Could not deserialize ItemStack, keeping the stored value", e);
            return new UnreadableItemStack(value);
        }
        readItems.put(itemStack, new Stored(value, itemStack.clone()));
        return itemStack;
    }

    /**
     * An empty placeholder for a stored item this server can't read, holding the stored value.
     * Copies made with {@link #clone()} are plain empty items.
     */
    private static class UnreadableItemStack extends ItemStack {
        private final String stored;

        private UnreadableItemStack(String stored) {
            super(Material.AIR);
            this.stored = stored;
        }
    }
}
