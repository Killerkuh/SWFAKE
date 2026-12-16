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

package de.steamwar.bausystem.features.transwarp;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.resources.RegistryOps;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Optional;

/** Item component patches as JSON text: DataComponentPatch.CODEC through RegistryOps, "" for an empty patch */
final class ComponentJson {

    // BauSystem compiles against DFU 4 (libs.datafixer), the server runs DFU 8, where DataResult is an interface
    // instead of a class. A direct call would fail with IncompatibleClassChangeError, a method handle works with both.
    private static final MethodHandle RESULT;

    static {
        try {
            RESULT = MethodHandles.publicLookup().findVirtual(DataResult.class, "result", MethodType.methodType(Optional.class));
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private final RegistryOps<JsonElement> ops;

    ComponentJson(HolderLookup.Provider registries) {
        ops = registries.createSerializationContext(JsonOps.INSTANCE);
    }

    String encode(DataComponentPatch patch) {
        if (patch.isEmpty()) return "";
        return value(DataComponentPatch.CODEC.encodeStart(ops, patch), patch.toString()).toString();
    }

    DataComponentPatch decode(String json) {
        if (json.isEmpty()) return DataComponentPatch.EMPTY;
        return value(DataComponentPatch.CODEC.parse(ops, JsonParser.parseString(json)), json);
    }

    @SuppressWarnings("unchecked")
    private static <T> T value(DataResult<T> result, String input) {
        Optional<T> value;
        try {
            value = (Optional<T>) RESULT.invoke(result);
        } catch (Throwable e) {
            throw new IllegalStateException(e);
        }
        return value.orElseThrow(() -> new IllegalArgumentException("Invalid item components " + input));
    }
}
