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

package de.steamwar.bausystem.features.script;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.EqualsAndHashCode;

import java.util.HashMap;
import java.util.Map;

@AllArgsConstructor
@Builder
@EqualsAndHashCode
public class Hotkey {

    private static final Map<String, Integer> SPECIAL_KEYS = new HashMap<>();

    static {
        SPECIAL_KEYS.put("space", 32);
        SPECIAL_KEYS.put("enter", 257);
        SPECIAL_KEYS.put("tab", 258);
        SPECIAL_KEYS.put("backspace", 259);
        SPECIAL_KEYS.put("insert", 260);
        SPECIAL_KEYS.put("delete", 261);
        SPECIAL_KEYS.put("right", 262);
        SPECIAL_KEYS.put("left", 263);
        SPECIAL_KEYS.put("down", 264);
        SPECIAL_KEYS.put("up", 265);
        SPECIAL_KEYS.put("pageup", 266);
        SPECIAL_KEYS.put("pagedown", 267);
        SPECIAL_KEYS.put("home", 268);
        SPECIAL_KEYS.put("end", 269);
        for (int i = 1; i <= 12; i++) {
            SPECIAL_KEYS.put("f" + i, 289 + i);
        }
    }

    private final int charcode;

    private final boolean ctrl;
    private final boolean shift;
    private final boolean alt;
    private final boolean meta;

    public static Hotkey fromString(String string) {
        String[] parts = string.split("\\+");
        HotkeyBuilder builder = Hotkey.builder();

        for (String part : parts) {
            switch (part.toLowerCase()) {
                case "ctrl":
                    builder.ctrl(true);
                    break;
                case "shift":
                    builder.shift(true);
                    break;
                case "alt":
                    builder.alt(true);
                    break;
                case "meta":
                    builder.meta(true);
                    break;
                default:
                    Integer specialKey = SPECIAL_KEYS.get(part.toLowerCase());
                    if (specialKey != null) {
                        builder.charcode(specialKey);
                    } else if (part.length() == 1) {
                        builder.charcode(Character.toLowerCase(part.charAt(0)));
                    } else {
                        throw new IllegalArgumentException("Invalid hotkey: " + string);
                    }
            }
        }

        return builder.build();
    }

    public static boolean isSupportedKey(int key) {
        return key >= 'A' && key <= 'Z' || key >= '0' && key <= '9' || SPECIAL_KEYS.containsValue(key);
    }

    public static Hotkey fromChar(int c, int mods) {
        return Hotkey.builder()
                .charcode(c >= 'A' && c <= 'Z' ? Character.toLowerCase(c) : c)
                .shift((mods & 1) != 0)
                .ctrl((mods & 2) != 0)
                .alt((mods & 4) != 0)
                .meta((mods & 8) != 0)
                .build();
    }
}
