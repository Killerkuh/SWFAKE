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
import de.steamwar.mixin.applier.MixinException;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Consumer;
import java.util.logging.Logger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Reads the mixins and server types of the plugin jars. The build (MixinTool) writes indexes per module to
 * {@code steamwar-mixins/<module>.list} (mixins) and {@code steamwar-mixins/<module>.types}
 * ({@link de.steamwar.mixin.ServerType}s), one class per line, so the agent does not have to scan every class.
 * {@code steamwar-mixins/<module>.level} holds the number of modules with mixins the module builds on, its mixins are
 * applied after theirs (see {@link de.steamwar.mixin.Priority}).
 */
public final class MixinLoader {
    private MixinLoader() {
        throw new IllegalStateException("Utility class");
    }

    public static final String INDEX_DIRECTORY = "steamwar-mixins/";
    public static final String MIXIN_INDEX = ".list";
    public static final String SERVER_TYPE_INDEX = ".types";
    public static final String LEVEL_INDEX = ".level";

    private static final Logger LOG = Logger.getLogger("MixinAgent");

    /** The server type index next to a mixin index */
    public static Path serverTypesIndex(Path mixinIndex) {
        return sibling(mixinIndex, SERVER_TYPE_INDEX);
    }

    /** The level file next to a mixin index */
    public static Path levelIndex(Path mixinIndex) {
        return sibling(mixinIndex, LEVEL_INDEX);
    }

    private static Path sibling(Path mixinIndex, String suffix) {
        String name = mixinIndex.getFileName().toString();
        return mixinIndex.resolveSibling(name.substring(0, name.length() - MIXIN_INDEX.length()) + suffix);
    }

    /** The level in a level file, 0 for modules without one */
    public static int parseLevel(String content) {
        String level = content.strip();
        if (level.isEmpty()) return 0;
        try {
            return Integer.parseInt(level);
        } catch (NumberFormatException e) {
            throw new MixinException("Invalid mixin level \"" + level + "\"");
        }
    }

    /**
     * What the agent needs from the plugin jars
     *
     * @param mixins        the applier for all mixins, or null if there are none
     * @param serverTypes   internal name -> class file of all server types
     * @param pluginClasses classes required by mixins (see {@link de.steamwar.mixin.Mixin#requires()}) that are in a
     *                      plugin jar
     */
    public record Contents(MixinApplier mixins, Map<String, byte[]> serverTypes, Set<String> pluginClasses) {
    }

    /** Mixins, server types and required plugin classes, opening and scanning each jar only once */
    public static Contents loadAll(List<Path> jars) {
        List<ZipFile> zips = open(jars);
        try {
            Indexed indexed = read(jars, zips);
            MixinApplier mixins = parse(indexed);
            Set<String> pluginClasses = new HashSet<>();
            if (mixins != null) {
                for (List<String> required : mixins.requirements().values()) {
                    for (String name : required) {
                        if (zips.stream().anyMatch(zip -> zip != null && zip.getEntry(name + ".class") != null)) pluginClasses.add(name);
                    }
                }
            }
            return new Contents(mixins, indexed.serverTypes, pluginClasses);
        } finally {
            close(zips);
        }
    }

    /**
     * @return the applier for all mixins, or null if there are none
     */
    public static MixinApplier load(List<Path> jars) {
        List<ZipFile> zips = open(jars);
        try {
            return parse(read(jars, zips));
        } finally {
            close(zips);
        }
    }

    /**
     * @return internal name -> class file of all server types
     */
    public static Map<String, byte[]> loadServerTypes(List<Path> jars) {
        List<ZipFile> zips = open(jars);
        try {
            return read(jars, zips).serverTypes;
        } finally {
            close(zips);
        }
    }

    private static MixinApplier parse(Indexed indexed) {
        if (indexed.mixins.isEmpty()) return null;
        List<ClassNode> nodes = new ArrayList<>();
        for (byte[] bytes : indexed.mixins.values()) {
            ClassNode node = new ClassNode();
            new ClassReader(bytes).accept(node, ClassReader.EXPAND_FRAMES);
            nodes.add(node);
        }
        return new MixinApplier(nodes, false, MixinApplier.Fingerprints.ENFORCE, indexed.levels);
    }

    /** Same order as the jars, null for jars that cannot be opened */
    private static List<ZipFile> open(List<Path> jars) {
        List<ZipFile> zips = new ArrayList<>();
        for (Path jar : jars) {
            try {
                zips.add(new ZipFile(jar.toFile()));
            } catch (IOException e) {
                LOG.warning("[Mixin] Failed to read " + jar.toAbsolutePath() + ": " + e.getMessage());
                zips.add(null);
            }
        }
        return zips;
    }

    private static void close(List<ZipFile> zips) {
        for (ZipFile zip : zips) {
            if (zip == null) continue;
            try {
                zip.close();
            } catch (IOException e) {
                LOG.warning("[Mixin] Failed to close " + zip.getName() + ": " + e.getMessage());
            }
        }
    }

    /** The indexed classes of all jars, mixins with the level of their module */
    private record Indexed(Map<String, byte[]> mixins, Map<String, Integer> levels, Map<String, byte[]> serverTypes) {
    }

    /** Reads the mixin and server type indexes in one scan over the entries of each jar */
    private static Indexed read(List<Path> jars, List<ZipFile> zips) {
        Indexed indexed = new Indexed(new TreeMap<>(), new HashMap<>(), new TreeMap<>());
        Map<String, Path> mixinOrigins = new HashMap<>();
        Map<String, Path> typeOrigins = new HashMap<>();

        for (int i = 0; i < jars.size(); i++) {
            Path jar = jars.get(i);
            ZipFile zip = zips.get(i);
            if (zip == null) continue;
            try {
                Enumeration<? extends ZipEntry> entries = zip.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    String name = entry.getName();
                    if (entry.isDirectory() || !name.startsWith(INDEX_DIRECTORY)) continue;

                    if (name.endsWith(MIXIN_INDEX)) {
                        ZipEntry levelEntry = zip.getEntry(name.substring(0, name.length() - MIXIN_INDEX.length()) + LEVEL_INDEX);
                        int level = levelEntry == null ? 0 : parseLevel(String.join("\n", readLines(zip, levelEntry)));
                        readIndex(jar, zip, entry, "mixin", indexed.mixins, mixinOrigins, mixin -> indexed.levels.put(mixin, level));
                    } else if (name.endsWith(SERVER_TYPE_INDEX)) {
                        readIndex(jar, zip, entry, "server type", indexed.serverTypes, typeOrigins, type -> {
                        });
                    }
                }
            } catch (IOException e) {
                LOG.warning("[Mixin] Failed to read mixins or server types from " + jar.toAbsolutePath() + ": " + e.getMessage());
            }
        }
        return indexed;
    }

    /** Reads the classes listed in the index into classes, failing on different versions of the same class */
    private static void readIndex(Path jar, ZipFile zip, ZipEntry index, String kind, Map<String, byte[]> classes, Map<String, Path> origins, Consumer<String> listed) throws IOException {
        for (String name : readLines(zip, index)) {
            listed.accept(name);
            ZipEntry classEntry = zip.getEntry(name + ".class");
            if (classEntry == null) {
                throw new MixinException(jar.getFileName() + ": " + index.getName() + " lists " + name + ", which is not in the jar");
            }
            byte[] bytes;
            try (InputStream in = zip.getInputStream(classEntry)) {
                bytes = in.readAllBytes();
            }

            // A module shaded into several plugins brings the same classes several times
            byte[] existing = classes.putIfAbsent(name, bytes);
            if (existing != null && !Arrays.equals(existing, bytes)) {
                throw new MixinException("Different versions of " + kind + " " + name.replace('/', '.') + " in " + origins.get(name).getFileName() + " and " + jar.getFileName());
            }
            origins.putIfAbsent(name, jar);
        }
    }

    private static List<String> readLines(ZipFile zip, ZipEntry entry) throws IOException {
        List<String> lines = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(zip.getInputStream(entry), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.strip();
                if (!line.isEmpty()) lines.add(line);
            }
        }
        return lines;
    }
}
