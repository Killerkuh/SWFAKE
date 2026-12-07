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

package de.steamwar.bausystem.config;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import de.steamwar.sql.UserConfig;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.logging.Level;

/**
 * Loads, converts and saves a versioned config stored as JSON. Older versions
 * are converted with the registered {@link ConfigConverter}s, legacy formats
 * that are not JSON can be read with {@link #legacy(Predicate, Function)}.
 * <p>
 * A store can be bound to where the config is stored:
 * <ul>
 *     <li>{@link #userConfig(String)}: one config per player in the {@link UserConfig}, use {@link #get(Player)}</li>
 *     <li>{@link #file(File)}: one config in a file, use {@link #get()}</li>
 *     <li>unbound: use {@link #load(File)} and {@link #save(File, VersionedConfig)}</li>
 * </ul>
 *
 * @param <T> the current config version
 */
public class ConfigStore<T extends VersionedConfig> {

    private static final List<ConfigStore<?>> STORES = new ArrayList<>();

    private final Class<T> type;
    private final int version;
    private final Supplier<T> defaultConfig;

    private final Map<Integer, Class<? extends VersionedConfig>> jsonVersions = new HashMap<>();
    private final Map<Integer, ConfigConverter<?, ?>> converters = new HashMap<>();
    private final List<LegacyFormat> legacyFormats = new ArrayList<>();
    private Gson gson = new Gson();
    private Integer unversionedVersion = null;

    private String userConfigKey = null;
    private String legacyUserConfigKey = null;
    private Predicate<T> removeIf = config -> false;
    private final Map<UUID, T> playerConfigs = new ConcurrentHashMap<>();

    private File file = null;
    private File legacyFile = null;
    private Function<String, ? extends VersionedConfig> legacyFileReader = null;
    private T fileConfig = null;

    private record LegacyFormat(Predicate<String> matches, Function<String, ? extends VersionedConfig> reader) {
    }

    public ConfigStore(Class<T> type, int version, Supplier<T> defaultConfig) {
        this.type = type;
        this.version = version;
        this.defaultConfig = defaultConfig;
        jsonVersions.put(version, type);
        STORES.add(this);
    }

    public ConfigStore<T> gson(Gson gson) {
        this.gson = gson;
        return this;
    }

    /**
     * Registers an older config version that is stored as JSON.
     */
    public ConfigStore<T> jsonVersion(int version, Class<? extends VersionedConfig> type) {
        jsonVersions.put(version, type);
        return this;
    }

    public ConfigStore<T> converter(ConfigConverter<?, ?> converter) {
        if (converters.putIfAbsent(converter.version(), converter) != null) {
            throw new IllegalStateException("Duplicate converter for version " + converter.version() + " of " + type.getSimpleName());
        }
        return this;
    }

    /**
     * Registers a legacy format that is not JSON, stored strings matching the predicate are read by the reader.
     */
    public ConfigStore<T> legacy(Predicate<String> matches, Function<String, ? extends VersionedConfig> reader) {
        legacyFormats.add(new LegacyFormat(matches, reader));
        return this;
    }

    /**
     * The version of stored JSON without a version field.
     */
    public ConfigStore<T> unversioned(int version) {
        this.unversionedVersion = version;
        return this;
    }

    /**
     * Binds this store to the {@link UserConfig} with the given key, one config per player.
     */
    public ConfigStore<T> userConfig(String key) {
        this.userConfigKey = key;
        return this;
    }

    /**
     * Older {@link UserConfig} key to read, if the player has no config under the key of {@link #userConfig(String)} yet.
     * The config is always saved under the new key, the legacy key stays untouched.
     */
    public ConfigStore<T> legacyUserConfig(String key) {
        this.legacyUserConfigKey = key;
        return this;
    }

    /**
     * Removes the config from the {@link UserConfig} instead of saving it, if the predicate matches.
     */
    public ConfigStore<T> removeIf(Predicate<T> removeIf) {
        this.removeIf = removeIf;
        return this;
    }

    /**
     * Binds this store to a single file.
     */
    public ConfigStore<T> file(File file) {
        this.file = file;
        return this;
    }

    /**
     * Legacy file to read, if the file of this store does not exist yet.
     */
    public ConfigStore<T> legacyFile(File legacyFile, Function<String, ? extends VersionedConfig> reader) {
        this.legacyFile = legacyFile;
        this.legacyFileReader = reader;
        return this;
    }

    /**
     * Reads a stored config and converts it to the current version.
     *
     * @throws RuntimeException if the config could not be read or converted
     */
    public T read(String stored) {
        for (LegacyFormat legacyFormat : legacyFormats) {
            if (legacyFormat.matches().test(stored)) {
                return update(legacyFormat.reader().apply(stored));
            }
        }

        JsonObject json = JsonParser.parseString(stored).getAsJsonObject();
        int storedVersion;
        if (json.has("version")) {
            storedVersion = json.get("version").getAsInt();
        } else if (unversionedVersion != null) {
            storedVersion = unversionedVersion;
            json.addProperty("version", storedVersion);
        } else {
            throw new IllegalStateException("Missing version of " + type.getSimpleName());
        }
        Class<? extends VersionedConfig> storedType = jsonVersions.get(storedVersion);
        if (storedType == null) {
            throw new IllegalStateException("Unknown version " + storedVersion + " of " + type.getSimpleName());
        }
        return update(gson.fromJson(json, storedType));
    }

    public String write(T config) {
        return gson.toJson(config);
    }

    /**
     * Converts a config to the current version.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public T update(VersionedConfig config) {
        while (config.getVersion() < version) {
            ConfigConverter converter = converters.get(config.getVersion());
            if (converter == null) {
                throw new IllegalStateException("No converter found for version " + config.getVersion() + " of " + type.getSimpleName());
            }
            VersionedConfig converted = converter.convert(config);
            if (converted.getVersion() <= config.getVersion()) {
                throw new IllegalStateException("Version did not increase after conversion of version " + config.getVersion() + " of " + type.getSimpleName());
            }
            config = converted;
        }
        if (!type.isInstance(config)) {
            throw new IllegalStateException("Version " + config.getVersion() + " is not the current version of " + type.getSimpleName());
        }
        return type.cast(config);
    }

    /**
     * @return the config stored in the file, or the default config if the file is missing or empty
     * @throws RuntimeException if the config could not be read or converted
     */
    public T load(File file) throws IOException {
        if (file.length() == 0) {
            return defaultConfig.get();
        }
        return read(Files.readString(file.toPath(), StandardCharsets.UTF_8));
    }

    public void save(File file, T config) throws IOException {
        Files.writeString(file.toPath(), write(config), StandardCharsets.UTF_8);
    }

    /**
     * Get the config of a player, loads it from the {@link UserConfig} and converts it if necessary.
     */
    public T get(Player player) {
        requireUserConfig();
        return playerConfigs.computeIfAbsent(player.getUniqueId(), this::loadPlayer);
    }

    /**
     * Save the config of a player, this does not unload the config.
     */
    public void save(Player player) {
        requireUserConfig();
        T config = playerConfigs.get(player.getUniqueId());
        if (config != null) {
            savePlayer(player.getUniqueId(), config);
        }
    }

    /**
     * Save and unload the config of a player.
     */
    public void unload(Player player) {
        if (userConfigKey == null) return;
        T config = playerConfigs.remove(player.getUniqueId());
        if (config != null) {
            savePlayer(player.getUniqueId(), config);
        }
    }

    private T loadPlayer(UUID uuid) {
        String stored = UserConfig.getConfig(uuid, userConfigKey);
        if (stored == null && legacyUserConfigKey != null) {
            stored = UserConfig.getConfig(uuid, legacyUserConfigKey);
        }
        if (stored == null) {
            return defaultConfig.get();
        }
        try {
            return read(stored);
        } catch (Exception e) {
            Bukkit.getLogger().log(Level.SEVERE, "Could not load " + type.getSimpleName() + " of " + uuid, e);
            return defaultConfig.get();
        }
    }

    private void savePlayer(UUID uuid, T config) {
        if (removeIf.test(config)) {
            UserConfig.removePlayerConfig(uuid, userConfigKey);
        } else {
            UserConfig.updatePlayerConfig(uuid, userConfigKey, write(config));
        }
    }

    private void requireUserConfig() {
        if (userConfigKey == null) {
            throw new IllegalStateException(type.getSimpleName() + " is not stored in the UserConfig");
        }
    }

    /**
     * Get the config of the file of this store, loads it and converts it if necessary.
     */
    public T get() {
        requireFile();
        if (fileConfig == null) {
            fileConfig = loadFile();
            save();
        }
        return fileConfig;
    }

    /**
     * Save the config to the file of this store, if it was loaded.
     */
    public void save() {
        requireFile();
        if (fileConfig == null) return;
        try {
            save(file, fileConfig);
        } catch (IOException e) {
            Bukkit.getLogger().log(Level.SEVERE, "Could not write " + file, e);
        }
    }

    private T loadFile() {
        try {
            if (file.length() != 0) {
                return load(file);
            }
            if (legacyFile != null && legacyFile.length() != 0) {
                return update(legacyFileReader.apply(Files.readString(legacyFile.toPath(), StandardCharsets.UTF_8)));
            }
            return defaultConfig.get();
        } catch (Exception e) {
            Bukkit.getLogger().log(Level.SEVERE, "Could not load " + file + ", using default " + type.getSimpleName(), e);
            backupBrokenFile();
            return defaultConfig.get();
        }
    }

    private void backupBrokenFile() {
        if (file.length() == 0) return;
        try {
            Files.copy(file.toPath(), new File(file.getParentFile(), file.getName() + ".broken").toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            Bukkit.getLogger().log(Level.SEVERE, "Could not backup broken " + file, e);
        }
    }

    private void requireFile() {
        if (file == null) {
            throw new IllegalStateException(type.getSimpleName() + " is not bound to a file");
        }
    }

    static void unloadAll(Player player) {
        STORES.forEach(store -> store.unload(player));
    }

    /**
     * Saves every loaded config and unloads the configs of the players.
     */
    public static void saveAll() {
        for (ConfigStore<?> store : STORES) {
            if (store.userConfigKey != null) {
                store.playerConfigs.forEach((uuid, config) -> saveUnchecked(store, uuid, config));
                store.playerConfigs.clear();
            }
            if (store.file != null) {
                store.save();
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static <T extends VersionedConfig> void saveUnchecked(ConfigStore<T> store, UUID uuid, Object config) {
        store.savePlayer(uuid, (T) config);
    }
}
