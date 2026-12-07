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

package de.steamwar.result;

/**
 * Parsers for user input that return a {@link Result} instead of throwing, replacing the
 * {@code try { Integer.parseInt(s) } catch (NumberFormatException e) { return null; }} blocks.
 */
public final class Parse {

    private Parse() {
    }

    public static Result<Integer, NumberFormatException> integer(String input) {
        return Result.catching(NumberFormatException.class, () -> Integer.parseInt(input));
    }

    public static Result<Long, NumberFormatException> longValue(String input) {
        return Result.catching(NumberFormatException.class, () -> Long.parseLong(input));
    }

    public static Result<Double, NumberFormatException> decimal(String input) {
        return Result.catching(NumberFormatException.class, () -> Double.parseDouble(input));
    }

    /** Case-insensitive lookup of an enum constant by name. */
    public static <T extends Enum<T>> Result<T, IllegalArgumentException> enumConstant(Class<T> type, String input) {
        for (T constant : type.getEnumConstants()) {
            if (constant.name().equalsIgnoreCase(input)) return Result.ok(constant);
        }
        return Result.err(new IllegalArgumentException("No " + type.getSimpleName() + " named " + input));
    }
}
