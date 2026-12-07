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

import de.steamwar.mixin.ServerType;
import de.steamwar.mixin.applier.MixinApplier;
import de.steamwar.mixin.applier.MixinException;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Build step of the mixins Gradle plugin: applies the compiled mixins of a module and of all modules it builds on to
 * its library jars (Minecraft, Paper API), so the main code compiles against what the mixins add, and writes the
 * indexes the agent reads (see {@link MixinLoader}). The {@link ServerType}s go into their own jar, the main code
 * compiles against it.
 * <p>
 * The mixins of all modules are applied together and in the same order as on the server, so the mixed jars are what
 * the server runs if it has these plugins.
 * <p>
 * Usage: {@code java -jar Mixins.jar [--mixins <classes dir> <index file> <server types jar>]
 * [--upstream <classes dir> <index file>]... [<library jar> <output jar>]...}
 * <ul>
 *     <li>{@code --mixins}: the mixins and server types of the module, their indexes are written</li>
 *     <li>{@code --upstream}: the compiled mixins and the index of a module this one builds on, also transitively.
 *     The level of the module is the number of these.</li>
 *     <li>Without any mixins no mixed jars are written</li>
 * </ul>
 */
public final class MixinTool {
    private MixinTool() {
        throw new IllegalStateException("Utility class");
    }

    private static final String USAGE = "Usage: MixinTool [--mixins <classes dir> <index file> <server types jar>] [--upstream <classes dir> <index file>]... [<library jar> <output jar>]...";

    /** The own mixins of the module, null if only the mixins of upstream modules are applied */
    record Module(Path classes, Path index, Path serverTypesJar) {}

    record Upstream(Path classes, Path index) {}

    public static void main(String[] args) throws IOException {
        Module module = null;
        List<Upstream> upstreams = new ArrayList<>();
        List<String> jars = new ArrayList<>();
        try {
            for (int i = 0; i < args.length; i++) {
                switch (args[i]) {
                    case "--mixins" -> {
                        if (module != null) throw new IllegalArgumentException("--mixins given twice");
                        module = new Module(Path.of(args[++i]), Path.of(args[++i]), Path.of(args[++i]));
                    }
                    case "--upstream" -> upstreams.add(new Upstream(Path.of(args[++i]), Path.of(args[++i])));
                    default -> jars.add(args[i]);
                }
            }
            if (jars.size() % 2 != 0) throw new IllegalArgumentException("library jars need an output jar each");
        } catch (IndexOutOfBoundsException | IllegalArgumentException e) {
            System.err.println(USAGE);
            System.exit(1);
        }

        try {
            run(module, upstreams, jars);
        } catch (MixinException e) {
            System.err.println("Mixin error: " + e.getMessage());
            System.exit(1);
        }
    }

    static void run(Module module, List<Upstream> upstreams, List<String> jars) throws IOException {
        List<ClassNode> mixins = new ArrayList<>();
        Map<String, Integer> levels = new HashMap<>();
        int level = upstreams.size();

        if (module != null) {
            Map<String, ClassNode> classes = new TreeMap<>();
            Map<String, byte[]> bytes = new HashMap<>();
            if (Files.isDirectory(module.classes())) {
                try (Stream<Path> files = Files.walk(module.classes())) {
                    for (Path file : files.filter(f -> f.toString().endsWith(".class")).toList()) {
                        String fileName = file.getFileName().toString();
                        if (fileName.equals("module-info.class") || fileName.equals("package-info.class")) continue;

                        byte[] classBytes = Files.readAllBytes(file);
                        ClassNode node = readClass(classBytes);
                        classes.put(node.name, node);
                        bytes.put(node.name, classBytes);
                    }
                }
            }

            List<ClassNode> serverTypes = new ArrayList<>();
            Set<String> otherClasses = new TreeSet<>();
            for (ClassNode node : classes.values()) {
                boolean serverType = isServerType(node, classes);
                if (MixinApplier.isMixin(node)) {
                    if (serverType) throw new MixinException(node.name.replace('/', '.') + ": a mixin cannot be a @ServerType");
                    mixins.add(node);
                    levels.put(node.name, level);
                } else if (serverType) {
                    serverTypes.add(node);
                } else {
                    otherClasses.add(node.name);
                }
            }
            checkReferences(mixins, serverTypes, otherClasses);
            writeServerTypes(serverTypes, bytes, module.serverTypesJar(), MixinLoader.serverTypesIndex(module.index()));
        }
        List<String> ownMixins = mixins.stream().map(mixin -> mixin.name).sorted().toList();

        for (Upstream upstream : upstreams) {
            if (!Files.exists(upstream.index())) continue;
            Path levelFile = MixinLoader.levelIndex(upstream.index());
            int upstreamLevel = Files.exists(levelFile) ? MixinLoader.parseLevel(Files.readString(levelFile)) : 0;
            for (String name : Files.readAllLines(upstream.index())) {
                name = name.strip();
                if (name.isEmpty()) continue;
                Path classFile = upstream.classes().resolve(name + ".class");
                if (!Files.exists(classFile)) throw new MixinException(upstream.index() + " lists " + name + ", which is not in " + upstream.classes());
                mixins.add(readClass(Files.readAllBytes(classFile)));
                levels.put(name, upstreamLevel);
            }
        }

        MixinApplier applier = mixins.isEmpty() ? null : new MixinApplier(mixins, true, MixinApplier.Fingerprints.COLLECT, levels);
        Set<String> applied = new HashSet<>();
        for (int i = 0; i < jars.size(); i += 2) {
            Path input = Path.of(jars.get(i));
            Path output = Path.of(jars.get(i + 1));
            Files.deleteIfExists(output);
            // Without mixins the main code compiles against the library jars themselves
            if (applier == null) continue;

            Files.createDirectories(output.getParent());
            Files.copy(input, output);
            try (FileSystem fs = FileSystems.newFileSystem(output)) {
                for (String target : applier.targets()) {
                    Path classFile = fs.getPath(target + ".class");
                    if (!Files.exists(classFile)) continue;
                    Files.write(classFile, applier.apply(Files.readAllBytes(classFile)));
                    applied.add(target);
                    System.out.println("  Mixed: " + target);
                }
            }
        }

        if (module != null) {
            Files.deleteIfExists(module.index());
            Files.deleteIfExists(MixinLoader.levelIndex(module.index()));
        }
        if (applier == null) return;

        Set<String> missing = new TreeSet<>(applier.targets());
        missing.removeAll(applied);
        // Mixins with requirements may target classes that are not in the library jars
        missing.removeIf(target -> {
            List<ClassNode> targetMixins = mixins.stream().filter(mixin -> MixinApplier.targetsOf(mixin).contains(target)).toList();
            return !targetMixins.isEmpty() && targetMixins.stream().noneMatch(mixin -> MixinApplier.requiredClassesOf(mixin).isEmpty());
        });
        if (!missing.isEmpty()) {
            throw new MixinException("Mixin targets not found in the library jars: " + String.join(", ", missing));
        }
        if (!applier.fingerprintProblems().isEmpty()) {
            throw new MixinException("since fingerprints of " + applier.fingerprintProblems().size() + " mixin changes need an update:\n  " + String.join("\n  ", applier.fingerprintProblems()));
        }

        if (module != null && !ownMixins.isEmpty()) {
            Files.createDirectories(module.index().getParent());
            Files.write(module.index(), (String.join("\n", ownMixins) + "\n").getBytes(StandardCharsets.UTF_8));
            if (level > 0) Files.writeString(MixinLoader.levelIndex(module.index()), level + "\n");
        }
        System.out.println("Applied " + ownMixins.size() + " mixins and " + (applier.mixinNames().size() - ownMixins.size()) + " upstream mixins to " + applied.size() + " classes.");
    }

    private static ClassNode readClass(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, ClassReader.EXPAND_FRAMES);
        return node;
    }

    /** Annotated with {@link ServerType}, or nested in such a type (also anonymous and local classes) */
    static boolean isServerType(ClassNode node, Map<String, ClassNode> classes) {
        if (hasServerTypeAnnotation(node)) return true;
        ClassNode host = node.nestHostClass == null ? null : classes.get(node.nestHostClass);
        return host != null && hasServerTypeAnnotation(host);
    }

    private static boolean hasServerTypeAnnotation(ClassNode node) {
        String desc = Type.getDescriptor(ServerType.class);
        for (List<AnnotationNode> annotations : Arrays.asList(node.invisibleAnnotations, node.visibleAnnotations)) {
            if (annotations != null && annotations.stream().anyMatch(a -> a.desc.equals(desc))) return true;
        }
        return false;
    }

    /** The jar the main code compiles against, and the index the agent reads */
    private static void writeServerTypes(List<ClassNode> serverTypes, Map<String, byte[]> bytes, Path jar, Path index) throws IOException {
        Files.deleteIfExists(jar);
        Files.deleteIfExists(index);
        if (serverTypes.isEmpty()) return;

        Files.createDirectories(jar.getParent());
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
            for (ClassNode type : serverTypes) {
                zip.putNextEntry(new ZipEntry(type.name + ".class"));
                zip.write(bytes.get(type.name));
                zip.closeEntry();
            }
        }
        Files.createDirectories(index.getParent());
        try (OutputStream out = Files.newOutputStream(index)) {
            for (ClassNode type : serverTypes) out.write((type.name + "\n").getBytes(StandardCharsets.UTF_8));
        }
        System.out.println("Server types: " + serverTypes.size());
    }

    /**
     * Mixin code runs in the target's class loader, which cannot see plugin classes, only server types. Classes of the
     * main source set are not on the mixin classpath anyway, so only the classes of the mixin source set have to be
     * checked.
     */
    static void checkReferences(List<ClassNode> mixins, List<ClassNode> serverTypes, Set<String> otherClasses) {
        Set<String> mixinNames = new HashSet<>();
        for (ClassNode mixin : mixins) mixinNames.add(mixin.name);

        List<String> errors = new ArrayList<>();
        for (ClassNode mixin : mixins) {
            Set<String> referenced = references(mixin);
            referenced.retainAll(otherClasses);
            for (String name : referenced) {
                errors.add(mixin.name.replace('/', '.') + " uses " + name.replace('/', '.') + ", but only mixins and @ServerTypes of the mixin source set end up in the server class loader (no other inner, anonymous or helper classes)");
            }
        }
        for (ClassNode type : serverTypes) {
            for (String name : references(type)) {
                if (otherClasses.contains(name)) {
                    errors.add("@ServerType " + type.name.replace('/', '.') + " uses " + name.replace('/', '.') + ", which is not a @ServerType and not in the server class loader");
                } else if (mixinNames.contains(name)) {
                    errors.add("@ServerType " + type.name.replace('/', '.') + " uses the mixin " + name.replace('/', '.') + ", mixins only exist in their targets");
                }
            }
        }
        if (!errors.isEmpty()) throw new MixinException(String.join("\n", errors));
    }

    private static Set<String> references(ClassNode node) {
        Set<String> referenced = new TreeSet<>();
        node.accept(new ClassRemapper(new ClassNode(), new Remapper() {
            @Override
            public String map(String internalName) {
                referenced.add(internalName);
                return internalName;
            }
        }));
        return referenced;
    }
}
