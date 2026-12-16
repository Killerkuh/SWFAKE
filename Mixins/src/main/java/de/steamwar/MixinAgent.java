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

import java.io.File;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.security.CodeSource;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Java agent entry point: applies the mixins of all plugins (see {@link de.steamwar.mixin the package docs}).
 * <p>
 * At JVM startup:  java -javaagent:Mixins.jar -jar server.jar
 * <ol>
 *     <li>Find all .jar files inside the plugins folder</li>
 *     <li>Read their mixins (steamwar-mixins/*.list) and server types (steamwar-mixins/*.types) on a background
 *     thread, so it overlaps with the startup of the server (Paperclip) instead of delaying it</li>
 *     <li>Once the server class loader exists, patch all targets ahead on a few background threads, and hand out the
 *     patched classes when they load (see {@link MixinTransformer}). Add the server types to the class loader of the
 *     first server class.</li>
 * </ol>
 * The class name must not clash with other agents: all agent jars share the system classpath, so another
 * {@code de.steamwar.Agent} (the old AccessWidener agent) would make the JVM start this agent twice.
 */
public class MixinAgent {
    private MixinAgent() {
        throw new IllegalStateException("Utility class");
    }

    private static final Logger LOG = Logger.getLogger("MixinAgent");

    /** Packages of the agent jar the first mixin application loads classes of, see {@link #preloadClasses()} */
    private static final List<String> PRELOADED_PACKAGES = List.of("org/objectweb/asm/", "de/steamwar/mixin/applier/");

    private static boolean started = false;

    // -javaagent: startup
    public static synchronized void premain(String args, Instrumentation inst) {
        // A second -javaagent for this jar would apply every mixin a second time onto already patched classes
        if (started) {
            LOG.warning("[Mixin] Agent started more than once, ignoring the repeated start.");
            return;
        }
        started = true;

        List<Path> pluginJars = new ArrayList<>();
        File[] files = new File(new File(".").getAbsoluteFile(), "plugins/").listFiles();
        if (files == null) files = new File[0];
        for (File jarFile : files) {
            if (jarFile.isFile() && jarFile.getName().endsWith(".jar")) pluginJars.add(jarFile.toPath());
        }

        String export = System.getProperty(MixinTransformer.EXPORT_PROPERTY);
        if (export != null) LOG.info("[Mixin] Exporting changed classes to " + Path.of(export).toAbsolutePath());

        // Registered before main runs, so no target loads untransformed, it waits for the loader thread
        MixinTransformer transformer = new MixinTransformer(true);
        inst.addTransformer(transformer, false);
        Thread loader = new Thread(() -> load(inst, pluginJars, transformer), "Mixin loader");
        loader.setDaemon(true);
        loader.start();
    }

    private static void load(Instrumentation inst, List<Path> pluginJars, MixinTransformer transformer) {
        try {
            long start = System.nanoTime();
            MixinLoader.Contents contents = MixinLoader.loadAll(pluginJars);
            MixinApplier mixins = contents.mixins();
            ServerTypes serverTypes = contents.serverTypes().isEmpty() ? null : ServerTypes.create(contents.serverTypes(), inst);
            if (mixins == null && serverTypes == null) {
                LOG.info("[Mixin] No mixins found, nothing to transform.");
                transformer.ready(null, null, Set.of());
                inst.removeTransformer(transformer);
                return;
            }

            transformer.ready(mixins, serverTypes, contents.pluginClasses());
            String millis = " in " + (System.nanoTime() - start) / 1_000_000 + " ms.";
            if (mixins != null) LOG.info("[Mixin] Loaded " + mixins.mixinNames().size() + " mixins for " + mixins.targets().size() + " classes" + millis);
            if (serverTypes != null) LOG.info("[Mixin] Loaded " + contents.serverTypes().size() + " server types" + millis);
            if (mixins != null) preloadClasses();
        } catch (Throwable t) {
            // An exception here no longer stops the JVM like one in premain did, and waiting targets would never load
            LOG.log(Level.SEVERE, "[Mixin] Failed to load the mixins, halting.", t);
            Runtime.getRuntime().halt(1);
        }
    }

    /**
     * Loads the ASM and applier classes while the server still starts, instead of when the first target loads. On a
     * cold JVM that is most of the time the first mixin application takes.
     */
    private static void preloadClasses() {
        CodeSource source = MixinAgent.class.getProtectionDomain().getCodeSource();
        if (source == null) return;
        ClassLoader loader = MixinAgent.class.getClassLoader();
        try (ZipFile jar = new ZipFile(new File(source.getLocation().toURI()))) {
            jar.stream().map(ZipEntry::getName)
                    .filter(name -> name.endsWith(".class") && PRELOADED_PACKAGES.stream().anyMatch(name::startsWith))
                    .forEach(name -> {
                        try {
                            Class.forName(name.substring(0, name.length() - ".class".length()).replace('/', '.'), false, loader);
                        } catch (ClassNotFoundException | LinkageError e) {
                            // Only an optimization: a class that cannot load here fails again where it is used
                        }
                    });
        } catch (Exception e) {
            LOG.fine("[Mixin] Failed to preload the agent classes: " + e);
        }
    }
}
