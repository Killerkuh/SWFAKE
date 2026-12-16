/*
 *   This file is a part of the SteamWar software.
 *
 *   Copyright (C) 2025 SteamWar.de-Serverteam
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

package de.steamwar.fightsystem.fight;

import com.sk89q.worldedit.WorldEditException;
import com.sk89q.worldedit.extent.clipboard.Clipboard;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.math.Vector3;
import com.sk89q.worldedit.math.transform.AffineTransform;
import de.steamwar.fightsystem.ArenaMode;
import de.steamwar.fightsystem.Config;
import de.steamwar.fightsystem.FightSystem;
import de.steamwar.fightsystem.record.GlobalRecorder;
import de.steamwar.fightsystem.states.FightState;
import de.steamwar.fightsystem.states.StateDependent;
import de.steamwar.fightsystem.utils.ColorConverter;
import de.steamwar.fightsystem.utils.Region;
import de.steamwar.fightsystem.utils.WorldeditWrapper;
import de.steamwar.fightsystem.winconditions.Winconditions;
import de.steamwar.sql.SchematicData;
import de.steamwar.sql.SchematicNode;
import de.steamwar.sql.SchematicType;
import lombok.Getter;
import org.bukkit.Bukkit;
import org.bukkit.DyeColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.util.Vector;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.logging.Level;

public class FightSchematic extends StateDependent {

    private final FightTeam team;
    private final Region region;

    private final boolean rotate;
    @Getter
    private boolean usedRotate;

    @Getter
    private Clipboard clipboard = null;
    private int schematic = 0;

    public FightSchematic(FightTeam team, boolean usedRotate) {
        super(!Config.adminReplay(), FightState.PostSchemSetup);
        this.team = team;
        this.region = team.getSchemRegion();
        this.rotate = usedRotate;
        this.usedRotate = usedRotate;
        register();
    }

    public void setChangeRotate(boolean rotate) {
        this.usedRotate = this.rotate ^ rotate;
    }

    public boolean hasSchematic() {
        return clipboard != null;
    }

    public int getId() {
        return schematic;
    }

    public void setSchematic(SchematicNode schem) {
        setSchematic(schem, -1);
    }

    public void setSchematic(SchematicNode schem, int revision) {
        schematic = schem.getId();
        try {
            clipboard = new SchematicData(schem, revision).load();

            if (schem.replaceColor()) replaceTeamColor(clipboard);
        } catch (IOException e) {
            team.broadcastSystem("SCHEMATIC_UNLOADABLE");
            Bukkit.getLogger().log(Level.SEVERE, e, () -> "Couldn't load Schematic " + schem.getName());
        }
    }

    public void setSchematic(int schemId, Clipboard clipboard) {
        this.schematic = schemId;
        this.clipboard = clipboard;
    }

    public void reset() {
        schematic = 0;
        clipboard = null;
    }

    private static final Random random = new Random();

    public static Optional<SchematicNode> getPublicSchematic() {
        List<Integer> publicsOverridden = Config.GameModeConfig.Schematic.Publics;
        if (!publicsOverridden.isEmpty()) {
            int publicId = publicsOverridden.get(random.nextInt(publicsOverridden.size()));
            SchematicNode schematicNode = SchematicNode.getSchematicNode(publicId);
            if (schematicNode != null) {
                return Optional.of(schematicNode);
            }
        }

        List<SchematicNode> publics = SchematicNode.getAllSchematicsOfType(0, Config.GameModeConfig.Schematic.Type.toDB());
        if (publics.isEmpty()) {
            for (SchematicType type : Config.GameModeConfig.Schematic.SubTypes) {
                publics = SchematicNode.getAllSchematicsOfType(0, type.toDB());
                if (!publics.isEmpty()) {
                    break;
                }
            }
            if (publics.isEmpty()) {
                return Optional.empty();
            }
        }
        return Optional.of(publics.get(random.nextInt(publics.size())));
    }

    @Override
    public void enable() {
        if (FightState.getFightState() == FightState.SPECTATE) return;

        if (clipboard == null) {
            Optional<SchematicNode> schematicNode = getPublicSchematic();
            if (schematicNode.isEmpty()) return;
            setSchematic(schematicNode.get());
        }

        if (ArenaMode.AntiReplay.contains(Config.mode)) {
            boolean changeRotation = false;
            if (Config.GameModeConfig.WinConditions.contains(Winconditions.RANDOM_ROTATE)) {
                changeRotation = random.nextBoolean();
                usedRotate = rotate ^ changeRotation;
            }
            if (team.isBlue()) {
                GlobalRecorder.getInstance().blueSchem(schematic, changeRotation);
            } else {
                GlobalRecorder.getInstance().redSchem(schematic, changeRotation);
            }
        }

        Bukkit.getScheduler().runTask(FightSystem.getPlugin(), this::paste);
    }

    private void replaceTeamColor(Clipboard clipboard) {
        try {
            WorldeditWrapper.impl.replaceTeamColor(clipboard, ArenaMode.AntiPrepare.contains(Config.mode) ? ColorConverter.chat2dyeColor(team.getColor()) : DyeColor.PINK);
        } catch (WorldEditException e) {
            Bukkit.getLogger().log(Level.SEVERE, "Could not recolor schematic", e);
        }
    }

    private void paste() {
        FreezeWorld freezer = new FreezeWorld();

        team.teleportToSpawn();
        if (Config.test()) {
            FightWorld.resetRegion(team.getExtendRegion());
        }
        // TODO: Implement hull generation based on clipboard content!
        FightSystem.getHullHider().fill(team, false);
        pasteClipboardSync();
        FightSystem.getHullHider().initialize(team);
        team.getPlayers().forEach(fightPlayer -> fightPlayer.ifAI(ai -> ai.schematic(clipboard)));
        if (ArenaMode.Check.contains(Config.mode) && !team.isBlue()) {
            replaceSync(Material.TNT, Material.RED_WOOL);
        }

        Bukkit.getScheduler().runTaskLater(FightSystem.getPlugin(), freezer::disable, 3);
    }

    public void pasteClipboardSync() {
        if (clipboard == null) return;

        WorldeditWrapper.impl.pasteClipboard(
                clipboard,
                pasteLocation(),
                pasteOffset(),
                pasteTransform()
        );
    }

    public Region getPasteBounds() {
        if (clipboard == null) return Region.EMPTY;

        Location position = pasteLocation();
        Vector offset = pasteOffset();
        AffineTransform transform = pasteTransform();

        BlockVector3 pasteOrigin = WorldeditWrapper.impl.computePasteOrigin(clipboard, position, offset, transform);

        Vector3 t1 = transform.apply(clipboard.getMinimumPoint().subtract(clipboard.getOrigin()).toVector3());
        Vector3 t2 = transform.apply(clipboard.getMaximumPoint().subtract(clipboard.getOrigin()).toVector3());

        int minX = pasteOrigin.x() + (int) Math.floor(Math.min(t1.x(), t2.x())) - 1;
        int minY = Math.max(Config.world.getMinHeight(), pasteOrigin.y() + (int) Math.floor(Math.min(t1.y(), t2.y())) - 1);
        int minZ = pasteOrigin.z() + (int) Math.floor(Math.min(t1.z(), t2.z())) - 1;
        int maxX = pasteOrigin.x() + (int) Math.ceil(Math.max(t1.x(), t2.x())) + 2;
        int maxY = Math.min(Config.world.getMaxHeight(), pasteOrigin.y() + (int) Math.ceil(Math.max(t1.y(), t2.y())) + 2);
        int maxZ = pasteOrigin.z() + (int) Math.ceil(Math.max(t1.z(), t2.z())) + 2;

        return new Region(minX, minY, minZ, maxX, maxY, maxZ);
    }

    private Location pasteLocation() {
        return new Location(Config.world, region.centerX(), region.getMinY(), region.centerZ());
    }

    private Vector pasteOffset() {
        Vector dims = WorldeditWrapper.impl.getDimensions(clipboard);
        return new Vector(
                Config.GameModeConfig.Schematic.PasteAligned && Config.BlueToRedX != 0 ? region.getSizeX() / 2.0 - dims.getBlockX() : -dims.getBlockX() / 2.0,
                Config.GameModeConfig.Arena.WaterDepth != 0 ? Config.GameModeConfig.Arena.WaterDepth - WorldeditWrapper.impl.getWaterDepth(clipboard) : 0,
                Config.GameModeConfig.Schematic.PasteAligned && Config.BlueToRedZ != 0 ? region.getSizeZ() / 2.0 - dims.getBlockZ() : -dims.getBlockZ() / 2.0
        ).add(new Vector(usedRotate ? 1 : 0, 0, usedRotate ? 1 : 0));
    }

    private AffineTransform pasteTransform() {
        return new AffineTransform().rotateY(usedRotate ? 180 : 0);
    }

    @Override
    public void disable() {
        if (Config.mode == ArenaMode.PREPARE) {
            return;
        }

        FreezeWorld freezer = null;
        if (!Config.GameModeConfig.Schematic.ReplacementsWithoutBlockUpdates.isEmpty()) {
            freezer = new FreezeWorld();
        }
        for (Map.Entry<Material, Material> replacement : Config.GameModeConfig.Schematic.ReplacementsWithoutBlockUpdates.entrySet()) {
            replaceSync(replacement.getKey(), replacement.getValue());
        }
        if (freezer != null) {
            freezer.disable();
        }

        for (Map.Entry<Material, Material> replacement : Config.GameModeConfig.Schematic.ReplacementsWithBlockUpdates.entrySet()) {
            replaceSync(replacement.getKey(), replacement.getValue());
        }
    }

    public void pasteTeamName() {
        char[] chars = team.getName().toCharArray();
        Clipboard[] characters = new Clipboard[chars.length];

        int length = 0;
        int[] offsets = new int[chars.length];

        for (int i = 0; i < chars.length; i++) {
            Clipboard character;
            try {
                if (Character.isLowerCase(chars[i])) {
                    character = WorldeditWrapper.impl.loadChar("lower/" + chars[i]);
                } else if (Character.isUpperCase(chars[i])) {
                    character = WorldeditWrapper.impl.loadChar("upper/" + chars[i]);
                } else {
                    character = WorldeditWrapper.impl.loadChar(chars[i] == '/' ? "slash" : String.valueOf(chars[i]));
                }
            } catch (IOException e) {
                try {
                    character = WorldeditWrapper.impl.loadChar(chars[i] == '/' ? "slash" : String.valueOf(chars[i]));
                } catch (IOException ex) {
                    Bukkit.getLogger().log(Level.WARNING, "Could not display character {0} due to missing file!", chars[i]);
                    try {
                        character = WorldeditWrapper.impl.loadChar("");
                    } catch (IOException exc) {
                        throw new SecurityException("Could not load text", exc);
                    }
                }
            }

            replaceTeamColor(character);

            characters[i] = character;
            offsets[i] = length;
            length += WorldeditWrapper.impl.getDimensions(character).getBlockX() + 1; // 1 is the distance between characters
        }

        length -= 1;
        AffineTransform aT = new AffineTransform().rotateY(((team == Fight.getRedTeam()) == (Config.BlueToRedZ > 0)) ? 180 : 0);
        Location base = new Location(Config.world, region.centerX(), team.getExtendRegion().getMaxY(), region.centerZ());
        for (int i = 0; i < characters.length; i++) {
            WorldeditWrapper.impl.pasteClipboard(characters[i], base, new Vector(offsets[i] - length / 2, 0, -region.getSizeZ() / 2), aT);
        }
    }

    private void replaceSync(Material target, Material replacement) {
        region.forEach((x, y, z) -> {
            Block block = Config.world.getBlockAt(x, y, z);
            if (block.getType() == target) block.setType(replacement);
        });
    }
}
