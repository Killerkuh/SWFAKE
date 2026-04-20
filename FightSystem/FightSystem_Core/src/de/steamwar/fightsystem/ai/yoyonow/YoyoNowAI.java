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
import de.steamwar.fightsystem.ai.AI;
import de.steamwar.fightsystem.ai.Action;
import de.steamwar.fightsystem.ai.schematic.Cannon;
import de.steamwar.fightsystem.ai.schematic.WarMachine;
import de.steamwar.fightsystem.ai.schematic.impl.MiniWarGear20;
import de.steamwar.fightsystem.fight.FightTeam;
import de.steamwar.fightsystem.states.FightState;
import de.steamwar.sql.SchematicNode;
import de.steamwar.sql.SteamwarUser;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public class YoyoNowAI extends AI {

    private WarMachine selectedSchematic;

    protected YoyoNowAI(FightTeam team) {
        super(team, SteamwarUser.get("YoyoNow.AI"));
        getEntity().setGlowing(true);
    }

    @Override
    public SchematicNode chooseSchematic() {
        selectedSchematic = MiniWarGear20.select();
        return SchematicNode.getSchematicNode(selectedSchematic.getSchematicId());
    }

    @Override
    public void schematic(Clipboard clipboard) {
        selectedSchematic = MiniWarGear20.select(team.getSchematic());
        if (selectedSchematic == null) stop();
    }

    private final Random random = new Random();

    private List<Action> actions = new ArrayList<>();

    private boolean setupDone = false;

    @Override
    protected void plan() {
        if (!navMesh.isReady()) return;

        if (!actions.isEmpty()) {
            Action.Result result = actions.get(0).step(this);
            if (result == Action.Result.FAILED) {
                chat(actions.get(0) + " failed");
                actions.clear();
                return;
            }
            if (result == Action.Result.FINISHED) {
                chat(actions.get(0) + " finished");
                actions.remove(0);
            }
            return;
        }

        if (!setupDone && FightState.getFightState() == FightState.POST_SCHEM_SETUP) {
            chat("Setup actions to perform!");
            selectedSchematic.getBridge().getShieldActivators().forEach(localCoordinate -> {
                actions.add(new Action.MoveAction(this, localCoordinate.toWorld(getTeam())));
                actions.add(new Action.InteractAction(localCoordinate));
            });
            actions.add(new Action.ReadyAction());
            chat("Actions: " + actions.size());
            setupDone = true;
        }

        if (FightState.getFightState() == FightState.RUNNING) {
            Cannon cannon = selectedSchematic.getCannons().get(random.nextInt(selectedSchematic.getCannons().size()));
            actions.add(new Action.LoadCannon(this, cannon));
        }
    }
}
