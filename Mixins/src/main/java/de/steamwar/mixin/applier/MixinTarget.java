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

package de.steamwar.mixin.applier;

import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import static de.steamwar.mixin.applier.Bytecode.fingerprint;

/** State shared by all mixins of one target class */
final class MixinTarget {
    final MixinApplier applier;
    final ClassNode node;
    /**
     * name + desc -> fingerprint of the methods before any mixin changed them, only of the methods the mixins may
     * check ({@link MixinApplier#checkedMethods})
     */
    final Map<String, String> fingerprints = new HashMap<>();
    /** name + desc of the methods whose body an @Overwrite replaced */
    final Set<String> overwritten = new HashSet<>();
    /** Generated constructors that copy every field, the initializers do not run in them */
    final Set<MethodNode> copyConstructors = new HashSet<>();
    private final Map<AnnotationApplier, Object> data = new HashMap<>();

    MixinTarget(MixinApplier applier, ClassNode node) {
        this.applier = applier;
        this.node = node;
        if (applier.fingerprintCheck != MixinApplier.Fingerprints.IGNORE) {
            Set<String> checked = applier.checkedMethods(node.name);
            for (MethodNode method : node.methods) {
                if (checked.contains(method.name)) fingerprints.put(method.name + method.desc, fingerprint(method));
            }
        }
    }

    /** State of an applier for this target, created on first use */
    @SuppressWarnings("unchecked")
    <T> T data(AnnotationApplier owner, Supplier<T> create) {
        return (T) data.computeIfAbsent(owner, o -> create.get());
    }

    void mark(MethodNode method, String entry) {
        if (applier.markChanges) method.invisibleAnnotations = Bytecode.mark(method.invisibleAnnotations, entry);
    }

    String name() {
        return node.name.replace('/', '.');
    }
}
