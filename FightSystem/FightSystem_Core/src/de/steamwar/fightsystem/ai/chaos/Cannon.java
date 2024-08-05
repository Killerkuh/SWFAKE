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

import org.bukkit.util.Vector;

public class Cannon {
    public final Vector[] tnt;
    public final Vector button;
    public final Vector load;
    public final Vector escape;
    public final String name;

    private Cannon(String name, Vector[] tnt, Vector button, Vector load, Vector escape) {
        this.tnt = tnt;
        this.button = button;
        this.load = load;
        this.escape = escape;
        this.name = name;
    }

    public static final Vector[] DS_LEFT_TNT = new Vector[] {
            new Vector(40, 24, 12),
            new Vector(39, 24, 12),
            new Vector(38, 23, 12),
            new Vector(38, 24, 12),
            new Vector(40, 23, 15),
            new Vector(40, 23, 14),
            new Vector(40, 24, 15),
            new Vector(40, 24, 14),
            new Vector(38, 23, 15),
            new Vector(38, 23, 14),
            new Vector(38, 24, 15),
            new Vector(38, 24, 14),
            new Vector(40, 23, 12),
    };
    public static final Vector DS_LEFT_BUTTON = new Vector(39, 25, 11);
    public static final Vector DS_LEFT_LOAD = new Vector(39, 25, 13);
    public static final Vector DS_LEFT_ESCAPE = new Vector(31, 26, 13);
    public static final Cannon DS_LEFT = new Cannon("Downstäb Links", DS_LEFT_TNT, DS_LEFT_BUTTON, DS_LEFT_LOAD, DS_LEFT_ESCAPE);

    public static final Vector[] DS_RIGHT_TNT = new Vector[] {
            new Vector(12, 24, 12),
            new Vector(11, 24, 12),
            new Vector(10, 23, 12),
            new Vector(10, 24, 12),
            new Vector(10, 23, 15),
            new Vector(10, 23, 14),
            new Vector(10, 24, 15),
            new Vector(10, 24, 14),
            new Vector(12, 23, 14),
            new Vector(12, 24, 14),
            new Vector(12, 23, 15),
            new Vector(12, 24, 15),
            new Vector(12, 23, 12),
    };
    public static final Vector DS_RIGHT_BUTTON = new Vector(11, 25, 11);
    public static final Vector DS_RIGHT_LOAD = new Vector(11, 25, 13);
    public static final Vector DS_RIGHT_ESCAPE = new Vector(19, 26, 13);
    public static final Cannon DS_RIGHT = new Cannon("Downstäb Rechts", DS_RIGHT_TNT, DS_RIGHT_BUTTON, DS_RIGHT_LOAD, DS_RIGHT_ESCAPE);

    public static final Vector[] STATIC_LEFT_TNT = new Vector[] {
            new Vector(37, 17, 15),
            new Vector(37, 17, 14),
            new Vector(37, 18, 16),
            new Vector(37, 18, 15),
            new Vector(37, 18, 14),
            new Vector(36, 17, 16),
            new Vector(36, 17, 15),
            new Vector(36, 17, 14),
            new Vector(36, 18, 16),
            new Vector(36, 18, 15),
            new Vector(36, 18, 14),
            new Vector(37, 17, 16),
    };
    public static final Vector STATIC_LEFT_BUTTON = new Vector(38, 18, 11);
    public static final Vector STATIC_LEFT_LOAD = new Vector(37, 17, 12);
    public static final Vector STATIC_LEFT_ESCAPE = new Vector(30, 13, 9);
    public static final Cannon STATIC_LEFT = new Cannon("Lupf Links", STATIC_LEFT_TNT, STATIC_LEFT_BUTTON, STATIC_LEFT_LOAD, STATIC_LEFT_ESCAPE);

    public static final Vector[] STATIC_RIGHT_TNT = new Vector[] {
            new Vector(14, 17, 15),
            new Vector(14, 18, 16),
            new Vector(14, 18, 15),
            new Vector(14, 17, 14),
            new Vector(14, 18, 14),
            new Vector(13, 17, 16),
            new Vector(13, 17, 15),
            new Vector(13, 17, 14),
            new Vector(13, 18, 16),
            new Vector(13, 18, 15),
            new Vector(13, 18, 14),
            new Vector(14, 17, 16),
    };
    public static final Vector STATIC_RIGHT_BUTTON = new Vector(12, 18, 11);
    public static final Vector STATIC_RIGHT_LOAD = new Vector(13, 17, 12);
    public static final Vector STATIC_RIGHT_ESCAPE = new Vector(20, 13, 9);
    public static final Cannon STATIC_RIGHT = new Cannon("Lupf Rechts", STATIC_RIGHT_TNT, STATIC_RIGHT_BUTTON, STATIC_RIGHT_LOAD, STATIC_RIGHT_ESCAPE);

    public static final Vector[] AK_TNT = new Vector[] {
            new Vector(10, 7, 17),
            new Vector(10, 11, 17),
            new Vector(10, 10, 17),
            new Vector(10, 8, 17),
            new Vector(10, 9, 17),
            new Vector(10, 7, 15),
            new Vector(11, 7, 15),
            new Vector(12, 7, 15),
            new Vector(10, 10, 15),
            new Vector(11, 10, 15),
            new Vector(12, 10, 15),
            new Vector(12, 8, 15),
            new Vector(12, 9, 15),
            new Vector(11, 8, 15),
            new Vector(11, 9, 15),
            new Vector(10, 8, 15),
            new Vector(10, 9, 15),
            new Vector(10, 7, 19),
            new Vector(11, 7, 19),
            new Vector(12, 7, 19),
            new Vector(12, 8, 19),
            new Vector(11, 8, 19),
            new Vector(10, 8, 19),
            new Vector(10, 10, 19),
            new Vector(11, 10, 19),
            new Vector(12, 10, 19),
            new Vector(12, 9, 19),
            new Vector(11, 9, 19),
            new Vector(10, 9, 19),
            new Vector(10, 6, 17),
    };
    public static final Vector AK_BUTTON = new Vector(9, 9, 16);
    public static final Vector AK_LOAD = new Vector(11, 8, 17);
    public static final Cannon AK = new Cannon("Arschkratzer", AK_TNT, AK_BUTTON, AK_LOAD, null);

    public static final Vector[] HA_RIGHT_TNT = new Vector[] {
            new Vector(23, 5, 9),
            new Vector(23, 6, 9),
            new Vector(23, 7, 9),
            new Vector(23, 8, 9),
    };

    public static final Vector[] HA_LEFT_TNT = new Vector[] {
            new Vector(27, 5, 9),
            new Vector(27, 6, 9),
            new Vector(27, 7, 9),
            new Vector(27, 8, 9),
    };

    public static final Vector HA_RIGHT_LOAD = new Vector(23, 8, 8);
    public static final Vector HA_LEFT_LOAD = new Vector(27, 8, 8);

    public static final Cannon HA_LEFT = new Cannon("Halbautomatik Links", HA_LEFT_TNT, null, HA_LEFT_LOAD, null);
    public static final Cannon HA_RIGHT = new Cannon("Halbautomatik Rechts", HA_RIGHT_TNT, null, HA_RIGHT_LOAD, null);
}
