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

package de.steamwar.sql;

import de.steamwar.result.Result;
import de.steamwar.sql.internal.SQLConfig;
import lombok.ToString;

import java.io.File;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@ToString
public final class GameModeConfig<M, W> {

    public static final Function<String, String> ToString = Function.identity();
    public static final Function<File, String> ToStaticWarGear = GameModeConfig::constWarGear;
    public static final Function<File, String> ToInternalName = GameModeConfig::internalName;
    public static final SimpleDateFormat DATE_FORMAT = new SimpleDateFormat("dd.MM.yyyy HH:mm");
    private static final Random random = new Random();

    private static String constWarGear(File f) {
        return "WarGear";
    }

    private static String internalName(File f) {
        return f != null ? f.getName().replace(".yml", "") : constWarGear(null);
    }

    private static final Map<String, GameModeConfig<?, String>> byFileName;
    private static final Map<String, GameModeConfig<?, String>> byGameName;
    private static final Map<SchematicType, GameModeConfig<?, String>> bySchematicType;

    public static <M> Collection<GameModeConfig<M, String>> getAll() {
        return (Collection) byFileName.values();
    }

    public static <M> GameModeConfig<M, String> getByFileName(File file) {
        return (GameModeConfig<M, String>) byFileName.get(file.getName());
    }

    public static <M> GameModeConfig<M, String> getByGameName(String gameName) {
        return (GameModeConfig<M, String>) byGameName.get(gameName);
    }

    public static <M> GameModeConfig<M, String> getBySchematicType(SchematicType schematicType) {
        return (GameModeConfig<M, String>) bySchematicType.get(schematicType);
    }

    private static final GameModeConfig<?, String> DEFAULTS;

    public static <M> GameModeConfig<M, String> getDefaults() {
        return (GameModeConfig<M, String>) DEFAULTS;
    }

    static {
        byFileName = new HashMap<>();
        byGameName = new HashMap<>();
        bySchematicType = new HashMap<>();
        DEFAULTS = SQLWrapper.impl.loadGameModeConfig(null);
        init();
    }

    public static void init() {
        byFileName.clear();
        byGameName.clear();
        bySchematicType.clear();

        File folder = SQLWrapper.impl.getSchemTypesFolder();
        if (!folder.exists()) return;
        if (!folder.isDirectory()) return;

        for (File file : Objects.requireNonNull(folder.listFiles())) {
            if (!file.getName().endsWith(".yml")) continue;
            if (file.getName().endsWith(".kits.yml")) continue;
            SQLWrapper.impl.loadGameModeConfig(file);
        }

        // Sub types can reference every schematic type, so they are resolved after all configs are loaded
        byFileName.values().forEach(gameModeConfig -> gameModeConfig.Schematic.resolveSubTypes());
    }

    public final boolean loaded;
    public final File configFile;

    /**
     * Bundle for server specific configuration values
     */
    public final ServerConfig Server;

    /**
     * Submission deadline for schematics in 'dd.MM.yyyy HH:mm' format
     *
     * @implSpec {@code null} by default
     */
    public final Date Deadline;

    /**
     * The questions that have to be answered to accept the schematic
     *
     * @implSpec Disables check schem type if missing
     */
    public final List<String> CheckQuestions;

    /**
     * The allowed checkers to check this schematic type denoted by a list of SteamwarUser ids.
     * The people need the {@link UserPerm#CHECK} to be able to check though.
     *
     * @implSpec {@code []} by default -> denoting every person with {@link UserPerm#CHECK} can check it
     */
    public final Set<Integer> Checkers;

    /**
     * Bundle for countdowns during the fight
     */
    public final TimesConfig Times;

    /**
     * Bundle for arena specific configurations. Primarily used by the FightSystem
     */
    public final ArenaConfig Arena;

    /**
     * Bundle for schematic configurations
     */
    public final SchematicConfig<M> Schematic;

    /**
     * The name of the game mode presented to the players
     *
     * @implSpec {@code YMLWrapper.getDefaultGameName()} by default
     */
    public final String GameName;

    /**
     * The months this game mode should be active and playable<br/>
     * The empty List means all of them
     *
     * @implNote 1 is January - 12 is December
     */
    public final List<Integer> ActiveMonths;

    /**
     * The prefix used for team chats
     *
     * @implSpec {@code +} by default
     */
    public final String TeamChatPrefix;

    /**
     * Bundle for configurations for the Blue team
     */
    public final BlueConfig Blue;

    /**
     * Bundle for configurations for the Red team
     */
    public final RedConfig Red;

    /**
     * The list of active win conditions
     */
    public final List<W> WinConditions;

    /**
     * Bundle for configurations used by the Winconditions in the FightSystem
     */
    public final WinConditionParamsConfig<M> WinConditionParams;

    /**
     * Bundle for Kit specific configurations
     */
    public final KitsConfig<M> Kits;

    /**
     * A list of integers containing the waiting time of this enter stage in the fight
     */
    public final List<Integer> EnterStages;

    /**
     * Bundle for Techhider configurations
     */
    public final TechhiderConfig<M> Techhider;

    public GameModeConfig(File file, Function<String, M> materialMapper, Function<String, W> winconditionMapper, Function<File, String> defaultGameName, boolean cacheInstance) {
        YMLWrapper<M, W> loader = new YMLWrapper<>(file, materialMapper, winconditionMapper);

        configFile = file;
        loaded = loader.canLoad();
        Server = new ServerConfig(loader.with("Server"));

        String deadlineString = loader.getString("Deadline", null);
        if (deadlineString != null) {
            this.Deadline = Result.catching(ParseException.class, () -> DATE_FORMAT.parse(deadlineString)).orElse(null);
        } else {
            Deadline = null;
        }

        CheckQuestions = loader.getStringList("CheckQuestions");
        Checkers = loader.getIntSet("Checkers");
        Times = new TimesConfig(loader.with("Times"));
        // Arena would be here to be in config order but needs Schematic.Size and EnterStages loaded afterwards
        Schematic = new SchematicConfig<>(loader.with("Schematic"), Server.loaded, !CheckQuestions.isEmpty(), Deadline);
        for (int i = 0; i < Schematic.Limited.size(); i++) {
            if (Schematic.Limited.get(i).Materials.isEmpty()) {
                SQLConfig.impl.getLogger().warning(file.getName() + ": Schematic.Limited[" + i + "] matches no blocks, check its 'Materials' entry");
            }
        }
        GameName = loader.getString("GameName", defaultGameName.apply(file));
        ActiveMonths = loader.getIntList("ActiveMonths");
        TeamChatPrefix = loader.getString("TeamChatPrefix", "+");
        Blue = new BlueConfig(loader.with("Blue"));
        Red = new RedConfig(loader.with("Red"));
        WinConditions = Collections.unmodifiableList(loader.getStringList("WinConditions").stream().map(loader.winconditionMapper).collect(Collectors.toList()));
        WinConditionParams = new WinConditionParamsConfig<>(loader.with("WinConditionParams"));
        Kits = new KitsConfig<>(loader.with("Kits"));
        EnterStages = loader.getIntList("EnterStages");
        Techhider = new TechhiderConfig<>(loader.with("Techhider"));

        Arena = new ArenaConfig(loader.with("Arena"), Schematic.Size, EnterStages);

        if (cacheInstance && file != null) {
            byFileName.put(configFile.getName(), (GameModeConfig) this);
            byGameName.put(GameName, (GameModeConfig) this);
            if (Schematic.Type != null) {
                bySchematicType.put(Schematic.Type, (GameModeConfig) this);
                if (Schematic.Type.checkType() != null) {
                    bySchematicType.put(Schematic.Type.checkType(), (GameModeConfig) this);
                }
            }
        }
    }

    @ToString
    public static final class ServerConfig {

        public final boolean loaded;

        /**
         * Base server folder
         */
        public final String Folder;

        /**
         * Server java archive
         */
        public final String ServerJar;

        /**
         * Available arenas
         */
        public final List<String> Maps;

        /**
         * Names to address the game mode in the chat interface
         */
        public final List<String> ChatNames;

        /**
         * If the Server is a Spigot server
         *
         * @implSpec {@code false} by default
         */
        public final boolean Spigot;

        /**
         * If the game mode should be marked as a historic game mode
         *
         * @implSpec {@code false} by default
         */
        public final boolean Historic;

        /**
         * If ranked matches should be available for the game mode
         *
         * @implSpec {@code false} by default
         */
        public final boolean Ranked;

        private ServerConfig(YMLWrapper loader) {
            loaded = loader.canLoad();
            Folder = loader.getString("Folder", null);
            ServerJar = loader.getString("ServerJar", null);
            Maps = loader.getStringList("Maps");
            ChatNames = loader.getStringList("ChatNames");
            Spigot = loader.getBoolean("Spigot", false);
            Historic = loader.getBoolean("Historic", false);
            Ranked = loader.getBoolean("Ranked", false);
        }
    }

    @ToString
    public static final class TimesConfig {
        public final boolean loaded;

        /**
         * Time in seconds the server stops after starting if nobody joins
         *
         * @implSpec {@code 300} by default
         */
        public final int NoPlayersOnlineDuration;

        /**
         * Time in seconds the team leaders have to choose their schematic
         *
         * @implSpec {@code 120} by default
         */
        public final int PreSchemPasteDuration;

        /**
         * Time in seconds for preparing
         *
         * @implSpec {@code 300} by default
         */
        public final int SetupDuration;

        /**
         * Time in seconds the final countdown is long
         *
         * @implSpec {@code 30} by default
         */
        public final int PreFightDuration;

        /**
         * Time in seconds to spectate the arena after the fight
         *
         * @implSpec {@code 30} by default
         */
        public final int SpectatorDuration;

        private TimesConfig(YMLWrapper loader) {
            loaded = loader.canLoad();
            NoPlayersOnlineDuration = loader.getInt("NoPlayersOnlineDuration", 300);
            PreSchemPasteDuration = loader.getInt("PreSchemPasteDuration", 120);
            SetupDuration = loader.getInt("SetupDuration", 300);
            PreFightDuration = loader.getInt("PreFightDuration", 30);
            SpectatorDuration = loader.getInt("SpectatorDuration", 60);
        }
    }

    @ToString
    public static final class ArenaConfig<M, W> {

        public final boolean loaded;

        /**
         * The amount of blocks the schematics should be pasted under the surface
         *
         * @implSpec {@code 0} by default
         */
        public final int WaterDepth;

        /**
         * If TNT should break blocks even underwater
         *
         * @implSpec {@code true} by default
         */
        public final boolean WaterDamage;

        /**
         * The outer border of the arena, measured in blocks around the schematic areas
         */
        public final Schem2BorderConfig Schem2Border;

        /**
         * The offset the teams spawn relative to the center of their area
         */
        public final SpawnOffsetConfig SpawnOffset;

        /**
         * The size of the team areas are expanded around the schematics
         *
         * @implSpec {@code 12} by default
         */
        public final int BorderFromSchematic;

        /**
         * If ground walkable, teams can walk below the lower arena border during setup
         *
         * @implSpec {@code true} by default
         */
        public final boolean GroundWalkable;

        /**
         * Disable snow and ice melting
         *
         * @implSpec {@code false} by default
         */
        public final boolean DisableSnowMelt;

        /**
         * Disable the forming of certain blocks
         *
         * @implSpec {@code empty} by default
         */
        public final Set<M> DisabledBlockForms;

        /**
         * Allow leaving the arena area as spectator
         *
         * @implSpec {@code false} by default
         */
        public final boolean Leaveable;

        /**
         * Allow missiles to fly to the enemy and not stop at the schem border.
         *
         * @implSpec {@code !EnterStages.isEmpty()} by default
         */
        public final boolean AllowMissiles;

        /**
         * Denotes that there is no floor for this GameMode
         *
         * @implSpec {@code false} by default
         */
        public final boolean NoFloor;

        /**
         * Allows Wind Charges to cross the Middle.
         *
         * @implSpec {@code false} by default
         */
        public final boolean WindchargesCanCrossMiddle;

        /**
         * Allows Wind Charge interaction with Blocks.
         *
         * @implSpec {@code true} by default
         */
        public final boolean WindchargesInteractWithBlocks;

        /**
         * Allows Wind Charge to destroy Water.
         *
         * @implSpec {@code false} by default
         */
        public final boolean WindchargesDestroyWater;

        /**
         * Allows Wind Charges to leave the Region.
         *
         * @implSpec {@code true} by default
         */
        public final boolean WindchargesCanLeaveRegion;

        /**
         * Limits the amount of Wind Charges in each extended region. -1 is no limit
         *
         * @implSpec {@code -1} by default
         */
        public final int WindchargeLimit;

        private ArenaConfig(YMLWrapper<M, W> loader, SchematicConfig.SizeConfig Size, List<Integer> EnterStages) {
            loaded = loader.canLoad();
            WaterDepth = loader.getInt("WaterDepth", 0);
            WaterDamage = loader.getBoolean("WaterDamage", true);
            Schem2Border = new Schem2BorderConfig(loader.with("Schem2Border"));
            SpawnOffset = new SpawnOffsetConfig(loader.with("SpawnOffset"), Size);
            BorderFromSchematic = loader.getInt("BorderFromSchematic", 21);
            GroundWalkable = loader.getBoolean("GroundWalkable", true);
            DisableSnowMelt = loader.getBoolean("DisableSnowMelt", false);
            Set<M> disabledBlockForms = new HashSet<>(loader.getMaterialList("DisabledBlockForms"));
            if (loader.getBoolean("DisableIceForm", false)) {
                disabledBlockForms.add(loader.materialMapper.apply("ICE"));
            }
            DisabledBlockForms = Collections.unmodifiableSet(disabledBlockForms);
            Leaveable = loader.getBoolean("Leaveable", false);
            AllowMissiles = loader.getBoolean("AllowMissiles", !EnterStages.isEmpty());
            NoFloor = loader.getBoolean("NoFloor", false);
            WindchargesCanCrossMiddle = loader.getBoolean("WindchargesCanCrossMiddle", false);
            WindchargesInteractWithBlocks = loader.getBoolean("WindchargesInteractWithBlocks", true);
            WindchargesDestroyWater = loader.getBoolean("WindchargesDestroyWater", false);
            WindchargesCanLeaveRegion = loader.getBoolean("WindchargesCanLeaveRegion", true);
            WindchargeLimit = loader.getInt("WindchargeLimit", -1);
        }

        @ToString
        public static final class Schem2BorderConfig {

            public final boolean loaded;

            /**
             * @implSpec {@code 24} by default
             */
            public final int x;

            /**
             * @implSpec {@code 24} by default
             */
            public final int z;

            private Schem2BorderConfig(YMLWrapper loader) {
                loaded = loader.canLoad();
                x = loader.getInt("x", 24);
                z = loader.getInt("z", 24);
            }
        }

        @ToString
        public static final class SpawnOffsetConfig {

            public final boolean loaded;

            /**
             * @implSpec {@code 0} by default
             */
            public final double x;

            /**
             * @implSpec {@code Schematic.Size.y} by default
             */
            public final double y;

            /**
             * @implSpec {@code 0} by default
             */
            public final double z;

            private SpawnOffsetConfig(YMLWrapper loader, SchematicConfig.SizeConfig Size) {
                loaded = loader.canLoad();
                x = loader.getDouble("x", 0);
                y = loader.getDouble("y", Size.y);
                z = loader.getDouble("z", 0);
            }
        }
    }

    @ToString
    public static final class SchematicConfig<M> {

        public final boolean loaded;

        /**
         * The size of the schematics
         */
        public final SizeConfig Size;

        /**
         * Used for GameModes with a technic area
         */
        public final InsetConfig Inset;

        /**
         * The schematic type that can be chosen in this arena
         *
         * @implSpec {@code Normal} by default
         */
        public final SchematicType Type;

        private final List<String> SubTypesStrings;

        /**
         * The schematic types that are also allowed to be chosen in this arena
         */
        public final List<SchematicType> SubTypes;
        private final List<SchematicType> subTypes = new ArrayList<>();

        /**
         * List of publics that should be used. Mainly useful for an Event Mode
         * where a subset of the regular publics should be used without duplicating
         * those in the Database.
         *
         * @implSpec {@code []} by default, thus the GameModes publics are used.
         */
        public final List<Integer> Publics;

        /**
         * Shortcut of the schematic type
         *
         * @implSpec {@code ""} by default
         */
        public final String Shortcut;

        /**
         * Spigot (1.8) material for GUIs
         *
         * @implSpec {@code STONE_BUTTON} by default
         */
        public final M Material;

        /**
         * Manual check of schematic necessary
         *
         * @implSpec {@code true} by default
         */
        public final boolean ManualCheck;

        /**
         * If the schematics should be rotated during pasting
         *
         * @implSpec {@code true} by default
         */
        public final boolean Rotate;

        /**
         * If the schematics should be pasted aligned to the borders instead of centered
         *
         * @implSpec {@code false} by default
         */
        public final boolean PasteAligned;

        /**
         * If only public schematics are allowed
         *
         * @implSpec {@code false} by default
         */
        public final boolean OnlyPublicSchematics;

        /**
         * If the public only force should be completely disabled
         *
         * @implSpec {@code false} by default
         */
        public final boolean IgnorePublicOnly;

        /**
         * Replacements that should be done during PRE_RUNNING with no block updates
         *
         * @implSpec {@code {}} by default
         */
        public final Map<M, M> ReplacementsWithoutBlockUpdates;

        /**
         * Replacements that should be done during PRE_RUNNING with block updates
         *
         * @implSpec {@code {}} by default
         */
        public final Map<M, M> ReplacementsWithBlockUpdates;

        /**
         * If the schematic perparation arena mode is time limited
         *
         * @implSpec {@code false} by default
         */
        public final boolean UnlimitedPrepare;

        /**
         * Maximal amount of blocks allowed in the schematic
         *
         * @implSpec {@code 0} by default
         */
        public final int MaxBlocks;

        /**
         * Maximal blast resistance for the blocks
         *
         * @implSpec {@code Double.MAX_VALUE} by default
         */
        public final double MaxBlastResistance;

        /**
         * Maximal blast resistance for the design blocks
         *
         * @implSpec {@link SchematicConfig#MaxBlastResistance} by default
         */
        public final double MaxDesignBlastResistance;

        /**
         * List of limited block materials<br/>
         * Every inventory block is counted towards exactly one rule: a filled block towards a rule whose
         * {@link BlockRule#Content} allows all of its items, an empty block towards a rule without
         * {@link BlockRule#Content}. Empty inventory blocks without such a rule are unlimited.
         *
         * @implSpec {@link SQLWrapper#getInventoryMaterials)} are all disallowed by default to have any content but are unlimited in number.
         * @implSpec Any Block that has more Blast Resistance than {@link #MaxBlastResistance} will be defaulted to 0.
         */
        public final List<BlockRule<M>> Limited;

        private SchematicConfig(YMLWrapper<M, ?> loader, boolean fightType, boolean checked, Date deadline) {
            loaded = loader.canLoad();
            Size = new SizeConfig(loader.with("Size"));
            Inset = new InsetConfig(loader.with("Inset"));
            SubTypesStrings = loader.getStringList("SubTypes");
            Publics = loader.getIntList("Publics");
            SubTypes = Collections.unmodifiableList(subTypes);
            Shortcut = loader.getString("Shortcut", "");
            Material = loader.getMaterial("Material", "STONE_BUTTON");
            ManualCheck = loader.getBoolean("ManualCheck", true);
            Type = loaded ? createType(loader, Shortcut, ManualCheck, fightType, checked, deadline) : null;
            Rotate = loader.getBoolean("Rotate", true);
            PasteAligned = loader.getBoolean("PasteAligned", false);
            OnlyPublicSchematics = loader.getBoolean("OnlyPublicSchematics", false);
            IgnorePublicOnly = loader.getBoolean("IgnorePublicOnly", false);
            UnlimitedPrepare = loader.getBoolean("UnlimitedPrepare", false);
            MaxBlocks = loader.getInt("MaxBlocks", 0);
            MaxBlastResistance = loader.getDouble("MaxBlastResistance", Double.MAX_VALUE);
            MaxDesignBlastResistance = loader.getDouble("MaxDesignBlastResistance", MaxBlastResistance);

            List<BlockRule<M>> limited = new ArrayList<>();
            Set<M> blocks = new HashSet<>();
            for (YMLWrapper<M, ?> limitedLoader : loader.withAsList("Limited")) {
                BlockRule<M> blockRule = new BlockRule<>(limitedLoader);
                blocks.addAll(blockRule.Materials);
                limited.add(blockRule);
            }
            for (M material : (List<M>) SQLWrapper.impl.getMaterialWithGreaterBlastResistance(MaxBlastResistance)) {
                if (material == null || !blocks.add(material)) continue;
                limited.add(new BlockRule<>(material, 0));
            }
            for (M material : (Set<M>) SQLWrapper.impl.getInventoryMaterials()) {
                if (material == null || !blocks.add(material)) continue;
                limited.add(new BlockRule<>(material, Integer.MAX_VALUE));
            }
            this.Limited = Collections.unmodifiableList(limited);

            this.ReplacementsWithoutBlockUpdates = loader.getMap("ReplacementsWithoutBlockUpdates", loader.materialMapper, loader.materialMapper);
            this.ReplacementsWithBlockUpdates = loader.getMap("ReplacementsWithBlockUpdates", loader.materialMapper, loader.materialMapper);
        }

        private static SchematicType createType(YMLWrapper<?, ?> loader, String shortcut, boolean manualCheck, boolean fightType, boolean checked, Date deadline) {
            String name = loader.getString("Type", "Normal");
            if (name.equals("Normal")) return null;

            String material = loader.getString("Material", "STONE_BUTTON");
            SchematicType checkType = checked ? new SchematicType("C" + name, "C" + shortcut, SchematicType.Type.CHECK_TYPE, null, material, true) : null;
            return new SchematicType(name, shortcut, fightType ? SchematicType.Type.FIGHT_TYPE : SchematicType.Type.NORMAL, checkType, material, deadline, manualCheck);
        }

        private void resolveSubTypes() {
            subTypes.clear();
            SubTypesStrings.stream()
                    .map(SchematicType::fromDB)
                    .filter(Objects::nonNull)
                    .forEach(subTypes::add);
        }

        public int getMaxCount(M material) {
            return Limited.stream()
                    .filter(rule -> rule.Materials.contains(material))
                    .mapToInt(rule -> rule.Amount)
                    .max()
                    .orElse(Integer.MAX_VALUE);
        }

        public boolean isInventory(M material) {
            return SQLWrapper.impl.getInventoryMaterials().contains(material) || Limited.stream().anyMatch(rule -> rule.Content.loaded && rule.Materials.contains(material));
        }

        public List<BlockRule<M>> getRules(M material) {
            return Limited.stream()
                    .filter(rule -> rule.Materials.contains(material))
                    .collect(Collectors.toList());
        }

        @ToString
        public static final class BlockRule<M> {

            /**
             * The block materials this rule applies to
             */
            public final Set<M> Materials;

            /**
             * Maximal amount of Blocks allowed in the schematic
             *
             * @implSpec {@code 0} by default
             */
            public final int Amount;

            /**
             * The item content filter for Blocks
             *
             * @implSpec no Items with {@code Amount 0} (denies any item) by default
             */
            public final Content<M> Content;

            /**
             * Resolves one {@code Materials} entry to the concrete materials it denotes: {@code storage}
             * for {@link SQLWrapper#getStorageMaterials()}, {@code inventory} for
             * {@link SQLWrapper#getInventoryMaterials()}, or the material itself otherwise.
             */
            private Set<M> expandInventoryGroup(YMLWrapper<M, ?> loader, String name) {
                switch (name.toUpperCase()) {
                    case "STORAGE":
                        return (Set<M>) SQLWrapper.impl.getStorageMaterials();
                    case "INVENTORY":
                        return (Set<M>) SQLWrapper.impl.getInventoryMaterials();
                    default:
                        M material = loader.materialMapper.apply(name.toUpperCase());
                        return material != null ? Collections.singleton(material) : Collections.emptySet();
                }
            }

            private BlockRule(YMLWrapper<M, ?> loader) {
                Set<M> blocks = loader.getStringList("Materials")
                        .stream()
                        .flatMap(value -> expandInventoryGroup(loader, value).stream())
                        .collect(Collectors.toSet());
                Materials = Collections.unmodifiableSet(blocks);
                Amount = loader.getInt("Amount", 0);
                Content = new Content<>(loader.with("Content"));
            }

            private BlockRule(M block, int amount) {
                Materials = Collections.singleton(block);
                Amount = amount;
                Content = new Content<>();
            }

            @ToString
            public static final class Content<M> {

                public final boolean loaded;

                /**
                 * Items allowed by this rule
                 */
                public final Set<M> Items;

                /**
                 * Maximal amount of an allowed item per single block instance
                 *
                 * @implSpec {@code 0} by default
                 */
                public final int Amount;

                private Content(YMLWrapper<M, ?> loader) {
                    loaded = loader.canLoad();
                    List<M> items = loader.getMaterialList("Items");
                    Items = Collections.unmodifiableSet(new HashSet<>(items));
                    Amount = loader.getInt("Amount", 0);
                }

                private Content() {
                    loaded = false;
                    Items = new HashSet<>();
                    Amount = 0;
                }
            }
        }

        @ToString
        public static final class SizeConfig {

            public final boolean loaded;

            /**
             * @implSpec {@code 0} by default
             */
            public final int x;

            /**
             * @implSpec {@code 0} by default
             */
            public final int y;

            /**
             * @implSpec {@code 0} by default
             */
            public final int z;

            private SizeConfig(YMLWrapper loader) {
                loaded = loader.canLoad();
                x = loader.getInt("x", 0);
                y = loader.getInt("y", 0);
                z = loader.getInt("z", 0);
            }
        }

        @ToString
        public static final class InsetConfig {

            public final boolean loaded;

            /**
             * @implSpec {@code 0} by default
             */
            public final int x;

            /**
             * @implSpec {@code 0} by default
             */
            public final int z;

            /**
             * @implSpec {@code 0} by default
             */
            public final int top;

            /**
             * @implSpec {@code 0} by default
             */
            public final int bottom;

            private InsetConfig(YMLWrapper loader) {
                loaded = loader.canLoad();
                x = loader.getInt("x", 0);
                z = loader.getInt("z", 0);
                top = loader.getInt("top", 0);
                bottom = loader.getInt("bottom", 0);
            }
        }
    }

    @ToString
    public static final class BlueConfig {

        public final boolean loaded;

        /**
         * @implSpec {@code Blau} by default
         */
        public final String Name;

        /**
         * @implSpec {@code §9} by default
         */
        public final String Prefix;

        private BlueConfig(YMLWrapper loader) {
            loaded = loader.canLoad();
            Name = loader.getString("Name", "Blau");
            Prefix = loader.getString("Prefix", "§9");
        }
    }

    @ToString
    public static final class RedConfig {

        public final boolean loaded;

        /**
         * @implSpec {@code Rot} by default
         */
        public final String Name;

        /**
         * @implSpec {@code §c} by default
         */
        public final String Prefix;

        private RedConfig(YMLWrapper loader) {
            loaded = loader.canLoad();
            Name = loader.getString("Name", "Rot");
            Prefix = loader.getString("Prefix", "§c");
        }
    }

    @ToString
    public static final class WinConditionParamsConfig<M> {

        public final boolean loaded;

        /**
         * The time of any of the timeout win conditions in seconds
         *
         * @implSpec {@code 1200} by default
         */
        public final int TimeoutTime;

        /**
         * The percentage when any of the percent win conditions limits or triggers a win
         *
         * @implSpec {@code 7.0} by default
         */
        public final double PercentWin;

        /**
         * Does the percentage still change after the start of the enter phase
         *
         * @implSpec {@code true} by default
         */
        public final boolean PercentEntern;

        /**
         * Is Blocks a whitelist (true) or blacklist (false)
         *
         * @implSpec {@code false} by default
         */
        public final boolean BlocksWhitelist;

        /**
         * Special Blocks (Valid spigot material values) used by the percent win conditions
         */
        public final List<M> Blocks;

        /**
         * Time for being declared TechKo without a shot given.
         *
         * @implSpec {@code 90} by default
         */
        public final int TechKoTime;

        private WinConditionParamsConfig(YMLWrapper<M, ?> loader) {
            loaded = loader.canLoad();
            TimeoutTime = loader.getInt("TimeoutTime", 1200);
            PercentWin = loader.getDouble("PercentWin", 7.0);
            PercentEntern = loader.getBoolean("PercentEntern", true);
            BlocksWhitelist = loader.getBoolean("BlocksWhitelist", false);
            Blocks = loader.getMaterialList("Blocks");
            TechKoTime = loader.getInt("TechKoTime", 90);
        }
    }

    @ToString
    public static final class KitsConfig<M> {

        public final boolean loaded;

        /**
         * The kit file for this configuration
         *
         * @implSpec {@code kits.yml} by default
         */
        public final String File;

        /**
         * The default kit for team members
         *
         * @implSpec {@code default} by default
         */
        public final String MemberDefault;

        /**
         * The default kit for team leaders
         *
         * @implSpec {@code default} by default
         */
        public final String LeaderDefault;

        /**
         * If the personal kit system is active
         *
         * @implSpec {@code false} by default
         */
        public final boolean PersonalKits;

        /**
         * Maximal blast resistance for the blocks in the kit
         *
         * @implSpec {@code 9.0} by default
         */
        public final double MaxBlastResistance;

        /**
         * Items (Valid spigot material values) that are not allowed in the personal kit
         */
        public final List<M> ForbiddenItems;

        private KitsConfig(YMLWrapper<M, ?> loader) {
            loaded = loader.canLoad();
            File = loader.getString("File", "kits.yml");
            MemberDefault = loader.getString("MemberDefault", "default");
            LeaderDefault = loader.getString("LeaderDefault", "default");
            PersonalKits = loader.getBoolean("PersonalKits", false);
            MaxBlastResistance = loader.getDouble("MaxBlastResistance", 9.0);
            List forbiddenItems = new ArrayList<>(loader.getMaterialList("ForbiddenItems"));
            forbiddenItems.addAll(SQLWrapper.impl.getMaterialWithGreaterBlastResistance(MaxBlastResistance));
            ForbiddenItems = Collections.unmodifiableList(forbiddenItems);
        }
    }

    @ToString
    public static final class TechhiderConfig<M> {

        public final boolean loaded;

        /**
         * Activates the tech hider
         *
         * @implSpec {@code false} by default
         */
        public final boolean Active;

        /**
         * Which block the tech hider replaces to.
         *
         * @implSpec {@code end_stone} by default
         */
        public final M ObfuscateWith;

        /**
         * A list of all hidden blocks. "water" results in the hiding of all waterlogged blocks as well.
         */
        public final Set<M> HiddenBlocks;

        /**
         * The block entity contents that are hidden (here with minecraft:nametag)
         */
        public final Set<String> HiddenBlockEntities;

        private TechhiderConfig(YMLWrapper<M, ?> loader) {
            loaded = loader.canLoad();
            Active = loader.getBoolean("Active", false);
            ObfuscateWith = loader.getMaterial("ObfuscateWith", "end_stone");
            HiddenBlocks = Collections.unmodifiableSet(new HashSet<>(loader.getMaterialList("HiddenBlocks")));
            HiddenBlockEntities = Collections.unmodifiableSet(new HashSet<>(loader.getStringList("HiddenBlockEntities")));
        }
    }

    public boolean isAfterDeadline() {
        return Deadline != null && Deadline.before(Date.from(Instant.now()));
    }

    public String hasMap(String map) {
        for (String m : Server.Maps) {
            if (m.equalsIgnoreCase(map)) return m;
        }
        return null;
    }

    public String getRandomMap() {
        return Server.Maps.get(random.nextInt(Server.Maps.size()));
    }

    public String convertToRealMapName(String map) {
        for (String m : Server.Maps) {
            if (m.equalsIgnoreCase(map)) return m;
        }
        return null;
    }

    public String getChatName() {
        return Server.ChatNames.get(0);
    }

    public boolean isActive() {
        if (Server.ChatNames.isEmpty()) return false;
        if (ActiveMonths.isEmpty()) return true;
        return ActiveMonths.contains(LocalDateTime.now().getMonth().getValue());
    }

    public String getSchemTypeOrInternalName() {
        if (Schematic.loaded) {
            return Schematic.Type.toDB();
        }
        return configFile.getName().replace(".yml", "");
    }
}
