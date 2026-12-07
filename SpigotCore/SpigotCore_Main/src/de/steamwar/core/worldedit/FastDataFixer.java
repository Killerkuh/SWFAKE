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

package de.steamwar.core.worldedit;

import ca.spottedleaf.dataconverter.minecraft.MCDataConverter;
import ca.spottedleaf.dataconverter.minecraft.datatypes.MCTypeRegistry;
import com.mojang.datafixers.DSL;
import com.mojang.datafixers.DataFixer;
import com.mojang.datafixers.schemas.Schema;
import com.mojang.serialization.Dynamic;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.extension.platform.Capability;
import com.sk89q.worldedit.extension.platform.NoCapablePlatformException;
import de.steamwar.core.Core;
import de.steamwar.linkage.Linked;
import de.steamwar.linkage.PluginCheck;
import de.steamwar.linkage.api.Enable;
import de.steamwar.result.Result;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.datafix.fixes.References;
import org.bukkit.Bukkit;
import org.jspecify.annotations.NonNull;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.logging.Level;

@Linked
@PluginCheck("FastAsyncWorldEdit")
public class FastDataFixer implements Enable {

    @Override
    public void enable() {
        if (!Wrapper.install()) {
            Bukkit.getScheduler().runTask(Core.getInstance(), () -> {
                if (!Wrapper.install()) {
                    Core.getInstance().getLogger().warning("FAWE fast data fixer not installed after second try. Falling back to Vanilla.");
                }
            });
        }
    }

    /**
     * Replaces the vanilla DataFixer in FAWE with the Paper one
     */
    public static final class Wrapper implements DataFixer {

        // Below this version FAWE runs its own pre-1.13 converters first, leave that path untouched
        private static final int LEGACY_VERSION = 1343; // 1.12.2 Last version pre "flattening"

        public static boolean install() {
            return switch (Result.catching(Throwable.class, Wrapper::tryInstall)) {
                case Result.Ok(var installed) -> installed;
                case Result.Err(NoCapablePlatformException e) -> false; // FAWE has not registered its platform. try again on the next call
                case Result.Err(var e) when e instanceof Exception || e instanceof LinkageError -> {
                    Core.getInstance().getLogger().log(Level.WARNING, "Could not install fast schematic data fixer, old schematics will load slowly", e);
                    yield true;
                }
                case Result.Err(var e) -> throw Result.rethrow(e);
            };
        }

        /** {@code false} if FAWE is not ready yet and this should be tried again. */
        private static boolean tryInstall() throws Exception {
            // Fail here instead of during a schematic load if this server has no Paper converter
            Class.forName(MCDataConverter.class.getName());
            Class.forName(MCTypeRegistry.class.getName());

            Object converters = WorldEdit.getInstance().getPlatformManager().queryCapability(Capability.WORLD_EDITING).getDataFixer();
            if (converters == null) return false; // FAWE has not loaded its adapter. try again on the next call
            Field field = getField(converters);
            DataFixer original = (DataFixer) field.get(converters);
            if (original == null) {
                throw new IllegalStateException("DataFixer of " + converters.getClass().getName() + " not initialized");
            }
            if (!(original instanceof Wrapper)) {
                field.set(converters, new Wrapper(original));
            }
            return true;
        }

        private static @NonNull Field getField(Object converters) {
            Field field = null;
            for (Field candidate : converters.getClass().getDeclaredFields()) {
                if (!Modifier.isStatic(candidate.getModifiers()) && !Modifier.isFinal(candidate.getModifiers()) && candidate.getType() == DataFixer.class) {
                    if (field != null) {
                        throw new IllegalStateException("Multiple DataFixer fields in " + converters.getClass().getName());
                    }
                    field = candidate;
                }
            }
            if (field == null) {
                throw new IllegalStateException("No DataFixer field in " + converters.getClass().getName());
            }

            field.setAccessible(true);
            return field;
        }

        private final DataFixer delegate;

        Wrapper(DataFixer delegate) {
            this.delegate = delegate;
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> Dynamic<T> update(DSL.TypeReference type, Dynamic<T> input, int version, int newVersion) {
            if (version >= LEGACY_VERSION && version < newVersion && input.getValue() instanceof CompoundTag tag) {
                if (References.BLOCK_ENTITY.typeName().equals(type.typeName())) {
                    return new Dynamic<>(input.getOps(), (T) MCDataConverter.convertTag(MCTypeRegistry.TILE_ENTITY, tag, version, newVersion));
                } else if (References.ENTITY.typeName().equals(type.typeName())) {
                    return new Dynamic<>(input.getOps(), (T) MCDataConverter.convertTag(MCTypeRegistry.ENTITY, tag, version, newVersion));
                }
            }
            return delegate.update(type, input, version, newVersion);
        }

        @Override
        public Schema getSchema(int key) {
            return delegate.getSchema(key);
        }
    }
}
