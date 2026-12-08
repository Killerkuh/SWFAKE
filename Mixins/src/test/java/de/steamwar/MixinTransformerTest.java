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

import java.util.Set;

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

    private static byte[] transform(MixinApplier mixins, Set<String> pluginClasses) {
        MixinTransformer transformer = new MixinTransformer(mixins, null, pluginClasses);
        return transformer.transform(MixinTransformerTest.class.getClassLoader(), SERVER, null, null, bytes(Server.class));
    }
}
