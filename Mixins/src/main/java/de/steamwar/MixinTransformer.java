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
import java.io.InputStream;
import java.lang.instrument.ClassFileTransformer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.ProtectionDomain;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Applies the mixins to their target classes while they load.
 * <p>
 * The agent patches all targets ahead of time: once the first class of the server class loader loads, a few
 * background threads read the targets from that loader and patch them while the server still bootstraps. A target
 * then only gets its patched bytes handed out when it loads (if its bytes are still the ones read ahead), instead of
 * being patched on the loading thread. Targets that are first used in the game (e.g. explosions) no longer delay a
 * tick either.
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
    private volatile Set<String> pluginClasses = Set.of();
    private volatile boolean requirementsChecked = false;
    /** Null if there are none */
    private volatile ServerTypes serverTypes;

    /** Whether {@link #ready} set the mixins and server types */
    private volatile boolean ready = false;
    private final CountDownLatch readyLatch = new CountDownLatch(1);
    /** Classes of JDK and system class loaders that loaded before {@link #ready}, guarded by itself */
    private final Set<String> loadedEarly = new HashSet<>();
    private boolean loggedWait = false;

    /** Whether targets are patched ahead (see the class docs) */
    private final boolean patchAhead;
    /** The server class loader the targets are patched ahead for, null until one is found */
    private volatile ClassLoader patchAheadLoader;
    /** Class loaders already checked for being the server class loader, guarded by itself */
    private final Set<ClassLoader> checkedLoaders = Collections.newSetFromMap(new WeakHashMap<>());
    /** Completes with the number of classes patched ahead, null until patching ahead started */
    private volatile CompletableFuture<Long> patchingAhead;
    /** target -> its patch ahead, removed when the target loads */
    private final Map<String, PatchAhead> patchedAhead = new ConcurrentHashMap<>();

    /**
     * A target patched ahead. Whoever claims it first patches it: the background thread, or the loading thread if the
     * background thread did not get to it yet.
     */
    private static final class PatchAhead {
        final AtomicBoolean claimed = new AtomicBoolean();
        /** null if the server class loader has no such class or the loading thread claimed it */
        final CompletableFuture<Patched> result = new CompletableFuture<>();
    }

    /** @param patched null if the class needed no change */
    private record Patched(byte[] original, byte[] patched) {
    }

    /** Ready right away, patches the targets when they load */
    public MixinTransformer(MixinApplier mixins, ServerTypes serverTypes, Set<String> pluginClasses) {
        this.patchAhead = false;
        ready(mixins, serverTypes, pluginClasses);
    }

    /**
     * For the agent: server classes wait in {@link #transform} until the loader thread calls {@link #ready}
     *
     * @param patchAhead whether to patch the targets ahead (see the class docs)
     */
    MixinTransformer(boolean patchAhead) {
        this.patchAhead = patchAhead;
    }

    /**
     * Sets what to apply and lets the waiting classes continue. Halts if a target already loaded untransformed: the
     * classes of JDK and system class loaders do not wait (see {@link #transform}).
     */
    void ready(MixinApplier mixins, ServerTypes serverTypes, Set<String> pluginClasses) {
        List<String> missed;
        synchronized (loadedEarly) {
            this.mixins = mixins;
            this.serverTypes = serverTypes;
            this.pluginClasses = pluginClasses;
            ready = true;
            missed = loadedEarly.stream().filter(name -> (mixins != null && mixins.targets().contains(name)) || (serverTypes != null && SERVER_CLASS.equals(name))).sorted().toList();
            loadedEarly.clear();
        }
        readyLatch.countDown();
        if (!missed.isEmpty()) {
            LOG.severe("[Mixin] " + String.join(", ", missed).replace('/', '.') + " loaded from a JDK or the system class loader before the mixins were loaded, halting.");
            Runtime.getRuntime().halt(1);
        }
    }

    @Override
    public byte[] transform(ClassLoader loader, String className, Class<?> classBeingRedefined, ProtectionDomain protectionDomain, byte[] classfileBuffer) {
        if (className == null) return null;
        if (!ready && !awaitReady(loader, className)) return null;
        if (patchAhead && patchAheadLoader == null && !isJdkOrSystem(loader)) startPatchingAhead(loader);

        MixinApplier mixins = this.mixins;
        ServerTypes serverTypes = this.serverTypes;
        boolean target = mixins != null && mixins.targets().contains(className);
        // Once for all classes, before the first target is changed, so every target sees the same mixins
        if (target && !requirementsChecked && loader != null) {
            dropMissingRequirements(loader);
            mixins = this.mixins;
            target = mixins != null && mixins.targets().contains(className);
        }
        if (!target && !(serverTypes != null && SERVER_CLASS.equals(className))) return null;

        try {
            // Before the first mixin target or server class is defined, its code may use the server types
            if (serverTypes != null && loader != null) serverTypes.injectInto(loader);
            if (!target) return null;

            Patched ahead = loader == patchAheadLoader ? takePatchedAhead(className, classfileBuffer) : null;
            byte[] mixed = ahead != null ? ahead.patched : mixins.apply(classfileBuffer);
            LOG.info("[Mixin] Applied mixins to " + className + (ahead != null ? " (patched ahead)" : ""));
            return export(className, mixed);
        } catch (Throwable t) {
            // The JVM ignores exceptions of a ClassFileTransformer and loads the class unpatched. Running without
            // the mixins (and with plugin code that relies on them) is worse than not running at all.
            LOG.log(Level.SEVERE, "[Mixin] Failed to apply mixins or server types to " + className + ", halting.", t);
            Runtime.getRuntime().halt(1);
            return null;
        }
    }

    /**
     * Classes of the server class loader (Paperclip loads the server in its own one) wait for the loader thread.
     * JDK and system class loader classes must not: the loader thread itself loads classes of them (ASM, the agent),
     * and Paperclip runs in the system class loader while the mixins load. They are recorded, so {@link #ready} can
     * halt if one of them was a target.
     *
     * @return false if the class loaded before the mixins and is not transformed
     */
    private boolean awaitReady(ClassLoader loader, String className) {
        if (isJdkOrSystem(loader)) {
            synchronized (loadedEarly) {
                if (ready) return true;
                loadedEarly.add(className);
                return false;
            }
        }

        long start = System.nanoTime();
        boolean interrupted = false;
        while (true) {
            try {
                readyLatch.await();
                break;
            } catch (InterruptedException e) {
                // Loading the class untransformed is no option, the interrupt is restored afterwards
                interrupted = true;
            }
        }
        if (interrupted) Thread.currentThread().interrupt();
        synchronized (loadedEarly) {
            if (loggedWait) return true;
            loggedWait = true;
        }
        LOG.info("[Mixin] " + className + " waited " + (System.nanoTime() - start) / 1_000_000 + " ms for the mixins to load.");
        return true;
    }

    private static boolean isJdkOrSystem(ClassLoader loader) {
        return loader == null || loader == ClassLoader.getSystemClassLoader() || loader == ClassLoader.getPlatformClassLoader();
    }

    /**
     * Starts patching all targets ahead if the loader is the server class loader: the first one that has a target.
     * Each class loader is checked once.
     */
    private void startPatchingAhead(ClassLoader loader) {
        MixinApplier mixins = this.mixins;
        if (mixins == null) return;
        synchronized (checkedLoaders) {
            if (patchAheadLoader != null || !checkedLoaders.add(loader)) return;
            if (mixins.targets().stream().noneMatch(target -> loader.getResource(target + ".class") != null)) return;
            patchAheadLoader = loader;
        }

        // The same check the first target would do, the mixins without their requirements are not patched ahead
        dropMissingRequirements(loader);
        MixinApplier checked = this.mixins;
        if (checked == null) return;

        long start = System.nanoTime();
        int threads = Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() / 2));
        ExecutorService executor = Executors.newFixedThreadPool(threads, runnable -> {
            Thread thread = new Thread(runnable, "Mixin patcher");
            thread.setDaemon(true);
            return thread;
        });
        List<CompletableFuture<Patched>> results = new ArrayList<>();
        for (String target : new TreeSet<>(checked.targets())) {
            PatchAhead ahead = new PatchAhead();
            patchedAhead.put(target, ahead);
            results.add(ahead.result);
            executor.execute(() -> {
                if (ahead.claimed.compareAndSet(false, true)) patchAhead(loader, checked, target, ahead.result);
            });
        }
        executor.shutdown();
        patchingAhead = CompletableFuture.allOf(results.toArray(CompletableFuture[]::new)).handle((done, failure) -> {
            long ahead = results.stream().filter(result -> !result.isCompletedExceptionally() && result.join() != null).count();
            LOG.info("[Mixin] Patched " + ahead + " of " + results.size() + " classes ahead on " + threads + " threads in " + (System.nanoTime() - start) / 1_000_000 + " ms.");
            return ahead;
        });
    }

    /** For tests: completes with the number of classes patched ahead, null if patching ahead did not start */
    CompletableFuture<Long> patchingAhead() {
        return patchingAhead;
    }

    /** Failures are left to the loading thread, it patches the class again and halts with the error */
    private static void patchAhead(ClassLoader loader, MixinApplier mixins, String target, CompletableFuture<Patched> result) {
        try (InputStream in = loader.getResourceAsStream(target + ".class")) {
            if (in == null) {
                result.complete(null);
                return;
            }
            byte[] original = in.readAllBytes();
            result.complete(new Patched(original, mixins.apply(original)));
        } catch (Throwable t) {
            result.completeExceptionally(t);
        }
    }

    /**
     * @return the target patched ahead, null if it has to be patched now: not patched ahead (yet), failed, or the
     * class has other bytes than were read ahead (e.g. another agent changed it)
     */
    private Patched takePatchedAhead(String className, byte[] classfileBuffer) {
        PatchAhead ahead = patchedAhead.remove(className);
        if (ahead == null) return null;
        if (ahead.claimed.compareAndSet(false, true)) {
            // Not started yet: patching it here is faster than waiting for the background threads
            ahead.result.complete(null);
            return null;
        }
        try {
            Patched patched = ahead.result.join();
            return patched != null && Arrays.equals(patched.original, classfileBuffer) ? patched : null;
        } catch (CompletionException | CancellationException e) {
            return null;
        }
    }

    /** Removes the mixins whose required classes are neither in a plugin jar nor visible to the server class loader */
    private synchronized void dropMissingRequirements(ClassLoader loader) {
        if (requirementsChecked) return;
        Set<String> missing = new TreeSet<>();
        mixins.requirements().forEach((mixin, required) -> {
            List<String> absent = required.stream().filter(name -> !pluginClasses.contains(name) && loader.getResource(name + ".class") == null).toList();
            if (!absent.isEmpty()) {
                missing.add(mixin);
                LOG.info("[Mixin] Not applying " + mixin.replace('/', '.') + ", missing " + String.join(", ", absent).replace('/', '.'));
            }
        });
        if (!missing.isEmpty()) mixins = mixins.without(missing);
        // After the mixins, so no other thread sees the check done but still the unchecked mixins
        requirementsChecked = true;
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
