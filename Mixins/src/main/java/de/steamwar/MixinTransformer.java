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

package de.steamwar;

import de.steamwar.mixin.applier.MixinApplier;
import java.io.IOException;
import java.lang.instrument.ClassFileTransformer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.ProtectionDomain;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Applies the mixins to their target classes while they load.
 * <p>
 * With {@code -Dsteamwar.mixin.export=<directory>} every class the agent changed is written to that directory as
 * {@code <internal name>.class}, to inspect it with javap or a decompiler.
 */
public class MixinTransformer implements ClassFileTransformer {

    private static final Logger LOG = Logger.getLogger("MixinAgent");

    public static final String EXPORT_PROPERTY = "steamwar.mixin.export";
    /** Loaded by the server class loader, so the server types get added even without mixins */
    private static final String SERVER_CLASS = "org/bukkit/Bukkit";
    private static final Path EXPORT = System.getProperty(EXPORT_PROPERTY) == null ? null : Path.of(System.getProperty(EXPORT_PROPERTY));

    /** Null if there are none. Without the mixins whose required classes are missing once they are checked. */
    private volatile MixinApplier mixins;
    /** Classes required by mixins (see {@link de.steamwar.mixin.Mixin#requires()}) that are in a plugin jar */
    private final Set<String> pluginClasses;
    private volatile boolean requirementsChecked = false;
    /** Null if there are none */
    private final ServerTypes serverTypes;

    public MixinTransformer(MixinApplier mixins, ServerTypes serverTypes, Set<String> pluginClasses) {
        this.mixins = mixins;
        this.serverTypes = serverTypes;
        this.pluginClasses = pluginClasses;
    }

    @Override
    public byte[] transform(ClassLoader loader, String className, Class<?> classBeingRedefined, ProtectionDomain protectionDomain, byte[] classfileBuffer) {
        if (className == null) return null;
        boolean target = mixins != null && mixins.targets().contains(className);
        // Once for all classes, before the first target is changed, so every target sees the same mixins
        if (target && !requirementsChecked && loader != null) {
            dropMissingRequirements(loader);
            target = mixins != null && mixins.targets().contains(className);
        }
        if (!target && !(serverTypes != null && SERVER_CLASS.equals(className))) return null;

        try {
            // Before the first mixin target or server class is defined, its code may use the server types
            if (serverTypes != null && loader != null) serverTypes.injectInto(loader);
            if (!target) return null;

            byte[] mixed = mixins.apply(classfileBuffer);
            LOG.info("[Mixin] Applied mixins to " + className);
            return export(className, mixed);
        } catch (Throwable t) {
            // The JVM ignores exceptions of a ClassFileTransformer and loads the class unpatched. Running without
            // the mixins (and with plugin code that relies on them) is worse than not running at all.
            LOG.log(Level.SEVERE, "[Mixin] Failed to apply mixins or server types to " + className + ", halting.", t);
            Runtime.getRuntime().halt(1);
            return null;
        }
    }

    /** Removes the mixins whose required classes are neither in a plugin jar nor visible to the server class loader */
    private synchronized void dropMissingRequirements(ClassLoader loader) {
        if (requirementsChecked) return;
        requirementsChecked = true;
        Set<String> missing = new TreeSet<>();
        mixins.requirements().forEach((mixin, required) -> {
            List<String> absent = required.stream().filter(name -> !pluginClasses.contains(name) && loader.getResource(name + ".class") == null).toList();
            if (!absent.isEmpty()) {
                missing.add(mixin);
                LOG.info("[Mixin] Not applying " + mixin.replace('/', '.') + ", missing " + String.join(", ", absent).replace('/', '.'));
            }
        });
        if (!missing.isEmpty()) mixins = mixins.without(missing);
    }

    private static byte[] export(String className, byte[] bytes) {
        if (EXPORT == null || bytes == null) return bytes;
        try {
            Path file = EXPORT.resolve(className + ".class");
            Files.createDirectories(file.getParent());
            Files.write(file, bytes);
        } catch (IOException e) {
            LOG.warning("[Mixin] Failed to export " + className + " to " + EXPORT + ": " + e.getMessage());
        }
        return bytes;
    }
}
