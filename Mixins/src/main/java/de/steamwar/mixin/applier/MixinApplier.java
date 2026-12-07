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

import de.steamwar.mixin.Accessible;
import de.steamwar.mixin.Add;
import de.steamwar.mixin.Extendable;
import de.steamwar.mixin.Mixin;
import de.steamwar.mixin.Mutable;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InnerClassNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.*;
import java.util.function.BiConsumer;

import static de.steamwar.mixin.applier.Bytecode.*;

/**
 * Applies mixins (see {@link Mixin}) to their target classes. Used by the agent at class load and by the build
 * (MixinTool) on the library jars, so both see the same result.
 * <p>
 * Each mixin annotation has its {@link AnnotationApplier} in this package, this class runs them in phases over
 * every mixin of a target (see {@link #apply(ClassNode)}).
 * <p>
 * Mixin code is copied with its stack map frames, every operation keeps the stack layout of the copied code, so no
 * frames have to be computed (which would need the class hierarchy).
 */
public final class MixinApplier {

    /** How the since fingerprints of the target methods are checked */
    public enum Fingerprints {
        /** Not checked */
        IGNORE,
        /** Missing and outdated ones are collected in {@link #fingerprintProblems()}, for the build */
        COLLECT,
        /**
         * The first missing or outdated one throws, for the agent: the server runs a different jar than the build
         * compiled the mixins against
         */
        ENFORCE
    }

    /**
     * In the order members are claimed in: the first applier whose annotation a member has takes it. Overwrites and
     * code changes go before the surrounds, which rename the original methods.
     */
    final List<AnnotationApplier> appliers = List.of(
            new OverwriteApplier(),
            new ModifyConstantApplier(),
            new RedirectApplier(),
            new CopyConstructorApplier(),
            new ShadowApplier(),
            new AccessibleApplier(),
            new MutableApplier(),
            new ExtendableApplier(),
            new SurroundApplier(),
            new InitializerApplier(),
            new AddApplier(),
            // Its finish() runs after the initializers are injected
            new StaticInitializerApplier()
    );

    /** Sorted by name, so mixins on the same target are always applied in the same order */
    private final Map<String, ClassNode> mixins = new TreeMap<>();
    /** mixin -> targets */
    final Map<String, List<String>> targetsOf = new HashMap<>();
    private final Map<String, List<ClassNode>> byTarget = new HashMap<>();
    /** All classes to transform: mixin targets and e.g. the outer classes of accessible nested classes */
    private final Set<String> targets = new HashSet<>();
    /** Put {@link de.steamwar.mixin.Patched} on everything that changes, for the mixed jars of the build */
    final boolean markChanges;
    final Fingerprints fingerprintCheck;
    final List<String> fingerprintProblems = new ArrayList<>();
    /** mixin -> level, to build an applier without the failing optional mixins */
    private final Map<String, Integer> levels;

    /** No markers, no fingerprint checks */
    public MixinApplier(Collection<ClassNode> mixinNodes) {
        this(mixinNodes, false, Fingerprints.IGNORE);
    }

    public MixinApplier(Collection<ClassNode> mixinNodes, boolean markChanges, boolean checkFingerprints) {
        this(mixinNodes, markChanges, checkFingerprints ? Fingerprints.COLLECT : Fingerprints.IGNORE);
    }

    public MixinApplier(Collection<ClassNode> mixinNodes, boolean markChanges, Fingerprints fingerprintCheck) {
        this(mixinNodes, markChanges, fingerprintCheck, Map.of());
    }

    /**
     * @param levels mixin -> level of its module: how many modules with mixins the module builds on. Mixins of equal
     *               {@link de.steamwar.mixin.Priority} are applied in ascending level, so the mixins of a module see
     *               what the modules it builds on changed. Missing mixins have level 0.
     */
    public MixinApplier(Collection<ClassNode> mixinNodes, boolean markChanges, Fingerprints fingerprintCheck, Map<String, Integer> levels) {
        this.markChanges = markChanges;
        this.fingerprintCheck = fingerprintCheck;
        this.levels = levels;
        for (ClassNode node : mixinNodes) {
            List<String> targets = targetsOf(node);
            if (targets == null) throw new MixinException(node.name.replace('/', '.') + " is not annotated with @Mixin");
            if (isOptional(node)) checkOptional(node);
            if (mixins.put(node.name, node) != null) throw new MixinException("Mixin " + node.name.replace('/', '.') + " exists twice");
            targetsOf.put(node.name, targets);
        }
        for (ClassNode node : mixins.values()) {
            for (String target : targetsOf.get(node.name)) {
                byTarget.computeIfAbsent(target, t -> new ArrayList<>()).add(node);
                targets.add(target);
            }
            for (AnnotationApplier applier : appliers) applier.register(this, node, targetsOf.get(node.name));
        }
        for (List<ClassNode> classMixins : byTarget.values()) PriorityApplier.sort(classMixins, levels);
    }

    public static boolean isMixin(ClassNode node) {
        return annotation(node.invisibleAnnotations, node.visibleAnnotations, Mixin.class) != null;
    }

    /** {@link Mixin#optional()} */
    public static boolean isOptional(ClassNode node) {
        AnnotationNode mixin = annotation(node.invisibleAnnotations, node.visibleAnnotations, Mixin.class);
        return mixin != null && Boolean.TRUE.equals(value(mixin, "optional"));
    }

    /** Plugin code cannot rely on an optional mixin, it may not change what plugin code compiles against */
    private static void checkOptional(ClassNode node) {
        List<String> errors = new ArrayList<>();
        if (annotation(node.invisibleAnnotations, node.visibleAnnotations, Accessible.class) != null) errors.add("@Accessible");
        if (annotation(node.invisibleAnnotations, node.visibleAnnotations, Extendable.class) != null) errors.add("@Extendable");
        if (!node.interfaces.isEmpty()) errors.add("implemented interfaces");
        for (FieldNode field : node.fields) {
            if (annotation(field, Accessible.class) != null || annotation(field, Mutable.class) != null) errors.add("@Accessible/@Mutable field " + field.name);
            if (annotation(field, Add.class) != null && (field.access & Opcodes.ACC_PRIVATE) == 0) errors.add("non-private @Add field " + field.name);
        }
        for (MethodNode method : node.methods) {
            if (annotation(method, Accessible.class) != null || annotation(method, Extendable.class) != null) errors.add("@Accessible/@Extendable method " + method.name);
            if (annotation(method, Add.class) != null && (method.access & Opcodes.ACC_PRIVATE) == 0) errors.add("non-private @Add method " + method.name);
        }
        if (!errors.isEmpty()) {
            throw new MixinException(node.name.replace('/', '.') + ": optional mixins may only change behaviour, plugin code cannot rely on them. Not allowed: " + String.join(", ", errors));
        }
    }

    /**
     * @return internal names of the targets, or null if the class is not a mixin
     */
    public static List<String> targetsOf(ClassNode node) {
        AnnotationNode mixin = annotation(node.invisibleAnnotations, node.visibleAnnotations, Mixin.class);
        if (mixin == null) return null;

        Set<String> targets = new LinkedHashSet<>();
        if (value(mixin, "value") instanceof List<?> types) {
            for (Object type : types) targets.add(((Type) type).getInternalName());
        }
        if (value(mixin, "target") instanceof List<?> names) {
            for (Object name : names) targets.add(((String) name).replace('.', '/'));
        }
        if (targets.isEmpty()) throw new MixinException(node.name.replace('/', '.') + ": @Mixin needs a target class");
        return List.copyOf(targets);
    }

    /** Internal names of all classes that have mixins, or that have to change for other reasons */
    public Set<String> targets() {
        return Collections.unmodifiableSet(targets);
    }

    /** For {@link AnnotationApplier#register}: a class that has to be transformed although it has no mixin */
    void transformAlso(String className) {
        targets.add(className);
    }

    /** Internal names of all mixins */
    public Set<String> mixinNames() {
        return Collections.unmodifiableSet(mixins.keySet());
    }

    /**
     * Missing or outdated since fingerprints of all classes applied so far. They are collected instead of thrown,
     * so the build can report all of them at once.
     */
    public List<String> fingerprintProblems() {
        return Collections.unmodifiableList(fingerprintProblems);
    }

    /**
     * @return the transformed class, or null if the class has no mixins
     */
    public byte[] apply(byte[] classBytes) {
        ClassNode node = new ClassNode();
        new ClassReader(classBytes).accept(node, ClassReader.EXPAND_FRAMES);
        if (!apply(node)) return null;

        // Frames are copied, only max stack/locals are recomputed (needs no class hierarchy)
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }

    /**
     * For the agent: like {@link #apply(byte[])}, but optional mixins (see {@link Mixin#optional()}) of the class that
     * cannot be applied are left out. Failing required mixins still throw.
     *
     * @param skipped gets every left out optional mixin and why
     */
    public byte[] applyOrSkipOptional(byte[] classBytes, BiConsumer<String, RuntimeException> skipped) {
        try {
            return apply(classBytes);
        } catch (RuntimeException e) {
            String className = new ClassReader(classBytes).getClassName();
            List<String> optional = byTarget.getOrDefault(className, List.of()).stream().filter(MixinApplier::isOptional).map(mixin -> mixin.name).toList();
            if (optional.isEmpty()) throw e;

            // Only the required mixins, then add the optional ones one by one in their usual order
            Set<String> left = new HashSet<>(optional);
            byte[] result = without(left).apply(classBytes);
            for (String mixin : optional) {
                left.remove(mixin);
                try {
                    result = without(left).apply(classBytes);
                } catch (RuntimeException failure) {
                    left.add(mixin);
                    skipped.accept(mixin, failure);
                }
            }
            return result;
        }
    }

    private MixinApplier without(Set<String> left) {
        List<ClassNode> remaining = mixins.values().stream().filter(mixin -> !left.contains(mixin.name)).toList();
        return new MixinApplier(remaining, markChanges, fingerprintCheck, levels);
    }

    /**
     * Applies all mixins of the class. The node has to be read with {@link ClassReader#EXPAND_FRAMES}.
     * <p>
     * Each phase runs for all mixins of the target before the next one starts: checks, overwrites, changes inside
     * target methods, merging the members into the target, then finishing the target (constructors, initializers).
     *
     * @return false if the class has no mixins
     */
    public boolean apply(ClassNode target) {
        boolean innerClassesChanged = patchInnerClasses(target);
        List<ClassNode> classMixins = byTarget.get(target.name);
        if (classMixins == null) return innerClassesChanged;
        if ((target.access & Opcodes.ACC_INTERFACE) != 0) {
            throw new MixinException(target.name.replace('/', '.') + ": mixins into interfaces are not supported");
        }

        MixinTarget mixinTarget = new MixinTarget(this, target);
        List<MixinApplication> applications = new ArrayList<>();
        for (ClassNode mixin : classMixins) {
            applications.add(new MixinApplication(mixinTarget, mixin));
            if (markChanges) target.invisibleAnnotations = mark(target.invisibleAnnotations, "by " + mixin.name.replace('/', '.'));
        }

        for (MixinApplication application : applications) appliers.forEach(applier -> applier.validate(application));
        for (MixinApplication application : applications) appliers.forEach(applier -> applier.overwrite(application));
        for (MixinApplication application : applications) appliers.forEach(applier -> applier.modifyCode(application));
        applications.forEach(MixinApplication::merge);
        appliers.forEach(applier -> applier.finish(mixinTarget));
        return true;
    }

    /** InnerClasses entries of classes made accessible or extendable, in any class that lists them */
    private boolean patchInnerClasses(ClassNode node) {
        boolean changed = false;
        for (InnerClassNode inner : node.innerClasses) {
            for (AnnotationApplier applier : appliers) changed |= applier.patchInnerClass(inner);
        }
        if (changed && markChanges) node.invisibleAnnotations = mark(node.invisibleAnnotations, "nested classes made @Accessible or @Extendable");
        return changed;
    }
}
