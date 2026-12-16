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

import de.steamwar.mixin.Mixin;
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
    /**
     * target -> names of the target methods whose since fingerprints its mixins may check, only these get
     * fingerprinted (hashing every method of large targets like MinecraftServer is a large part of the startup time)
     */
    private final Map<String, Set<String>> checkedMethods = new HashMap<>();
    /** Put {@link de.steamwar.mixin.Patched} on everything that changes, for the mixed jars of the build */
    final boolean markChanges;
    final Fingerprints fingerprintCheck;
    final List<String> fingerprintProblems = new ArrayList<>();
    /** mixin -> level, for {@link #without(Set)} */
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
            if (mixins.put(node.name, node) != null) throw new MixinException("Mixin " + node.name.replace('/', '.') + " exists twice");
            targetsOf.put(node.name, targets);
        }
        for (ClassNode node : mixins.values()) {
            for (String target : targetsOf.get(node.name)) {
                byTarget.computeIfAbsent(target, t -> new ArrayList<>()).add(node);
                targets.add(target);
                if (fingerprintCheck != Fingerprints.IGNORE) collectCheckedMethods(node, checkedMethods.computeIfAbsent(target, t -> new HashSet<>()));
            }
            for (AnnotationApplier applier : appliers) applier.register(this, node, targetsOf.get(node.name));
        }
        for (List<ClassNode> classMixins : byTarget.values()) PriorityApplier.sort(classMixins, levels);
    }

    /** Names of the target methods the mixin may check the fingerprints of, see {@link MixinTarget#fingerprints} */
    Set<String> checkedMethods(String target) {
        return checkedMethods.getOrDefault(target, Set.of());
    }

    /**
     * A superset of the methods the mixin checks: its own method names (@Overwrite, @Surround) and the method of
     * every annotation that changes code in a target method (@Redirect, @ModifyConstant, also repeated ones)
     */
    private static void collectCheckedMethods(ClassNode mixin, Set<String> names) {
        collectAnnotatedMethods(mixin.visibleAnnotations, names);
        collectAnnotatedMethods(mixin.invisibleAnnotations, names);
        for (MethodNode method : mixin.methods) {
            names.add(method.name);
            collectAnnotatedMethods(method.visibleAnnotations, names);
            collectAnnotatedMethods(method.invisibleAnnotations, names);
        }
        for (FieldNode field : mixin.fields) {
            collectAnnotatedMethods(field.visibleAnnotations, names);
            collectAnnotatedMethods(field.invisibleAnnotations, names);
        }
    }

    private static void collectAnnotatedMethods(List<AnnotationNode> annotations, Set<String> names) {
        if (annotations == null) return;
        for (AnnotationNode annotation : annotations) collectAnnotatedMethods(annotation, names);
    }

    /** "method" values of the annotation and of the annotations nested in it, without descriptor */
    private static void collectAnnotatedMethods(AnnotationNode annotation, Set<String> names) {
        if (annotation.values == null) return;
        for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
            Object value = annotation.values.get(i + 1);
            if ("method".equals(annotation.values.get(i)) && value instanceof String spec) {
                int descStart = spec.indexOf('(');
                names.add(descStart < 0 ? spec : spec.substring(0, descStart));
            } else if (value instanceof AnnotationNode nested) {
                collectAnnotatedMethods(nested, names);
            } else if (value instanceof List<?> list) {
                for (Object element : list) {
                    if (element instanceof AnnotationNode nested) collectAnnotatedMethods(nested, names);
                }
            }
        }
    }

    public static boolean isMixin(ClassNode node) {
        return annotation(node.invisibleAnnotations, node.visibleAnnotations, Mixin.class) != null;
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

    /**
     * @return internal names of the classes the mixin requires (see {@link Mixin#requires()})
     */
    public static List<String> requiredClassesOf(ClassNode node) {
        AnnotationNode mixin = annotation(node.invisibleAnnotations, node.visibleAnnotations, Mixin.class);
        if (mixin == null || !(value(mixin, "requires") instanceof List<?> names)) return List.of();
        return names.stream().map(name -> ((String) name).replace('.', '/')).toList();
    }

    /** mixin -> internal names of the classes it requires, only mixins with requirements */
    public Map<String, List<String>> requirements() {
        Map<String, List<String>> requirements = new TreeMap<>();
        for (ClassNode node : mixins.values()) {
            List<String> required = requiredClassesOf(node);
            if (!required.isEmpty()) requirements.put(node.name, required);
        }
        return requirements;
    }

    /** An applier with the same settings, but without the given mixins */
    public MixinApplier without(Set<String> left) {
        List<ClassNode> remaining = mixins.values().stream().filter(mixin -> !left.contains(mixin.name)).toList();
        return new MixinApplier(remaining, markChanges, fingerprintCheck, levels);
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
