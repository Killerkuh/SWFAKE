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

package de.steamwar.fightsystem.ai.yoyonow;

import com.sk89q.worldedit.extent.clipboard.Clipboard;
import de.steamwar.entity.REntityServer;
import de.steamwar.fightsystem.ArenaMode;
import de.steamwar.fightsystem.ai.AI;
import de.steamwar.fightsystem.ai.NavMesh;
import de.steamwar.fightsystem.ai.schematic.WarMachine;
import de.steamwar.fightsystem.ai.schematic.impl.MiniWarGear20;
import de.steamwar.fightsystem.fight.FightTeam;
import de.steamwar.fightsystem.states.FightState;
import de.steamwar.fightsystem.states.OneShotStateDependent;
import de.steamwar.sql.SchematicNode;
import de.steamwar.sql.SteamwarUser;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.util.Vector;

import java.util.List;
import java.util.Random;

public class YoyoNowAI extends AI {

    private static final World WORLD = Bukkit.getWorlds().get(0);

    private WarMachine selectedSchematic;

    private final REntityServer entityServer = new REntityServer();
    private final NavMesh navMesh;

    protected YoyoNowAI(FightTeam team) {
        super(team, SteamwarUser.get("YoyoNow.AI"));
        getEntity().setGlowing(true);
        navMesh = new NavMesh(team);

        new OneShotStateDependent(ArenaMode.All, FightState.PostSchemSetup, () -> {
            Bukkit.getOnlinePlayers().forEach(entityServer::addPlayer);
        });
    }

    @Override
    public SchematicNode chooseSchematic() {
        selectedSchematic = MiniWarGear20.select();
        return SchematicNode.getSchematicNode(selectedSchematic.getSchematicId());
    }

    @Override
    public void schematic(Clipboard clipboard) {
        setReady();
    }

    private Random random = new Random();
    private Vector destination = null;

    @Override
    protected void plan() {
        if (!navMesh.isReady()) return;

        navMesh.update(getEntity().getLocation().toVector());

        if (this.destination == null) {
            List<Vector> walkable = navMesh.walkable();
            Vector destination = walkable.get(random.nextInt(walkable.size()));
            List<Vector> path = navMesh.pathToNearest(getEntity().getLocation().toVector(), destination);
            if (path.isEmpty()) return;
            this.destination = untranslate(path.getLast());
            return;
        }

        Location location = translate(destination);
        List<Vector> path = navMesh.pathToNearest(getEntity().getLocation().toVector(), location.toVector());

        if (path.isEmpty()) {
            destination = null;
            return;
        }
        move(untranslate(path.get(0)));
        if (path.get(0).equals(destination)) {
            destination = null;
        }
    }
}
