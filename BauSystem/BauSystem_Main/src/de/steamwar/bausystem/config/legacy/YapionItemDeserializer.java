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

package de.steamwar.bausystem.config.legacy;

import de.steamwar.result.Result;
import lombok.experimental.UtilityClass;
import org.bukkit.configuration.serialization.ConfigurationSerialization;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Deserializes {@link ItemStack}s that were serialized by YAPION, read with {@link YapionReader}.
 */
@UtilityClass
@Deprecated
public class YapionItemDeserializer {

    private static final String TYPE_IDENTIFIER = "@type";

    public ItemStack deserializeItem(Object yapion) {
        if (yapion == null) return null;
        Object result = deserialize(yapion);
        if (result instanceof ItemStack itemStack) return itemStack;
        throw new IllegalArgumentException("Not an ItemStack: " + result);
    }

    private Object deserialize(Object yapion) {
        if (yapion instanceof List<?> list) {
            List<Object> result = new ArrayList<>();
            list.forEach(o -> result.add(deserialize(o)));
            return result;
        }
        if (yapion instanceof YapionReader.YapionMap map) {
            Map<Object, Object> result = new LinkedHashMap<>();
            map.entries().forEach((key, value) -> result.put(deserialize(key), deserialize(value)));
            return result;
        }
        if (yapion instanceof Map<?, ?> object) {
            return deserializeObject(object);
        }
        return yapion;
    }

    private Object deserializeObject(Map<?, ?> object) {
        Map<String, Object> data = new LinkedHashMap<>();
        object.forEach((key, value) -> {
            if (!TYPE_IDENTIFIER.equals(key)) data.put((String) key, deserialize(value));
        });

        if (!(object.get(TYPE_IDENTIFIER) instanceof String type)) {
            return data;
        }

        Class<?> javaType = javaUtilClass(type);
        if (javaType != null && Collection.class.isAssignableFrom(javaType)) {
            return data.getOrDefault("values", new ArrayList<>());
        }
        if (javaType != null && Map.class.isAssignableFrom(javaType)) {
            return data.containsKey("values") ? data.get("values") : data;
        }

        data.put(ConfigurationSerialization.SERIALIZED_TYPE_KEY, type.equals("org.bukkit.inventory.meta.ItemMeta") ? "ItemMeta" : type);
        return ConfigurationSerialization.deserializeObject(data);
    }

    private Class<?> javaUtilClass(String type) {
        if (!type.startsWith("java.util.")) return null;
        return Result.catching(ClassNotFoundException.class, () -> Class.forName(type))
                .orElse(null);
    }
}
