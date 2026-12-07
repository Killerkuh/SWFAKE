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

package de.steamwar.core.mixin;

import ca.spottedleaf.dataconverter.minecraft.MCDataConverter;
import ca.spottedleaf.dataconverter.minecraft.datatypes.MCTypeRegistry;
import com.mojang.datafixers.DSL;
import de.steamwar.mixin.Mixin;
import de.steamwar.mixin.Original;
import de.steamwar.mixin.Surround;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.datafix.fixes.References;

/**
 * FAWE converts block entities and entities of old schematics with the slow vanilla DataFixerUpper. Use Paper's fast
 * data converter for them instead. The adapter is the one FAWE picks on 1.21.6 to 1.21.8.
 */
@Mixin(target = "com.sk89q.worldedit.bukkit.adapter.ext.fawe.v1_21_6.PaperweightDataConverters")
public abstract class PaperweightDataConvertersMixin {

    @Surround(since = "d4fdee51")
    public static CompoundTag convert(DSL.TypeReference type, CompoundTag tag, int version, int newVersion) {
        // Below 1343 (1.12.2, last version before the flattening) FAWE runs its own legacy converters first, keep that path
        if (version >= 1343 && version < newVersion) {
            if (References.BLOCK_ENTITY.typeName().equals(type.typeName())) {
                return MCDataConverter.convertTag(MCTypeRegistry.TILE_ENTITY, tag, version, newVersion);
            }
            if (References.ENTITY.typeName().equals(type.typeName())) {
                return MCDataConverter.convertTag(MCTypeRegistry.ENTITY, tag, version, newVersion);
            }
        }
        return original(type, tag, version, newVersion);
    }

    @Original("convert")
    private static native CompoundTag original(DSL.TypeReference type, CompoundTag tag, int version, int newVersion);
}
