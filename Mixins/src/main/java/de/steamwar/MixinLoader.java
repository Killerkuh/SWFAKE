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
     * @return the applier for all mixins, or null if there are none
     */
    public static MixinApplier load(List<Path> jars) {
        Map<String, Integer> levels = new HashMap<>();
        Map<String, byte[]> mixins = read(jars, MIXIN_INDEX, "mixin", levels);
        if (mixins.isEmpty()) return null;

        List<ClassNode> nodes = new ArrayList<>();
        for (byte[] bytes : mixins.values()) {
            ClassNode node = new ClassNode();
            new ClassReader(bytes).accept(node, ClassReader.EXPAND_FRAMES);
            nodes.add(node);
        }
        return new MixinApplier(nodes, false, MixinApplier.Fingerprints.ENFORCE, levels);
    }

    /**
     * @return internal name -> class file of all server types
     */
    public static Map<String, byte[]> loadServerTypes(List<Path> jars) {
        return read(jars, SERVER_TYPE_INDEX, "server type", new HashMap<>());
    }

    /**
     * @param names internal class names
     * @return the names that are in one of the jars
     */
    public static Set<String> classesIn(List<Path> jars, Collection<String> names) {
        Set<String> found = new HashSet<>();
        if (names.isEmpty()) return found;
        for (Path jar : jars) {
            try (ZipFile zip = new ZipFile(jar.toFile())) {
                for (String name : names) {
                    if (zip.getEntry(name + ".class") != null) found.add(name);
                }
            } catch (IOException e) {
                LOG.warning("[Mixin] Failed to read " + jar.toAbsolutePath() + ": " + e.getMessage());
            }
        }
        return found;
    }

    /** @param levels filled with class -> level of its module */
    private static Map<String, byte[]> read(List<Path> jars, String indexSuffix, String kind, Map<String, Integer> levels) {
        Map<String, byte[]> classes = new TreeMap<>();
        Map<String, Path> origins = new HashMap<>();

        for (Path jar : jars) {
            try (ZipFile zip = new ZipFile(jar.toFile())) {
                Enumeration<? extends ZipEntry> entries = zip.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    if (entry.isDirectory() || !entry.getName().startsWith(INDEX_DIRECTORY) || !entry.getName().endsWith(indexSuffix)) continue;

                    String levelEntryName = entry.getName().substring(0, entry.getName().length() - indexSuffix.length()) + LEVEL_INDEX;
                    ZipEntry levelEntry = zip.getEntry(levelEntryName);
                    int level = levelEntry == null ? 0 : parseLevel(String.join("\n", readLines(zip, levelEntry)));

                    for (String name : readLines(zip, entry)) {
                        levels.put(name, level);
                        ZipEntry classEntry = zip.getEntry(name + ".class");
                        if (classEntry == null) {
                            throw new MixinException(jar.getFileName() + ": " + entry.getName() + " lists " + name + ", which is not in the jar");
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
            } catch (IOException e) {
                LOG.warning("[Mixin] Failed to read " + kind + "s from " + jar.toAbsolutePath() + ": " + e.getMessage());
            }
        }
        return classes;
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
