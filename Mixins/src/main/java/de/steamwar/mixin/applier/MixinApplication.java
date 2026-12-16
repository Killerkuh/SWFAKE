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

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.*;

import java.util.*;
import java.util.function.Supplier;

import static de.steamwar.mixin.applier.Bytecode.*;

/** One mixin applied to one target: the shared helpers of the {@link AnnotationApplier}s */
final class MixinApplication {
    final MixinApplier applier;
    final MixinTarget mixinTarget;
    final ClassNode target;
    final ClassNode mixin;
    /** Copy of the mixin with all mixin types replaced by their targets, members in the same order */
    final ClassNode remapped;
    /** Simple name of the mixin, keeps the names this mixin adds apart from the ones of other mixins */
    final String tag;
    /** Names of target methods this mixin renamed to private methods (the originals of surrounds) */
    final Set<String> renamedOriginals = new HashSet<>();
    /** Names of the non-static final fields this mixin added */
    final Set<String> addedFinalFields = new HashSet<>();
    private final Map<AnnotationApplier, Object> data = new HashMap<>();

    MixinApplication(MixinTarget mixinTarget, ClassNode mixin) {
        this.applier = mixinTarget.applier;
        this.mixinTarget = mixinTarget;
        this.target = mixinTarget.node;
        this.mixin = mixin;
        this.tag = mixin.name.substring(Math.max(mixin.name.lastIndexOf('/'), mixin.name.lastIndexOf('$')) + 1);

        if ((mixin.version & 0xFFFF) > (target.version & 0xFFFF)) {
            throw error("compiled for a newer class file version (" + (mixin.version & 0xFFFF) + ") than the target (" + (target.version & 0xFFFF) + ")");
        }
        this.remapped = remap();
    }

    private ClassNode remap() {
        // Types of other mixins are only known for mixins with one target
        Map<String, String> mapping = new HashMap<>();
        applier.targetsOf.forEach((name, targets) -> {
            if (targets.size() == 1) mapping.put(name, targets.get(0));
        });
        mapping.put(mixin.name, target.name);
        for (MethodNode method : mixin.methods) {
            if ((method.access & Opcodes.ACC_SYNTHETIC) != 0 && method.name.startsWith("lambda$")) {
                // javac names lambdas lambda$method$0, keep them apart from the target's own lambdas
                mapping.put(mixin.name + "." + method.name + method.desc, "lambda$" + tag + "$" + method.name.substring("lambda$".length()));
            }
        }
        for (AnnotationApplier annotationApplier : applier.appliers) annotationApplier.remap(this, mapping);

        ClassNode node = new ClassNode();
        // accept resets and reassigns the labels of the shared mixin node, targets are patched on several threads
        synchronized (mixin) {
            mixin.accept(new ClassRemapper(node, new SimpleRemapper(mapping)));
        }
        return node;
    }

    /** State of an applier for this mixin on this target, created on first use */
    @SuppressWarnings("unchecked")
    <T> T data(AnnotationApplier owner, Supplier<T> create) {
        return (T) data.computeIfAbsent(owner, o -> create.get());
    }

    /** Every member goes to the first applier that claims it */
    void merge() {
        applier.appliers.forEach(annotationApplier -> annotationApplier.mergeClass(this));
        for (String itf : remapped.interfaces) {
            if (target.interfaces.contains(itf)) continue;
            target.interfaces.add(itf);
            markClass("implements " + itf.replace('/', '.'));
        }

        for (int i = 0; i < mixin.fields.size(); i++) {
            FieldNode source = mixin.fields.get(i);
            FieldNode field = remapped.fields.get(i);
            if (applier.appliers.stream().noneMatch(annotationApplier -> annotationApplier.mergeField(this, source, field))) {
                throw error("field " + field.name + ": needs @Add, @Shadow or a @ModifyConstant");
            }
        }

        for (int i = 0; i < mixin.methods.size(); i++) {
            MethodNode source = mixin.methods.get(i);
            MethodNode method = remapped.methods.get(i);
            if (applier.appliers.stream().anyMatch(annotationApplier -> annotationApplier.mergeMethod(this, source, method))) continue;

            if (method.name.equals("<init>")) {
                // Constructor that only exists so the mixin compiles, e.g. javac's default constructor
                MethodInsnNode call = findInitCall(method);
                if (call == null || !onlyReturnAfter(call)) {
                    throw error(describe(method) + ": constructors without annotation must be empty (use @Initializer to initialize added fields), or annotate it with @Add, @Overwrite or @Surround");
                }
            } else {
                throw error(describe(method) + ": needs @Add, @Shadow, @Overwrite, @Surround, @Original, @Initializer, @CopyConstructor, a @ModifyConstant or a @Redirect");
            }
        }

        applier.appliers.forEach(annotationApplier -> annotationApplier.afterMerge(this));

        for (InnerClassNode inner : remapped.innerClasses) {
            if (inner.name.equals(target.name) || inner.name.startsWith(mixin.name + "$")) continue;
            if (target.innerClasses.stream().noneMatch(existing -> existing.name.equals(inner.name))) {
                target.innerClasses.add(inner);
            }
        }
    }

    /** Adds a method of the mixin to the target */
    void add(MethodNode method) {
        if (findMethod(target, method.name, method.desc) != null) {
            throw error(describe(method) + ": target already has this method");
        }
        prepare(method);
        target.methods.add(method);
    }

    /** Adds a field of the mixin to the target, marked with the change unless javac generated it */
    void addField(FieldNode field, String change) {
        FieldNode existing = findField(target, field.name);
        if (existing != null) {
            // e.g. $assertionsDisabled, both sides initialize it the same way
            if ((field.access & Opcodes.ACC_SYNTHETIC) != 0 && existing.desc.equals(field.desc)) return;
            throw error("field " + field.name + ": target already has a field with this name");
        }
        strip(field.visibleAnnotations);
        strip(field.invisibleAnnotations);
        target.fields.add(field);
        if ((field.access & Opcodes.ACC_SYNTHETIC) == 0) markField(field, change);
        if (!isStatic(field.access) && (field.access & Opcodes.ACC_FINAL) != 0) addedFinalFields.add(field.name);
    }

    /** Last fixes on mixin code before it is moved into the target. */
    void prepare(MethodNode method) {
        strip(method.visibleAnnotations);
        strip(method.invisibleAnnotations);
        if (method.invisibleParameterAnnotations != null) {
            for (List<AnnotationNode> parameter : method.invisibleParameterAnnotations) strip(parameter);
        }

        for (AbstractInsnNode insn : method.instructions) {
            if (!(insn instanceof MethodInsnNode call)) continue;

            // Renamed originals are private
            if (call.owner.equals(target.name) && renamedOriginals.contains(call.name) && call.getOpcode() != Opcodes.INVOKESTATIC) {
                call.setOpcode(Opcodes.INVOKESPECIAL);
                call.itf = false;
            }
            // super.foo() only means the same in the target if both have the same superclass
            if (call.getOpcode() == Opcodes.INVOKESPECIAL && !call.name.equals("<init>") && call.owner.equals(remapped.superName) && !remapped.superName.equals(target.superName)) {
                throw error(describe(method) + ": calls super." + call.name + ", the mixin has to extend " + target.superName.replace('/', '.'));
            }
        }
    }

    /** The target method with the name and descriptor of the mixin method */
    MethodNode targetMethod(MethodNode method, String annotation) {
        MethodNode original = findMethod(target, method.name, method.desc);
        if (original == null) throw error(annotation + " " + describe(method) + ": no such method in target");
        if (isStatic(original.access) != isStatic(method.access)) {
            throw error(annotation + " " + describe(method) + ": static-ness differs from target");
        }
        if (!annotation.equals("@Shadow") && (original.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) {
            throw error(annotation + " " + describe(method) + ": target method has no body");
        }
        return original;
    }

    /** The target method an annotation changes code in: "tick", or "tick(I)V" if it is overloaded */
    MethodNode codeTarget(String where, String spec) {
        int descStart = spec.indexOf('(');
        String name = descStart < 0 ? spec : spec.substring(0, descStart);
        String desc = descStart < 0 ? null : spec.substring(descStart);

        List<MethodNode> candidates = new ArrayList<>();
        for (MethodNode method : target.methods) {
            if (method.name.equals(name) && (desc == null || method.desc.equals(desc))) candidates.add(method);
        }
        if (candidates.isEmpty()) throw error(where + ": no method " + spec + " in target");
        if (candidates.size() > 1) {
            throw error(where + ": " + name + " is overloaded, add the descriptor: " + candidates.stream().map(m -> name + m.desc).toList());
        }
        MethodNode method = candidates.get(0);
        if ((method.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) throw error(where + ": " + describe(method) + " has no body");
        return method;
    }

    /** The occurrences listed in the ordinal of the annotation, all of them if it is empty */
    @SuppressWarnings("unchecked")
    List<AbstractInsnNode> select(String where, AnnotationNode annotation, MethodNode method, List<AbstractInsnNode> matches, String what) {
        List<Integer> ordinals = (List<Integer>) value(annotation, "ordinal");
        if (ordinals == null || ordinals.isEmpty()) return matches;

        List<AbstractInsnNode> selected = new ArrayList<>();
        for (int ordinal : new TreeSet<>(ordinals)) {
            if (ordinal < 0 || ordinal >= matches.size()) {
                throw error(where + ": ordinal " + ordinal + ", but " + describe(method) + " has only " + matches.size() + " occurrences of " + what);
            }
            selected.add(matches.get(ordinal));
        }
        return selected;
    }

    /** Checks the since fingerprint of the annotation against the target method before any mixin changed it */
    void checkFingerprint(String where, MethodNode method, AnnotationNode annotation) {
        MixinApplier.Fingerprints check = applier.fingerprintCheck;
        if (check == MixinApplier.Fingerprints.IGNORE) return;
        String actual = mixinTarget.fingerprints.get(method.name + method.desc);
        // A gap in MixinApplier.collectCheckedMethods, the method would otherwise be reported with fingerprint "null"
        if (actual == null) throw new IllegalStateException(describe(method) + " of " + target.name + " was not fingerprinted before the mixins changed it");
        Object since = value(annotation, "since");
        String prefix = mixinName() + " -> " + target.name.replace('/', '.') + ": " + where + ": ";
        // Mixins with several targets list one fingerprint per target
        boolean severalTargets = applier.targetsOf.get(mixin.name).size() > 1;
        List<String> accepted = since == null ? List.of() : Arrays.stream(((String) since).split(",")).map(String::strip).filter(v -> !v.isEmpty()).toList();
        if (check == MixinApplier.Fingerprints.ENFORCE) {
            if (accepted.isEmpty()) {
                throw error(where + ": has no since fingerprint, it was not built by the mixins Gradle plugin");
            }
            if (!accepted.contains(actual)) {
                throw error(where + ": " + describe(method) + " on this server (fingerprint \"" + actual + "\") is not the one the mixin was built against (since \""
                        + since + "\"). The server runs a different jar than the build, update the build's server dependency and review the mixin.");
            }
            return;
        }
        if (accepted.isEmpty()) {
            // Names the target method: a repeated annotation on one handler changes several of them
            applier.fingerprintProblems.add(prefix + "in " + describe(method) + " " + (severalTargets ? "add \"" + actual + "\" to since (comma separated, one per target)" : "add since = \"" + actual + "\""));
        } else if (!accepted.contains(actual)) {
            applier.fingerprintProblems.add(prefix + describe(method) + " changed since \"" + since + "\", review the mixin, then "
                    + (severalTargets ? "replace this target's fingerprint in since with \"" + actual + "\"" : "set since = \"" + actual + "\""));
        }
    }

    /** Mixin constructors have to call a constructor of the superclass of the target, or another one of the target */
    void checkConstructorCall(MethodNode constructor, String annotation) {
        MethodInsnNode call = findInitCall(constructor);
        if (call == null) throw error(annotation + " " + describe(constructor) + ": no super(...) call found");
        if (!call.owner.equals(target.superName) && !call.owner.equals(target.name)) {
            throw error(annotation + " " + describe(constructor) + ": calls a constructor of " + call.owner.replace('/', '.') + ", the mixin has to extend " + target.superName.replace('/', '.'));
        }
    }

    void mark(MethodNode method, String change) {
        mixinTarget.mark(method, change + " by " + mixinName());
    }

    void markField(FieldNode field, String change) {
        if (applier.markChanges) field.invisibleAnnotations = Bytecode.mark(field.invisibleAnnotations, change + " by " + mixinName());
    }

    void markClass(String change) {
        if (applier.markChanges) target.invisibleAnnotations = Bytecode.mark(target.invisibleAnnotations, change + " by " + mixinName());
    }

    String mixinName() {
        return mixin.name.replace('/', '.');
    }

    static String describe(MethodNode method) {
        return method.name + method.desc;
    }

    /** Access of a method the mixin adds as helper: private */
    static int makePrivate(int access) {
        return (access & ~(Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED)) | Opcodes.ACC_PRIVATE;
    }

    MixinException error(String message) {
        return new MixinException(mixinName() + " -> " + target.name.replace('/', '.') + ": " + message);
    }
}
