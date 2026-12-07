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

import com.google.gson.TypeAdapter;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.google.gson.stream.JsonWriter;
import de.steamwar.result.Result;
import org.bukkit.Bukkit;
import org.bukkit.inventory.ItemStack;

import java.io.IOException;
import java.util.Base64;
import java.util.logging.Level;

/**
 * Stores an {@link ItemStack} as Base64 of {@link ItemStack#serializeAsBytes()}, which
 * contains the data version and gets upgraded on newer Minecraft versions.
 * Empty items are stored as null, items that can't be read are deserialized as null.
 */
public class ItemStackTypeAdapter extends TypeAdapter<ItemStack> {

    @Override
    public void write(JsonWriter out, ItemStack itemStack) throws IOException {
        if (itemStack == null || itemStack.isEmpty()) {
            out.nullValue();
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
        return Result.catching(Exception.class, () -> ItemStack.deserializeBytes(Base64.getDecoder().decode(value)))
                .onErr(e -> Bukkit.getLogger().log(Level.WARNING, "Could not deserialize ItemStack", e))
                .orElse(null);
    }
}
