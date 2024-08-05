/*
 *   This file is a part of the SteamWar software.
 *
 *   Copyright (C) 2023  SteamWar.de-Serverteam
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

package de.steamwar.fightsystem.ai.chaos;

import com.sk89q.worldedit.extent.clipboard.Clipboard;
import de.steamwar.fightsystem.FightSystem;
import de.steamwar.fightsystem.ai.AI;
import de.steamwar.fightsystem.ai.lixfel.LixfelPathplanner;
import de.steamwar.fightsystem.fight.FightTeam;
import de.steamwar.fightsystem.fight.JoinRequest;
import de.steamwar.fightsystem.states.FightState;
import de.steamwar.sql.SchematicNode;
import de.steamwar.sql.SteamwarUser;
import org.bukkit.Bukkit;
import org.bukkit.util.Vector;

import java.util.*;

public class ChaosAI extends AI {
    private LixfelPathplanner pathplanner;
    private State state = State.PRE_PREPARE;
    private static final Cannon[] cannons = new Cannon[] {
            Cannon.DS_LEFT,
            Cannon.DS_RIGHT,
            Cannon.STATIC_LEFT,
            Cannon.STATIC_RIGHT,
            Cannon.HA_LEFT,
            Cannon.HA_RIGHT,
            //Cannon.AK,
    };
    private Cannon currentCannon;
    private boolean igniteMg = false;
    private static final Random random = new Random();
    public static Map<FightTeam, Boolean> onePrepares = new HashMap<>();
    private boolean prepares = false;
    private static final Map<FightTeam, Set<Cannon>> cannonsShot = new HashMap<>();


    public ChaosAI(FightTeam team) {
        this(team, SteamwarUser.get(14533));
    }


    public ChaosAI(FightTeam team, SteamwarUser user) {
        super(team, user);
        if (Boolean.FALSE.equals(onePrepares.getOrDefault(team, false))) {
            prepares = true;
            onePrepares.put(team, true);
        }
    }

    @Override
    public SchematicNode chooseSchematic() {
        return SchematicNode.getSchematicNode(111476);
    }

    @Override
    public void schematic(Clipboard clipboard) {
        pathplanner = new LixfelPathplanner(this, clipboard);
    }

    @Override
    protected void plan() {
        switch (state) {
            case PRE_PREPARE:
                Bukkit.getScheduler().runTaskLater(FightSystem.getPlugin(), () -> {
                    state = State.PREPARE;
                }, 20 * 15);
                state = State.PREPARING_PREPARE;
                break;
            case WAIT_TILL_IGNITE:
            case PREPARING_PREPARE:
                break;
            case PREPARE:
                prepare();
                state = State.PREPARE_READY;
                break;
            case PREPARE_READY:
                setReady();
                state = State.WAIT_TILL_START;
                break;
            case WAIT_TILL_START:
                if (FightState.ingame()) {
                    state = State.IGNITE_MG;
                    startFight();
                }
                break;
            case IGNITE_MG:
                if(igniteMg) {
                    if (prepares) {
                        interact(Bridge.BRIDGE_MG);
                        chat("Die MG ist angezündet!");
                    }
                    state = State.WAIT_TILL_IGNITE;
                    currentCannon = randomCannon();
                    Bukkit.getScheduler().runTaskLater(FightSystem.getPlugin(), () -> state = State.FIGHT, 20 * 9);
                }
                break;
            case FIGHT:
                fireCannon(currentCannon);
                break;
            case ESCAPE:
                chat("Ich flüchte!");
                if (currentCannon.escape != null) {
                    pathplanner.planToAnywhere(getPosition(), currentCannon.escape.add(new Vector(0.5, 0, 0.5))).forEach(this::move);
                }

                cannonsShot.computeIfAbsent(team, fightTeam -> new HashSet<>()).remove(currentCannon);
                currentCannon = randomCannon();

                state = State.FIGHT;
                break;
        }
    }

    @Override
    public void stop() {
        chat("gege wp eZ win 4nus");
        if (currentCannon != null) {
            cannonsShot.computeIfAbsent(team, fightTeam -> new HashSet<>()).remove(currentCannon);
        }
        super.stop();
    }

    @Override
    public boolean acceptJoinRequest(JoinRequest.Enquirer enquirer, FightTeam team) {
        return team == this.team;
    }

    public void fireCannon(Cannon cannon) {
        chat("Ich feuere " + cannon.name + " an!");
        pathplanner.planToAnywhere(getPosition(), cannon.load.add(new Vector(0.5, 0, 0.5))).forEach(this::move);
        if (cannon.button == null) {
            for (int i = 0; i < 20; i++) {
                for (Vector vector : cannon.tnt) {
                    setTNT(vector);
                }
                for (int j = 0; j < 30; j++) {
                    getBlock(Bridge.BRIDGE_MG);
                }
            }
        } else {
            for (Vector vector : cannon.tnt) {
                setTNT(vector);
            }
            interact(cannon.button);
        }

        state = State.ESCAPE;
    }

    private Cannon randomCannon() {
        Cannon nextCannon = cannons[random.nextInt(cannons.length)];
        while (cannonsShot.computeIfAbsent(team, fightTeam -> new HashSet<>()).contains(nextCannon)) {
            nextCannon = cannons[random.nextInt(cannons.length)];
        }

        cannonsShot.computeIfAbsent(team, fightTeam -> new HashSet<>()).add(nextCannon);

        return nextCannon;
    }

    public void startFight() {
        chat("gl&hf");
        if (prepares) {
            chat("Ich zünde die MG an!");
        }
        Bukkit.getScheduler().runTaskLater(FightSystem.getPlugin(), () -> {
            igniteMg = true;
        }, 20 * 21);
    }

    public void prepare() {
        chat("Prepare your fkin 4nus");
        if (prepares) {
            pathplanner.planToAnywhere(getPosition(), Bridge.BRIDGE_POS.add(new Vector(0.5, 0, 0.5))).forEach(this::move);
            interact(Bridge.BRIDGE_SHIELDS);
            pathplanner.planToAnywhere(getPosition(), Bridge.BRIDGE_POS.add(new Vector(0.5, 0, 0.5)).subtract(new Vector(2, 0, 0))).forEach(this::move);
        }
    }

    private enum State {
        PRE_PREPARE,
        PREPARING_PREPARE,
        PREPARE,
        PREPARE_READY,
        WAIT_TILL_START,
        IGNITE_MG,
        WAIT_TILL_IGNITE,
        FIGHT,
        ESCAPE,

    }
}
