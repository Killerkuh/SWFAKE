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

package de.steamwar.bausystem.features.worldedit.mask.grid;

import com.sk89q.worldedit.command.util.SuggestionHelper;
import com.sk89q.worldedit.extension.input.InputParseException;
import com.sk89q.worldedit.extension.input.ParserContext;
import com.sk89q.worldedit.function.mask.Mask;
import de.steamwar.bausystem.features.worldedit.utils.FAWEMaskParser;
import de.steamwar.linkage.Linked;
import de.steamwar.linkage.PluginCheck;
import de.steamwar.result.Parse;

import javax.annotation.Nonnull;
import java.util.stream.Stream;

@Linked
@PluginCheck("FastAsyncWorldEdit")
public class FAWEGridMaskParser extends FAWEMaskParser {

    public FAWEGridMaskParser() {
        super("#grid");
    }

    @Override
    protected Stream<String> getSuggestions(String argumentInput, int index) {
        if (index < 3) {
            return SuggestionHelper.suggestPositiveIntegers(argumentInput);
        }
        if (index == 3) {
            return Stream.of("and", "or");
        }
        return Stream.empty();
    }

    @Override
    protected Mask parseFromInput(@Nonnull String[] arguments, ParserContext context) throws InputParseException {
        if (arguments.length < 3 || arguments.length > 4) {
            throw new InputParseException("Expected 3 or 4 arguments");
        }
        int x = Parse.integer(arguments[0]).orElseThrow(e -> new InputParseException("Expected 3 or 4 numbers"));
        int y = Parse.integer(arguments[1]).orElseThrow(e -> new InputParseException("Expected 3 or 4 numbers"));
        int z = Parse.integer(arguments[2]).orElseThrow(e -> new InputParseException("Expected 3 or 4 numbers"));
        boolean and = true;
        if (arguments.length == 4) {
            if (arguments[3].equalsIgnoreCase("and")) {
                and = true;
            } else if (arguments[3].equalsIgnoreCase("or")) {
                and = false;
            } else {
                throw new InputParseException("Expected 'and' or 'or'");
            }
        }
        return new GridMask(x, y, z, and);
    }
}
