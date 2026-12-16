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
import de.steamwar.mixin.fixture.target.Server;
import de.steamwar.mixin.fixture.valid.MissingRequirementMixin;
import de.steamwar.mixin.fixture.valid.PresentRequirementMixin;
import org.junit.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;

import java.net.URL;
import java.net.URLClassLoader;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static de.steamwar.mixin.Fixtures.bytes;
import static de.steamwar.mixin.Fixtures.nodes;
import static org.junit.Assert.*;

public class MixinTransformerTest {

    private static final String SERVER = Server.class.getName().replace('.', '/');
    private static final String PLUGIN = "de/steamwar/mixin/fixture/missing/Plugin";

    @Test
    public void mixinWithMissingRequirementIsNotApplied() {
        assertNull(transform(new MixinApplier(nodes(MissingRequirementMixin.class)), Set.of()));
    }

    @Test
    public void requirementVisibleToTheClassLoaderIsApplied() {
        assertNotNull(transform(new MixinApplier(nodes(PresentRequirementMixin.class)), Set.of()));
    }

    @Test
    public void requirementInAPluginJarIsApplied() {
        assertNotNull(transform(new MixinApplier(nodes(MissingRequirementMixin.class)), Set.of(PLUGIN)));
    }

    @Test
    public void otherMixinsOfTheTargetStillApply() {
        assertNotNull(transform(new MixinApplier(nodes(MissingRequirementMixin.class, PresentRequirementMixin.class)), Set.of()));
    }

    @Test
    public void serverClassesWaitUntilTheMixinsAreLoaded() throws Exception {
        MixinTransformer transformer = new MixinTransformer(false);
        // Paperclip loads the server in its own class loader
        ClassLoader serverLoader = new URLClassLoader(new URL[0], MixinTransformerTest.class.getClassLoader());
        CompletableFuture<byte[]> transformed = CompletableFuture.supplyAsync(() -> transformer.transform(serverLoader, SERVER, null, null, bytes(Server.class)));
        Thread.sleep(100);
        assertFalse(transformed.isDone());

        transformer.ready(new MixinApplier(nodes(PresentRequirementMixin.class)), null, Set.of());
        assertNotNull(transformed.get(10, TimeUnit.SECONDS));
    }

    @Test
    public void systemClassesDoNotWaitForTheMixins() {
        // The loader thread loads ASM and agent classes from the system class loader itself
        MixinTransformer transformer = new MixinTransformer(false);
        assertNull(transformer.transform(ClassLoader.getSystemClassLoader(), "org/objectweb/asm/ClassWriter", null, null, new byte[0]));
        transformer.ready(new MixinApplier(nodes(PresentRequirementMixin.class)), null, Set.of());
        assertNotNull(transformer.transform(ClassLoader.getSystemClassLoader(), SERVER, null, null, bytes(Server.class)));
    }

    @Test
    public void targetsArePatchedAheadInTheServerClassLoader() throws Exception {
        MixinApplier mixins = new MixinApplier(nodes(PresentRequirementMixin.class));
        MixinTransformer transformer = new MixinTransformer(true);
        transformer.ready(mixins, null, Set.of());
        ClassLoader serverLoader = new URLClassLoader(new URL[0], MixinTransformerTest.class.getClassLoader());

        // The first class of the server class loader starts it
        assertNull(transformer.transform(serverLoader, "de/steamwar/Other", null, null, new byte[0]));
        assertEquals(Long.valueOf(1), transformer.patchingAhead().get(10, TimeUnit.SECONDS));
        assertArrayEquals(mixins.apply(bytes(Server.class)), transformer.transform(serverLoader, SERVER, null, null, bytes(Server.class)));
    }

    @Test
    public void changedBytesArePatchedAgain() throws Exception {
        MixinApplier mixins = new MixinApplier(nodes(PresentRequirementMixin.class));
        MixinTransformer transformer = new MixinTransformer(true);
        transformer.ready(mixins, null, Set.of());
        ClassLoader serverLoader = new URLClassLoader(new URL[0], MixinTransformerTest.class.getClassLoader());
        transformer.transform(serverLoader, "de/steamwar/Other", null, null, new byte[0]);
        transformer.patchingAhead().get(10, TimeUnit.SECONDS);

        // e.g. another agent changed the class before this one
        ClassWriter writer = new ClassWriter(0);
        new ClassReader(bytes(Server.class)).accept(writer, ClassReader.SKIP_DEBUG);
        byte[] changed = writer.toByteArray();
        assertArrayEquals(mixins.apply(changed), transformer.transform(serverLoader, SERVER, null, null, changed));
    }

    @Test
    public void classLoadersWithoutTargetsAreNotPatchedAhead() {
        MixinTransformer transformer = new MixinTransformer(true);
        transformer.ready(new MixinApplier(nodes(PresentRequirementMixin.class)), null, Set.of());
        transformer.transform(new URLClassLoader(new URL[0], ClassLoader.getPlatformClassLoader()), "de/steamwar/Other", null, null, new byte[0]);
        assertNull(transformer.patchingAhead());
    }

    @Test
    public void mixinsWithMissingRequirementsAreNotPatchedAhead() throws Exception {
        MixinTransformer transformer = new MixinTransformer(true);
        transformer.ready(new MixinApplier(nodes(MissingRequirementMixin.class)), null, Set.of());
        ClassLoader serverLoader = new URLClassLoader(new URL[0], MixinTransformerTest.class.getClassLoader());
        transformer.transform(serverLoader, "de/steamwar/Other", null, null, new byte[0]);
        assertEquals(Long.valueOf(0), transformer.patchingAhead().get(10, TimeUnit.SECONDS));
        assertNull(transformer.transform(serverLoader, SERVER, null, null, bytes(Server.class)));
    }

    private static byte[] transform(MixinApplier mixins, Set<String> pluginClasses) {
        MixinTransformer transformer = new MixinTransformer(mixins, null, pluginClasses);
        return transformer.transform(MixinTransformerTest.class.getClassLoader(), SERVER, null, null, bytes(Server.class));
    }
}
